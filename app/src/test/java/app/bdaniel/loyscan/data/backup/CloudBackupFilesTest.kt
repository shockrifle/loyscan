package app.bdaniel.loyscan.data.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.di.CardPhotosModule
import app.bdaniel.loyscan.di.DatabaseModule
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.cardId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

private const val MB = 1024L * 1024

/**
 * What goes into the Google backup, and in what order (#24), over the app's own database on disk. Photos are files of a
 * chosen length, megabytes apart, so which ones fit doesn't hang on the database's size or on the archive's overhead.
 */
@RunWith(AndroidJUnit4::class)
class CloudBackupFilesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database = context.getDatabasePath("loyscan.db")
    private val preferences = File(context.filesDir, "datastore/user_preferences.preferences_pb")
    private val photos = File(context.filesDir, "card_photos")
    private val files = CloudBackupFiles(database, preferences, photos)
    private lateinit var db: AppDatabase

    @Before
    fun setUp() = runBlocking<Unit> {
        preferences.parentFile!!.mkdirs()
        preferences.writeText("settings")
        photos.mkdirs()
        db = DatabaseModule.provideAppDatabase(context, CardPhotosModule.provideFileCardPhotos(context))
        db.storeDao().insert(aStoreEntity())
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase("loyscan.db")
        photos.deleteRecursively()
        preferences.delete()
    }

    @Test
    fun theDatabaseAndSettingsGoFirst_thenLogos_thenPhotos() = runBlocking<Unit> {
        aFile("front", 100)
        aFile("logo", 100)
        addCard(1, front = "front")
        db.storeDao().setLogoReturningDropped("test-store", "logo")

        val names = files.plan().files.map { it.name }

        assertThat(names.first()).isEqualTo("loyscan.db")
        assertThat(names).contains("loyscan.db-wal") // the app has it open: its last writes are in the log
        assertThat(names.takeLast(3)).containsExactly("user_preferences.preferences_pb", "logo", "front").inOrder()
        assertThat(files.plan().photosLeftOut).isEqualTo(0)
    }

    @Test
    fun overTheQuota_theMostRecentlyUsedCardsPhotosGo_andTheRestAreCounted() = runBlocking<Unit> {
        listOf("old", "never", "newest", "recent").forEach { aFile(it, 10 * MB) }
        addCard(1, front = "old", lastUsedAt = Instant.parse("2026-01-01T00:00:00Z"))
        addCard(2, front = "never")
        addCard(3, front = "newest", lastUsedAt = Instant.parse("2026-03-01T00:00:00Z"))
        addCard(4, front = "recent", lastUsedAt = Instant.parse("2026-02-01T00:00:00Z"))

        val plan = files.plan(25 * MB)

        assertThat(plan.photoNames()).containsExactly("newest", "recent").inOrder()
        assertThat(plan.photosLeftOut).isEqualTo(2)
        assertThat(plan.files).containsAtLeast(database, preferences)
    }

    @Test
    fun ofCardsNeverUsed_theNewestGoesFirst() = runBlocking<Unit> {
        listOf("first", "second").forEach { aFile(it, 15 * MB) }
        addCard(1, front = "first", createdAt = Instant.parse("2026-01-01T00:00:00Z"))
        addCard(2, front = "second", createdAt = Instant.parse("2026-01-02T00:00:00Z"))

        assertThat(files.plan(25 * MB).photoNames()).containsExactly("second")
    }

    @Test
    fun aPhotoThatDoesntFit_doesntStopASmallerOneAfterIt() = runBlocking<Unit> {
        aFile("front", 10 * MB)
        aFile("back", 20 * MB)
        aFile("small", 1 * MB)
        addCard(1, front = "front", back = "back", lastUsedAt = Instant.parse("2026-02-01T00:00:00Z"))
        addCard(2, front = "small", lastUsedAt = Instant.parse("2026-01-01T00:00:00Z"))

        val plan = files.plan(25 * MB)

        assertThat(plan.photoNames()).containsExactly("front", "small").inOrder()
        assertThat(plan.photosLeftOut).isEqualTo(1)
    }

    @Test
    fun photosThatDontFit_leaveTheLogosIn() = runBlocking<Unit> {
        aFile("logo", 1 * MB)
        aFile("front", 24 * MB)
        addCard(1, front = "front", lastUsedAt = Instant.parse("2026-02-01T00:00:00Z"))
        db.storeDao().setLogoReturningDropped("test-store", "logo")

        val plan = files.plan(25 * MB)

        assertThat(plan.photoNames()).containsExactly("logo")
        assertThat(plan.photosLeftOut).isEqualTo(1)
    }

    @Test
    fun manyTinyPhotos_countTheArchivesOverhead() = runBlocking<Unit> {
        // A tar entry is at least a 512-byte header and one 512-byte block, however small its file: 2 MB of them at least.
        repeat(2048) { n ->
            aFile("tiny-$n", 1)
            addCard(n, front = "tiny-$n")
        }

        val plan = files.plan(2 * MB)

        val archived = plan.files.sumOf { 512 + (it.length() + 511) / 512 * 512 }
        assertThat(archived).isLessThan(2 * MB)
        assertThat(plan.photoNames()).isNotEmpty()
        assertThat(plan.photosLeftOut).isEqualTo(2048 - plan.photoNames().size)
    }

    @Test
    fun aFileNoRowNames_staysOut_andAMissingPhotoIsNotCounted() = runBlocking<Unit> {
        aFile("orphan", 100) // an abandoned pick, waiting for the sweep
        addCard(1, front = "gone")

        val plan = files.plan()

        assertThat(plan.photoNames()).isEmpty()
        assertThat(plan.photosLeftOut).isEqualTo(0)
    }

    @Test
    fun aNameThatReachesOutsideThePhotos_staysOut() = runBlocking<Unit> {
        addCard(1, front = "../datastore/user_preferences.preferences_pb")

        assertThat(files.plan().files.filter { it.name == preferences.name }).containsExactly(preferences)
    }

    @Test
    fun withoutADatabaseOrSettings_thereIsNothingToBackUp() {
        val none = CloudBackupFiles(File(photos, "none.db"), File(photos, "none.pb"), photos)

        assertThat(none.plan()).isEqualTo(CloudBackupPlan(emptyList(), photosLeftOut = 0))
        assertThat(File(photos, "none.db").exists()).isFalse()
    }

    @Test
    fun aDatabaseThatCantBeRead_stillGoes_withoutPhotos() {
        val broken = aFile("broken.db", 0).apply { writeText("not a database, but the user's only copy") }

        assertThat(CloudBackupFiles(broken, preferences, photos).plan())
            .isEqualTo(CloudBackupPlan(listOf(broken, preferences), photosLeftOut = 0))
        assertThat(broken.readText()).isEqualTo("not a database, but the user's only copy")
    }

    private fun CloudBackupPlan.photoNames() = files.filter { it.parentFile == photos }.map { it.name }

    private fun aFile(name: String, length: Long): File =
        File(photos, name).also { file -> RandomAccessFile(file, "rw").use { it.setLength(length) } }

    private suspend fun addCard(
        n: Int,
        front: String? = null,
        back: String? = null,
        lastUsedAt: Instant? = null,
        createdAt: Instant = Instant.parse("2026-01-01T00:00:00Z"),
    ) = db.loyaltyCardDao().insert(
        aLoyaltyCardEntity(id = cardId(n), frontPhotoPath = front, backPhotoPath = back, lastUsedAt = lastUsedAt, createdAt = createdAt),
    )
}
