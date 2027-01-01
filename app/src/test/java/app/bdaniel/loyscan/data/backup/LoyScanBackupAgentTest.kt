package app.bdaniel.loyscan.data.backup

import android.content.Context
import android.os.Looper
import android.os.Process
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.data.repository.DataStoreUserPreferencesRepository
import app.bdaniel.loyscan.di.CardPhotosModule
import app.bdaniel.loyscan.di.DatabaseModule
import app.bdaniel.loyscan.di.PreferencesModule
import app.bdaniel.loyscan.domain.CardSort
import app.bdaniel.loyscan.domain.CloudBackup
import app.bdaniel.loyscan.testing.ArchivedFile
import app.bdaniel.loyscan.testing.BackupTarget
import app.bdaniel.loyscan.testing.CARD_ID
import app.bdaniel.loyscan.testing.ShadowFullBackup
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.cardId
import app.bdaniel.loyscan.testing.fullBackup
import app.bdaniel.loyscan.testing.restore
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowProcess
import java.io.File
import java.io.RandomAccessFile
import java.time.Duration
import java.time.Instant

private const val MB = 1024L * 1024

/**
 * What really leaves the phone (#24): the app's backup agent, run as Android runs it over the app's own database,
 * settings and photos, with only the native tar writer replaced ([ShadowFullBackup]).
 */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [ShadowFullBackup::class])
class LoyScanBackupAgentTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = File(context.filesDir, "datastore/user_preferences.preferences_pb")
    private val photos = File(context.filesDir, "card_photos")

    @Before
    fun setUp() = runBlocking<Unit> {
        aPhoto("front-photo", 1000)
        aPhoto("shop-logo", 500)
        aPhoto("abandoned-pick", 100)
        withDatabase { db ->
            db.storeDao().insert(aStoreEntity(name = "Corner Shop", logo = "shop-logo", isCustom = true))
            db.loyaltyCardDao().insert(
                aLoyaltyCardEntity(label = "Coffee card", number = "9876543210", frontPhotoPath = "front-photo", lastUsedAt = Instant.EPOCH),
            )
        }
    }

    @After
    fun tearDown() {
        ShadowProcess.clearKilledProcesses()
        emptyTheApp()
    }

    @Test
    fun neverTurnedOn_nothingGoesToTheCloud() {
        store(cloudBackup = null)

        assertThat(backUp(BackupTarget.CLOUD)).isEmpty()
    }

    @Test
    fun withNoSettingsStoredYet_nothingGoesToTheCloud() {
        assertThat(backUp(BackupTarget.CLOUD)).isEmpty()
    }

    @Test
    fun settingsThatCantBeRead_sendNothingToTheCloud() {
        settings.parentFile!!.mkdirs()
        settings.writeText("not a preferences file")

        assertThat(backUp(BackupTarget.CLOUD)).isEmpty()
    }

    @Test
    fun turnedOn_aReinstallGetsBackTheCards_photos_logosAndSettings() = turnedOnRoundTrip()

    @Test
    @Config(sdk = [29])
    fun turnedOn_onAndroid10_aReinstallGetsBackTheCards_photos_logosAndSettings() = turnedOnRoundTrip() // its own rules file

    private fun turnedOnRoundTrip() = runBlocking<Unit> {
        store(cloudBackup = true)
        val backup = backUp(BackupTarget.CLOUD)
        assertThat(backup.map { it.name }).containsAtLeast("loyscan.db", "user_preferences.preferences_pb", "shop-logo", "front-photo")
        assertThat(backup.map { it.name }).doesNotContain("abandoned-pick")

        emptyTheApp()
        restore(context, LoyScanBackupAgent(), BackupTarget.CLOUD, backup)

        withDatabase { db ->
            val card = db.loyaltyCardDao().getByIdWithStore(CARD_ID).first()!!
            assertThat(card.loyaltyCard.label).isEqualTo("Coffee card")
            assertThat(card.loyaltyCard.number).isEqualTo("9876543210")
            assertThat(card.store.name).isEqualTo("Corner Shop")
        }
        assertThat(File(photos, "front-photo").length()).isEqualTo(1000)
        assertThat(File(photos, "shop-logo").length()).isEqualTo(500)
        withSettings { repository ->
            assertThat(repository.cardSort.first()).isEqualTo(CardSort.MOST_USED)
            assertThat(repository.appLock.first()).isTrue()
            assertThat(repository.cloudBackup.first()).isEqualTo(CloudBackup.ON)
        }
    }

    @Test
    fun restoredOverAnAppWithData_theBackupsCardsAreThere_notTheOldDatabases() = runBlocking<Unit> { // #319
        // Android doesn't clear an app with an agent before a restore. The old write-ahead file, left beside a database
        // restored without one, was applied to it: every card was gone.
        val backup = backUp(BackupTarget.NEW_PHONE)
        assertThat(backup.map { it.name }).doesNotContain("loyscan.db-wal")
        emptyTheApp()
        killedWithTheDatabaseOpen { } // opened by the widget, no card in it

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup)

        withDatabase { db -> assertThat(db.loyaltyCardDao().getByIdWithStore(CARD_ID).first()?.loyaltyCard?.label).isEqualTo("Coffee card") }
    }

    @Test
    fun aBackupsOwnWriteAheadFile_isRestoredWithItsDatabase() = runBlocking<Unit> { // #319: the newest cards are in it
        killedWithTheDatabaseOpen { db -> db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "Newest card")) }
        val backup = backUp(BackupTarget.NEW_PHONE)
        assertThat(backup.map { it.name }).containsAtLeast("loyscan.db", "loyscan.db-wal")
        emptyTheApp()
        killedWithTheDatabaseOpen { }

        for (files in listOf(backup, backup.reversed())) { // in whatever order Android walked the folder
            restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, files)

            withDatabase { db ->
                assertThat(db.loyaltyCardDao().getByIdWithStore(cardId(2)).first()?.loyaltyCard?.label).isEqualTo("Newest card")
            }
        }
    }

    @Test
    fun aRestoreWithoutADatabase_leavesTheCardsAlone() = runBlocking<Unit> { // #319: the backup was turned off
        store(cloudBackup = false)
        val backup = backUp(BackupTarget.CLOUD)
        assertThat(backup.map { it.name }).containsExactly("google_backup_off.txt")

        restore(context, LoyScanBackupAgent(), BackupTarget.CLOUD, backup)

        withDatabase { db -> assertThat(db.loyaltyCardDao().getByIdWithStore(CARD_ID).first()?.loyaltyCard?.label).isEqualTo("Coffee card") }
    }

    @Test
    fun untilTheRestoreHasFinished_theCardsInUseStay() = runBlocking<Unit> { // #367
        val backup = backUp(BackupTarget.NEW_PHONE)
        relabelTheCard("Card in use")
        val seenMeanwhile = mutableListOf<String?>()

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup) { seenMeanwhile += runBlocking { cardLabel() } }

        assertThat(seenMeanwhile).hasSize(backup.size)
        assertThat(seenMeanwhile.toSet()).containsExactly("Card in use")
        assertThat(cardLabel()).isEqualTo("Coffee card") // on the next start
    }

    @Test
    fun aDatabaseOpenedDuringARestore_costsNoCardPhotoOrLogo() = runBlocking<Unit> { // #367: a placed widget opens it
        val backup = backUp(BackupTarget.NEW_PHONE)
        emptyTheApp()

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup) {
            runBlocking { withDatabase { it.openHelper.writableDatabase } } // empty, and its sweep knows none of the pictures
        }

        withDatabase { db ->
            val card = db.loyaltyCardDao().getByIdWithStore(CARD_ID).first()!!
            assertThat(card.loyaltyCard.label).isEqualTo("Coffee card")
            assertThat(card.store.name).isEqualTo("Corner Shop")
        }
        assertThat(File(photos, "front-photo").length()).isEqualTo(1000)
        assertThat(File(photos, "shop-logo").length()).isEqualTo(500)
    }

    @Test
    fun aRestoreBrokenOff_isNeverOpened() = runBlocking<Unit> { // #367
        val backup = backUp(BackupTarget.NEW_PHONE)
        store(cloudBackup = false)
        val withoutADatabase = backUp(BackupTarget.CLOUD)
        relabelTheCard("Card in use")

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup, finished = false)
        assertThat(cardLabel()).isEqualTo("Card in use")

        // A later restore that brings no database doesn't complete the broken one.
        restore(context, LoyScanBackupAgent(), BackupTarget.CLOUD, withoutADatabase)
        assertThat(cardLabel()).isEqualTo("Card in use")
    }

    @Test
    fun aRestoreWhoseDatabaseDidntArrive_leavesTheCardsAlone() = runBlocking<Unit> { // #367
        // Android goes on after a file it couldn't write, for want of space. The write-ahead file alone belongs to no
        // database here, and would be applied to the one in use.
        killedWithTheDatabaseOpen { db -> db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "In the backup")) }
        val backup = backUp(BackupTarget.NEW_PHONE)
        assertThat(backup.map { it.name }).contains("loyscan.db-wal")
        relabelTheCard("Card in use")
        val inUse = context.getDatabasePath("loyscan.db").readBytes()

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup.filter { it.name != "loyscan.db" })
        DatabaseModule.provideAppDatabase(context, CardPhotosModule.provideFileCardPhotos(context)) // not opened yet

        assertThat(context.getDatabasePath("loyscan.db").readBytes()).isEqualTo(inUse)
        assertThat(context.getDatabasePath("loyscan.db-wal").exists()).isFalse()
        assertThat(cardLabel()).isEqualTo("Card in use")
    }

    @Test
    fun aRestoreWhoseWriteAheadFileDidntArrive_leavesTheCardsAlone() = runBlocking<Unit> { // #367
        killedWithTheDatabaseOpen { db -> db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "In the backup")) }
        val backup = backUp(BackupTarget.NEW_PHONE)
        relabelTheCard("Card in use")
        val arriving = File(context.filesDir, "restored_database.partial/loyscan.db-wal")
        var deleted = false

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup) { // as Android deletes a file it couldn't write
            deleted = arriving.delete() || deleted
        }

        assertThat(deleted).isTrue()
        assertThat(cardLabel()).isEqualTo("Card in use") // not the backup's database without its newest cards
    }

    @Test
    fun aRestoreAfterABrokenOne_takesNothingOfIt() = runBlocking<Unit> { // #367
        val backup = backUp(BackupTarget.NEW_PHONE)
        assertThat(backup.map { it.name }).doesNotContain("loyscan.db-wal")
        killedWithTheDatabaseOpen { db -> db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), label = "Broken off")) }
        val broken = backUp(BackupTarget.NEW_PHONE)
        assertThat(broken.map { it.name }).contains("loyscan.db-wal")
        emptyTheApp()

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, broken, finished = false)
        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup)

        withDatabase { db ->
            assertThat(db.loyaltyCardDao().getAllWithStore().first().map { it.loyaltyCard.label }).containsExactly("Coffee card")
        }
    }

    @Test
    fun aProcessThatOutlivesARestore_endsItself_onceAndroidHasFinished() { // #367: Android ends it itself, nearly always
        val backup = backUp(BackupTarget.NEW_PHONE)

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup)
        assertThat(ownProcessEnded()).isFalse() // ended before Android knows it has finished, it would clear the app's data
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertThat(ownProcessEnded()).isFalse()

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertThat(ownProcessEnded()).isTrue()
    }

    @Test
    fun aRestoreThatStartsRightAfterAnother_isntCutOff() { // #367
        val backup = backUp(BackupTarget.NEW_PHONE)
        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup)

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup.filter { it.name == "front-photo" }, finished = false)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))

        assertThat(ownProcessEnded()).isFalse()
    }

    @Test
    fun aRestoreWithoutADatabase_leavesTheProcessAlone() { // #367: nothing waits for the next start
        store(cloudBackup = false)
        val backup = backUp(BackupTarget.CLOUD)

        restore(context, LoyScanBackupAgent(), BackupTarget.CLOUD, backup)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1))

        assertThat(ownProcessEnded()).isFalse()
    }

    @Test
    fun ofTwoRestores_theSecondIsOpened() = runBlocking<Unit> { // #367: LoyScan wasn't opened between them
        val first = backUp(BackupTarget.NEW_PHONE)
        relabelTheCard("Second backup")
        val second = backUp(BackupTarget.NEW_PHONE)
        emptyTheApp()

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, first)
        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, second)

        assertThat(cardLabel()).isEqualTo("Second backup")
    }

    @Test
    fun aBackupRightAfterARestore_holdsTheRestoredCards() = runBlocking<Unit> { // #367: LoyScan wasn't opened since
        store(cloudBackup = true)
        val backup = backUp(BackupTarget.CLOUD)
        emptyTheApp()
        restore(context, LoyScanBackupAgent(), BackupTarget.CLOUD, backup)

        val next = backUp(BackupTarget.CLOUD)
        emptyTheApp()
        restore(context, LoyScanBackupAgent(), BackupTarget.CLOUD, next)

        assertThat(cardLabel()).isEqualTo("Coffee card")
    }

    @Test
    fun aTransfer_carriesTheDatabaseOnce_andNothingOfABrokenRestore() { // #367
        val backup = backUp(BackupTarget.NEW_PHONE)

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup)
        assertThat(backUp(BackupTarget.NEW_PHONE).count { it.name == "loyscan.db" }).isEqualTo(1)

        restore(context, LoyScanBackupAgent(), BackupTarget.NEW_PHONE, backup, finished = false)
        assertThat(backUp(BackupTarget.NEW_PHONE).count { it.name == "loyscan.db" }).isEqualTo(1)
    }

    @Test
    fun overAndroidsQuota_theCardsGo_withTheMostRecentlyUsedCardsPhotos() = runBlocking<Unit> {
        store(cloudBackup = true)
        aPhoto("recent-photo", 2 * MB)
        aPhoto("older-photo", 2 * MB)
        withDatabase { db ->
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), frontPhotoPath = "older-photo", lastUsedAt = Instant.ofEpochSecond(1)))
            db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(3), frontPhotoPath = "recent-photo", lastUsedAt = Instant.ofEpochSecond(2)))
        }

        val names = backUp(BackupTarget.CLOUD, quota = 4 * MB).map { it.name }

        assertThat(names).containsAtLeast("loyscan.db", "user_preferences.preferences_pb", "shop-logo", "recent-photo")
        assertThat(names).doesNotContain("older-photo")
    }

    @Test
    fun turnedOff_oneSmallFileWithNoCardData_replacesTheCopy() {
        store(cloudBackup = false)

        val backup = backUp(BackupTarget.CLOUD)

        assertThat(backup).hasSize(1)
        val text = backup.single().content.decodeToString()
        assertThat(text).isNotEmpty() // Android rejects an empty backup, and the old copy would stay
        listOf("Coffee card", "9876543210", "Corner Shop", "front-photo", "shop-logo").forEach { assertThat(text).doesNotContain(it) }
        assertThat(backup.single().file.exists()).isFalse() // nothing is left in the app
    }

    @Test
    fun aNewPhone_getsEverything_neverTurnedOn() = everythingGoesToANewPhone(cloudBackup = null)

    @Test
    fun aNewPhone_getsEverything_turnedOn() = everythingGoesToANewPhone(cloudBackup = true)

    @Test
    fun aNewPhone_getsEverything_turnedOff() = everythingGoesToANewPhone(cloudBackup = false)

    @Test
    @Config(sdk = [29])
    fun aNewPhone_getsEverything_fromAndroid10() = everythingGoesToANewPhone(cloudBackup = null)

    private fun everythingGoesToANewPhone(cloudBackup: Boolean?) {
        store(cloudBackup)

        val names = backUp(BackupTarget.NEW_PHONE).map { it.name }

        assertThat(names).containsAtLeast("loyscan.db", "user_preferences.preferences_pb", "front-photo", "shop-logo", "abandoned-pick")
    }

    private fun backUp(target: BackupTarget, quota: Long = 25 * MB): List<ArchivedFile> =
        fullBackup(context, LoyScanBackupAgent(), target, quota)

    /** The settings file as the app writes it, in one write (a second one fails on Windows); `null` leaves the choice unmade. */
    private fun store(cloudBackup: Boolean?) = runBlocking<Unit> {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        PreferencesModule.userPreferencesDataStore(context, scope).edit {
            it[stringPreferencesKey("card_sort")] = "MOST_USED"
            it[booleanPreferencesKey("app_lock")] = true
            if (cloudBackup != null) it[booleanPreferencesKey("cloud_backup")] = cloudBackup
        }
        scope.coroutineContext.job.cancelAndJoin()
    }

    private suspend fun withSettings(check: suspend (DataStoreUserPreferencesRepository) -> Unit) {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        check(DataStoreUserPreferencesRepository(PreferencesModule.userPreferencesDataStore(context, scope)))
        scope.coroutineContext.job.cancelAndJoin()
    }

    private fun ownProcessEnded() = ShadowProcess.wasKilled(Process.myPid())

    private suspend fun cardLabel(): String? {
        var label: String? = null
        withDatabase { db -> label = db.loyaltyCardDao().getByIdWithStore(CARD_ID).first()?.loyaltyCard?.label }
        return label
    }

    private suspend fun relabelTheCard(label: String) = withDatabase { db ->
        db.openHelper.writableDatabase.execSQL("UPDATE loyalty_cards SET label = ?", arrayOf(label))
    }

    private suspend fun withDatabase(use: suspend (AppDatabase) -> Unit) {
        val db = DatabaseModule.provideAppDatabase(context, CardPhotosModule.provideFileCardPhotos(context))
        try {
            use(db)
        } finally {
            db.close()
        }
    }

    /** Leaves the database as a killed process does, its write-ahead file beside it: closing it would fold that in. */
    private suspend fun killedWithTheDatabaseOpen(use: suspend (AppDatabase) -> Unit) {
        val folder = context.getDatabasePath("loyscan.db").parentFile!!
        val left = File(context.cacheDir, "killed").apply { deleteRecursively() }
        withDatabase { db ->
            db.openHelper.writableDatabase
            use(db)
            folder.copyRecursively(left)
        }
        folder.deleteRecursively()
        left.copyRecursively(folder)
        assertThat(File(folder, "loyscan.db-wal").length()).isGreaterThan(0)
    }

    private fun aPhoto(name: String, length: Long) {
        photos.mkdirs()
        RandomAccessFile(File(photos, name), "rw").use { it.setLength(length) }
    }

    private fun emptyTheApp() {
        context.deleteDatabase("loyscan.db")
        photos.deleteRecursively()
        settings.delete()
        File(context.filesDir, "restored_database").deleteRecursively() // a restore not opened yet
        File(context.filesDir, "restored_database.partial").deleteRecursively()
    }
}
