package com.bdaniel.loyscan.data.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.data.local.db.AppDatabase
import com.bdaniel.loyscan.data.photos.FileCardPhotos
import com.bdaniel.loyscan.data.repository.RoomLoyaltyCardRepository
import com.bdaniel.loyscan.data.repository.RoomStoreRepository
import com.bdaniel.loyscan.domain.BarcodeFormat
import com.bdaniel.loyscan.domain.LogoStyle
import com.bdaniel.loyscan.domain.LogoTreatment
import com.bdaniel.loyscan.domain.LoyaltyCard
import com.bdaniel.loyscan.domain.Store
import com.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import com.bdaniel.loyscan.testing.aLoyaltyCard
import com.bdaniel.loyscan.testing.aLoyaltyCardEntity
import com.bdaniel.loyscan.testing.aStore
import com.bdaniel.loyscan.testing.aStoreEntity
import com.bdaniel.loyscan.testing.cardId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup archives (#19): cards exported from one phone's database ([a], photos in [dirA]) and imported into another's
 * ([b], [dirB]), both real in-memory databases with real photo files. Cards and stores are read back through the
 * repositories; a photo or logo is compared by its file's content, since the importer names its own copy.
 */
@RunWith(AndroidJUnit4::class)
class RoomBackupTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var a: AppDatabase
    private lateinit var b: AppDatabase
    private lateinit var dirA: File
    private lateinit var dirB: File
    private lateinit var photosA: FileCardPhotos
    private lateinit var photosB: FileCardPhotos

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        a = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        b = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        dirA = temporaryFolder.newFolder("a")
        dirB = temporaryFolder.newFolder("b")
        photosA = FileCardPhotos(dirA, context.contentResolver)
        photosB = FileCardPhotos(dirB, context.contentResolver)
    }

    @After
    fun tearDown() {
        a.close()
        b.close()
    }

    // ---- Export, then import ----

    @Test
    fun exportThenImport_intoAnEmptyDatabase_givesBackEveryCardAndStore() = runTest {
        val catalogueLogo = fileInA("catalogue logo")
        val customLogo = fileInA("custom logo")
        // Both phones have the catalogue; only the user's logo on it is theirs.
        a.storeDao().insert(CATALOGUE_STORE.copy(logo = catalogueLogo, logoStyle = LogoStyle.SINGLE_COLOUR, logoTint = "#FFFFFF", logoOutline = true))
        b.storeDao().insert(CATALOGUE_STORE)
        a.storeDao().insert(CUSTOM_STORE.copy(logo = customLogo, logoStyle = LogoStyle.RECOLOUR, logoTint = "#000000"))
        a.loyaltyCardDao().insert(
            aLoyaltyCardEntity(
                id = cardId(1),
                storeId = CATALOGUE_STORE.id,
                label = "Weekly shop",
                number = "4006381333931",
                scannedFormat = BarcodeFormat.EAN_13,
                barcodeFormat = BarcodeFormat.EAN_13,
                createdAt = Instant.parse("2025-11-12T13:14:15.678Z"),
                lastUsedAt = Instant.parse("2026-02-03T04:05:06.007Z"),
                useCount = 7,
                note = "Ask at the till",
                frontPhotoPath = fileInA("front"),
                backPhotoPath = fileInA("back"),
                showPhotoOnList = true,
                showPhotoOnWidget = true,
                updatedAt = Instant.parse("2026-01-01T10:00:00.250Z"),
            ),
        )
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), storeId = CUSTOM_STORE.id, number = "12345"))

        val result = importIntoB(exported())

        assertThat(result).isEqualTo(ImportResult.Imported(added = 2, alreadyHere = 0))
        assertThat(cardsOf(b).withContents(dirB)).containsExactlyElementsIn(cardsOf(a).withContents(dirA))
        assertThat(storesOf(b).map { it.withContents(dirB) }).containsExactlyElementsIn(storesOf(a).map { it.withContents(dirA) })
        assertThat(dirB.list().orEmpty()).hasLength(4)
    }

    @Test
    fun exportWithNoCards_writesAnArchive_thatImportsNothing() = runTest {
        val archive = exported()

        assertThat(entryNames(archive)).contains(MANIFEST_ENTRY)
        assertThat(importIntoB(archive)).isEqualTo(ImportResult.Imported(added = 0, alreadyHere = 0))
        assertThat(cardsOf(b)).isEmpty()
    }

    @Test
    fun aPhotoWhoseFileIsMissing_isExportedWithoutIt() = runTest { // #87: a row may name a lost file
        a.storeDao().insert(CUSTOM_STORE)
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id, frontPhotoPath = "lost", backPhotoPath = fileInA("back")))

        importIntoB(exported())

        val card = cardsOf(b).single()
        assertThat(card.frontPhotoPath).isNull()
        assertThat(contentOf(dirB, card.backPhotoPath!!)).isEqualTo("back")
    }

    @Test
    fun aVersion1Archive_writtenByHand_imports() = runTest { // pins the format: a round trip passes with any format
        val archive = zip(
            "$PHOTOS_FOLDER$HAND_FRONT" to "FRONT".toByteArray(),
            "${PHOTOS_FOLDER}logo.png" to "LOGO".toByteArray(),
            MANIFEST_ENTRY to HAND_WRITTEN_V1.toByteArray(),
        )

        val result = importIntoB(archive)

        assertThat(result).isEqualTo(ImportResult.Imported(added = 1, alreadyHere = 0))
        val store = aStore(
            id = "11111111-1111-4111-8111-111111111111",
            name = "Corner Shop",
            color = "#AA5500",
            logo = "file:LOGO",
            aliases = listOf("Corner"),
            countryCodes = listOf("HU"),
            defaultBarcodeFormat = BarcodeFormat.CODE_39,
            cardNumberRule = CardNumberRule(id = "corner", format = BarcodeFormat.CODE_39, charset = CardNumberRule.Charset.ALPHANUMERIC, prefix = "CS"),
            isCustom = true,
            updatedAt = Instant.parse("2026-03-04T05:06:07.890Z"),
            logoTreatment = LogoTreatment(LogoStyle.SINGLE_COLOUR, "#FFFFFF", outline = true),
        )
        assertThat(cardsOf(b).withContents(dirB)).containsExactly(
            aLoyaltyCard(
                id = "22222222-2222-4222-8222-222222222222",
                store = store,
                label = "Mine",
                number = "ABC123",
                scannedFormat = BarcodeFormat.CODE_39,
                barcodeFormat = BarcodeFormat.CODE_39,
                createdAt = Instant.parse("2026-01-01T00:00:00Z"),
                lastUsedAt = Instant.parse("2026-02-02T02:02:02.500Z"),
                useCount = 3,
                note = "Back door",
                frontPhotoPath = "file:FRONT",
                backPhotoPath = null,
                showPhotoOnList = true,
                showPhotoOnWidget = false,
                updatedAt = Instant.parse("2026-03-03T03:03:03Z"),
            ),
        )
    }

    // ---- Never overwrite ----

    @Test
    fun anExistingCard_isKept_andCountedAsAlreadyHere() = runTest {
        a.storeDao().insert(CATALOGUE_STORE)
        b.storeDao().insert(CATALOGUE_STORE)
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CATALOGUE_STORE.id, label = "From the backup"))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), storeId = CATALOGUE_STORE.id, label = "New"))
        b.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CATALOGUE_STORE.id, label = "Edited here"))

        val result = importIntoB(exported())

        assertThat(result).isEqualTo(ImportResult.Imported(added = 1, alreadyHere = 1))
        assertThat(cardsOf(b).map { it.id to it.label }).containsExactly(cardId(1) to "Edited here", cardId(2) to "New")
    }

    @Test
    fun anExistingCustomStore_isKept_andGetsTheNewCards() = runTest {
        a.storeDao().insert(CUSTOM_STORE.copy(name = "Name in the backup"))
        b.storeDao().insert(CUSTOM_STORE.copy(name = "Name here"))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id))

        val result = importIntoB(exported())

        assertThat(result).isEqualTo(ImportResult.Imported(added = 1, alreadyHere = 0))
        assertThat(storesOf(b).map { it.name }).containsExactly("Name here")
        assertThat(cardsOf(b).single().store.id).isEqualTo(CUSTOM_STORE.id)
    }

    @Test
    fun anArchivedLogo_isAppliedOnlyWhereTheStoreHasNone() = runTest {
        val second = CATALOGUE_STORE.copy(id = "hu-second", name = "Second")
        a.storeDao().insert(CATALOGUE_STORE.copy(logo = fileInA("their logo"), logoStyle = LogoStyle.RECOLOUR, logoTint = "#111111"))
        a.storeDao().insert(second.copy(logo = fileInA("second logo"), logoStyle = LogoStyle.SINGLE_COLOUR, logoTint = "#222222"))
        val mine = photosB.importFile("my logo".byteInputStream())
        b.storeDao().insert(CATALOGUE_STORE.copy(logo = mine))
        b.storeDao().insert(second)

        importIntoB(exported())

        val stores = storesOf(b).associateBy { it.id }
        assertThat(stores.getValue(CATALOGUE_STORE.id).logo).isEqualTo(mine)
        assertThat(stores.getValue(CATALOGUE_STORE.id).logoTreatment).isEqualTo(LogoTreatment.AS_IS)
        assertThat(stores.getValue(second.id).withContents(dirB).logo).isEqualTo("file:second logo")
        assertThat(stores.getValue(second.id).logoTreatment).isEqualTo(LogoTreatment(LogoStyle.SINGLE_COLOUR, "#222222"))
        assertThat(dirB.list().orEmpty()).hasLength(2) // the logo not applied isn't left behind
    }

    @Test
    fun importingTwice_addsNothingTheSecondTime() = runTest {
        a.storeDao().insert(CUSTOM_STORE.copy(logo = fileInA("logo")))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id, frontPhotoPath = fileInA("front")))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), storeId = CUSTOM_STORE.id))
        val archive = exported()
        importIntoB(archive)
        val cards = cardsOf(b)
        val files = dirB.list().orEmpty().toSet()

        val second = importIntoB(archive)

        assertThat(second).isEqualTo(ImportResult.Imported(added = 0, alreadyHere = 2))
        assertThat(cardsOf(b)).containsExactlyElementsIn(cards)
        assertThat(storesOf(b)).hasSize(1)
        assertThat(dirB.list().orEmpty().toSet()).isEqualTo(files)
    }

    @Test
    fun theFilesOfSkippedCards_areNotLeftBehind() = runTest {
        a.storeDao().insert(CUSTOM_STORE)
        b.storeDao().insert(CUSTOM_STORE)
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id, frontPhotoPath = fileInA("front"), backPhotoPath = fileInA("back")))
        b.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id))

        importIntoB(exported())

        assertThat(dirB.list().orEmpty()).isEmpty()
    }

    // ---- Stores this phone doesn't know ----

    @Test
    fun aCardOfAnUnknownCatalogueStore_getsACustomStore_sharedByItsCards() = runTest {
        a.storeDao().insert(GONE_STORE.copy(logo = fileInA("gone logo")))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = GONE_STORE.id, number = "1234"))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(2), storeId = GONE_STORE.id, number = "5678"))

        val result = importIntoB(exported())

        assertThat(result).isEqualTo(ImportResult.Imported(added = 2, alreadyHere = 0))
        val store = storesOf(b).single()
        assertThat(store.id).isNotEqualTo(GONE_STORE.id)
        assertThat(store.isCustom).isTrue()
        assertThat(listOf(store.name, store.color, store.defaultBarcodeFormat)).containsExactly("Gone Store", "#010203", BarcodeFormat.CODE_93).inOrder()
        assertThat(store.withContents(dirB).logo).isEqualTo("file:gone logo")
        val cards = cardsOf(b)
        assertThat(cards.map { it.store.id }.distinct()).containsExactly(store.id)
        // Its rule came along, so a typed card's barcode is the one it had.
        assertThat(cards.map { it.barcodeContent }).containsExactly("991234", "995678")
    }

    @Test
    fun anUnknownCatalogueStore_importedTwice_makesOneStore() = runTest { // plan critic: the store isn't made again
        a.storeDao().insert(GONE_STORE)
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = GONE_STORE.id))
        val archive = exported()
        importIntoB(archive)

        val second = importIntoB(archive)

        assertThat(second).isEqualTo(ImportResult.Imported(added = 0, alreadyHere = 1))
        assertThat(storesOf(b)).hasSize(1)
    }

    @Test
    fun aCustomStoreWithANewId_andAKnownName_isAStoreOfItsOwn() = runTest {
        a.storeDao().insert(CUSTOM_STORE.copy(name = "Gym"))
        b.storeDao().insert(CUSTOM_STORE.copy(id = cardId(200), name = "Gym"))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id))

        importIntoB(exported())

        assertThat(storesOf(b).map { it.id to it.name }).containsExactly(CUSTOM_STORE.id to "Gym", cardId(200) to "Gym")
        assertThat(cardsOf(b).single().store.id).isEqualTo(CUSTOM_STORE.id)
    }

    // ---- Files it refuses ----

    @Test
    fun aNewerArchive_importsNothing_andLeavesNoFiles() = runTest {
        // A v2 may change the manifest's shape and add entries; its photos may come first, so they are copied before.
        val archive = zip(
            "${PHOTOS_FOLDER}front.jpg" to "FRONT".toByteArray(),
            "wallets/w1.bin" to byteArrayOf(1),
            MANIFEST_ENTRY to """{"formatVersion": 2, "somethingNew": true, "stores": "another shape"}""".toByteArray(),
        )

        assertThat(importIntoB(archive)).isEqualTo(ImportResult.NewerVersion)
        assertNothingImported()
    }

    @Test
    fun aFileThatIsntAZip_isNotAnArchive() = runTest {
        assertThat(importIntoB("Dear diary".toByteArray())).isEqualTo(ImportResult.NotAnArchive)
        assertNothingImported()
    }

    @Test
    fun aZipWithoutItsManifest_isNotAnArchive_andLeavesNoFiles() = runTest {
        assertThat(importIntoB(zip("${PHOTOS_FOLDER}front.jpg" to "FRONT".toByteArray()))).isEqualTo(ImportResult.NotAnArchive)
        assertNothingImported()
    }

    @Test
    fun aManifestThatIsntJson_isNotAnArchive() = runTest {
        assertThat(importIntoB(zip(MANIFEST_ENTRY to "not json".toByteArray()))).isEqualTo(ImportResult.NotAnArchive)
    }

    @Test
    fun anEntryOutsideThePhotosFolder_isNotAnArchive_andLeavesNoFiles() = runTest { // nothing is written outside it
        for (name in listOf("${PHOTOS_FOLDER}../escape", "../escape", "${PHOTOS_FOLDER}a/b")) {
            val archive = zip("${PHOTOS_FOLDER}front.jpg" to "FRONT".toByteArray(), name to byteArrayOf(1), MANIFEST_ENTRY to EMPTY_V1.toByteArray())

            assertThat(importIntoB(archive)).isEqualTo(ImportResult.NotAnArchive)
        }
        assertNothingImported()
        assertThat(temporaryFolder.root.list().orEmpty()).asList().containsExactly("a", "b")
    }

    @Test
    fun aDirectoryEntry_isSkipped() = runTest { // as a desktop zip tool writes one
        val archive = zip(PHOTOS_FOLDER to null, MANIFEST_ENTRY to EMPTY_V1.toByteArray())

        assertThat(importIntoB(archive)).isEqualTo(ImportResult.Imported(added = 0, alreadyHere = 0))
    }

    @Test
    fun aManifestNamingAMissingPhoto_importsNothing_andLeavesNoFiles() = runTest {
        val archive = zip(
            "${PHOTOS_FOLDER}logo.png" to "LOGO".toByteArray(),
            MANIFEST_ENTRY to HAND_WRITTEN_V1.toByteArray(), // names front.jpg too, which isn't there
        )

        assertThat(importIntoB(archive)).isEqualTo(ImportResult.NotAnArchive)
        assertNothingImported()
    }

    @Test
    fun aCardOfAStoreTheArchiveLacks_isNotAnArchive() = runTest { // plan critic: it would break the foreign key
        val manifest = HAND_WRITTEN_V1.replace("\"storeId\": \"11111111-1111-4111-8111-111111111111\"", "\"storeId\": \"nowhere\"")
        val archive = zip(
            "$PHOTOS_FOLDER$HAND_FRONT" to "FRONT".toByteArray(),
            "${PHOTOS_FOLDER}logo.png" to "LOGO".toByteArray(),
            MANIFEST_ENTRY to manifest.toByteArray(),
        )

        assertThat(importIntoB(archive)).isEqualTo(ImportResult.NotAnArchive)
        assertNothingImported()
    }

    @Test
    fun anUnknownBarcodeFormat_isNotAnArchive() = runTest { // plan critic: strict parsing mustn't crash
        val manifest = HAND_WRITTEN_V1.replace("\"barcodeFormat\": \"CODE_39\"", "\"barcodeFormat\": \"LASER_ETCHING\"")
        val archive = zip(
            "$PHOTOS_FOLDER$HAND_FRONT" to "FRONT".toByteArray(),
            "${PHOTOS_FOLDER}logo.png" to "LOGO".toByteArray(),
            MANIFEST_ENTRY to manifest.toByteArray(),
        )

        assertThat(importIntoB(archive)).isEqualTo(ImportResult.NotAnArchive)
        assertNothingImported()
    }

    @Test
    fun anImportCancelledAsItsTransactionEnds_keepsTheFilesItsRowsName() = runBlocking { // review of #19
        a.storeDao().insert(CUSTOM_STORE.copy(logo = fileInA("logo")))
        a.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(1), storeId = CUSTOM_STORE.id, frontPhotoPath = fileInA("front")))
        val archive = exported()
        lateinit var job: kotlinx.coroutines.Job
        var depth = 0
        var committing = false
        fun onStatement(sql: String) {
            if (sql.startsWith("BEGIN")) depth++
            if (sql == "TRANSACTION SUCCESSFUL" && depth == 1 && !committing) {
                committing = true // the import's own transaction, the first outer one, is about to commit
                job.cancel()
            }
            if (sql.startsWith("END TRANSACTION")) depth--
        }
        // A cancel as the import's transaction commits: the rows are in, and the transaction's return is cancelled.
        val cancelling = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .setQueryCallback({ sql, _ -> onStatement(sql) }, Runnable::run)
            .build()
        try {
            job = launch(Dispatchers.Default, start = kotlinx.coroutines.CoroutineStart.LAZY) {
                RoomBackup(cancelling, photosB).import(archive.inputStream())
            }
            job.start()
            job.join()

            val cards = RoomLoyaltyCardRepository(cancelling.loyaltyCardDao(), Clock.systemUTC(), photosB).getAllWithStore().first()
            val named = cards.flatMap { listOfNotNull(it.frontPhotoPath, it.store.logo) }.toSet()
            // The scenario happened: the cancel came as the import committed, and its rows are in (review of #295).
            assertThat(committing).isTrue()
            assertThat(cards).isNotEmpty()
            assertThat(dirB.list().orEmpty().toSet()).isEqualTo(named) // never rows without their files
        } finally {
            cancelling.close()
        }
    }

    @Test
    fun aCancelledImport_importsNothing_andLeavesNoFiles() = runBlocking {
        val archive = zip(
            "$PHOTOS_FOLDER$HAND_FRONT" to ByteArray(64 * 1024) { it.toByte() },
            "${PHOTOS_FOLDER}logo.png" to "LOGO".toByteArray(),
            MANIFEST_ENTRY to HAND_WRITTEN_V1.toByteArray(),
        )
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val gated = GatedStream(archive, stopAt = archive.size / 2, reading, release)
        val job = launch(Dispatchers.Default) { RoomBackup(b, photosB).import(gated) }
        val reached = reading.await(10, TimeUnit.SECONDS)

        job.cancel()
        release.countDown()
        job.join()

        assertThat(reached).isTrue()

        assertNothingImported()
    }

    // ---- Helpers ----

    private suspend fun exported(): ByteArray = ByteArrayOutputStream().also { RoomBackup(a, photosA).export(it) }.toByteArray()

    private suspend fun importIntoB(archive: ByteArray) = RoomBackup(b, photosB).import(archive.inputStream())

    private suspend fun cardsOf(db: AppDatabase): List<LoyaltyCard> =
        RoomLoyaltyCardRepository(db.loyaltyCardDao(), Clock.systemUTC(), if (db === a) photosA else photosB).getAllWithStore().first()

    private suspend fun storesOf(db: AppDatabase): List<Store> =
        RoomStoreRepository(db.storeDao(), if (db === a) photosA else photosB).getAll().first()

    private suspend fun assertNothingImported() {
        assertThat(cardsOf(b)).isEmpty()
        assertThat(storesOf(b)).isEmpty()
        assertThat(dirB.list().orEmpty()).isEmpty()
    }

    /** A photo or logo file in [dirA] holding [content]; returns its name. */
    private fun fileInA(content: String): String = UUID.randomUUID().toString().also { File(dirA, it).writeText(content) }

    private fun contentOf(dir: File, name: String) = File(dir, name).readText()

    private fun List<LoyaltyCard>.withContents(dir: File) = map { card ->
        card.copy(
            frontPhotoPath = card.frontPhotoPath?.let { "file:" + contentOf(dir, it) },
            backPhotoPath = card.backPhotoPath?.let { "file:" + contentOf(dir, it) },
            store = card.store.withContents(dir),
        )
    }

    private fun Store.withContents(dir: File) = copy(logo = logo?.let { "file:" + contentOf(dir, it) })

    private fun entryNames(archive: ByteArray): List<String> = ZipInputStream(archive.inputStream()).use { zip ->
        generateSequence { zip.nextEntry }.map { it.name }.toList()
    }

    /** A zip of these entries, in order; a `null` content is a directory entry. */
    private fun zip(vararg entries: Pair<String, ByteArray?>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                content?.let(zip::write)
                zip.closeEntry()
            }
        }
    }.toByteArray()

    /** Reads [bytes], but blocks once [stopAt] bytes are read, saying so on [reading], until [release]. */
    private class GatedStream(
        private val bytes: ByteArray,
        private val stopAt: Int,
        private val reading: CountDownLatch,
        private val release: CountDownLatch,
    ) : InputStream() {
        private var position = 0

        override fun read(): Int {
            gate()
            return if (position < bytes.size) bytes[position++].toInt() and 0xFF else -1
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            gate()
            if (position >= bytes.size) return -1
            val limit = if (position < stopAt) stopAt else bytes.size
            val count = minOf(len, limit - position)
            System.arraycopy(bytes, position, b, off, count)
            position += count
            return count
        }

        private fun gate() {
            if (position == stopAt) {
                reading.countDown()
                release.await()
            }
        }
    }

    private companion object {
        val CATALOGUE_STORE = aStoreEntity(
            id = "hu-catalogue",
            name = "Catalogue Store",
            color = "#123456",
            aliases = listOf("Cat"),
            countryCodes = listOf("HU", "AT"),
            defaultBarcodeFormat = BarcodeFormat.EAN_13,
            cardNumberRule = CardNumberRule(id = "catalogue", format = BarcodeFormat.CODE_128, prefix = "77"),
            frequentlyAdded = true,
        )

        val CUSTOM_STORE = aStoreEntity(
            id = cardId(100),
            name = "My Gym",
            color = "#ABCDEF",
            countryCodes = emptyList(),
            defaultBarcodeFormat = BarcodeFormat.QR_CODE,
            isCustom = true,
            updatedAt = Instant.parse("2026-05-06T07:08:09.123Z"),
        )

        /** A catalogue store the importing phone's catalogue doesn't have. */
        val GONE_STORE = aStoreEntity(
            id = "xx-gone",
            name = "Gone Store",
            color = "#010203",
            defaultBarcodeFormat = BarcodeFormat.CODE_93,
            cardNumberRule = CardNumberRule(id = "gone", format = BarcodeFormat.CODE_128, prefix = "99"),
        )

        const val HAND_FRONT = "front.jpg"

        const val EMPTY_V1 = """{"formatVersion": 1, "stores": [], "cards": []}"""

        /** A version 1 manifest written out by hand, not by the exporter. */
        val HAND_WRITTEN_V1 = """
            {
              "formatVersion": 1,
              "stores": [
                {
                  "id": "11111111-1111-4111-8111-111111111111",
                  "custom": true,
                  "name": "Corner Shop",
                  "color": "#AA5500",
                  "aliases": ["Corner"],
                  "countryCodes": ["HU"],
                  "defaultBarcodeFormat": "CODE_39",
                  "cardNumberRule": {"id": "corner", "format": "CODE_39", "charset": "ALPHANUMERIC", "prefix": "CS"},
                  "frequentlyAdded": false,
                  "updatedAt": "2026-03-04T05:06:07.890Z",
                  "logo": "logo.png",
                  "logoStyle": "SINGLE_COLOUR",
                  "logoTint": "#FFFFFF",
                  "logoOutline": true
                }
              ],
              "cards": [
                {
                  "id": "22222222-2222-4222-8222-222222222222",
                  "storeId": "11111111-1111-4111-8111-111111111111",
                  "label": "Mine",
                  "number": "ABC123",
                  "scannedFormat": "CODE_39",
                  "barcodeFormat": "CODE_39",
                  "createdAt": "2026-01-01T00:00:00Z",
                  "lastUsedAt": "2026-02-02T02:02:02.500Z",
                  "useCount": 3,
                  "note": "Back door",
                  "frontPhoto": "front.jpg",
                  "backPhoto": null,
                  "showPhotoOnList": true,
                  "showPhotoOnWidget": false,
                  "updatedAt": "2026-03-03T03:03:03Z"
                }
              ]
            }
        """.trimIndent()
    }
}
