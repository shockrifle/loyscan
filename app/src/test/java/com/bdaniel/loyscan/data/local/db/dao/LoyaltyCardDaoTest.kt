package com.bdaniel.loyscan.data.local.db.dao

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bdaniel.loyscan.data.local.db.AppDatabase
import com.bdaniel.loyscan.domain.BarcodeFormat
import com.bdaniel.loyscan.testing.aLoyaltyCardEntity
import com.bdaniel.loyscan.testing.aStoreEntity
import com.bdaniel.loyscan.testing.cardId
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** Example of a Room test: real SQLite, in memory, on the JVM via Robolectric. */
@RunWith(AndroidJUnit4::class)
class LoyaltyCardDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: LoyaltyCardDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.loyaltyCardDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun getAllWithStore_returnsEachCardWithItsStore() = runTest {
        val store = aStoreEntity(id = "other", name = "Other Store", color = "#112233", logo = "https://example.com/logo.svg")
        val card = aLoyaltyCardEntity(id = cardId(3), storeId = "other")
        db.storeDao().insert(store)
        dao.insert(card)

        assertThat(dao.getAllWithStore().first()).containsExactly(LoyaltyCardWithStore(card, store))
    }

    @Test
    fun getAllWithStore_pairsEachCardWithItsOwnStore() = runTest {
        val first = aStoreEntity(id = "first", name = "First Store", color = "#111111")
        val second = aStoreEntity(id = "second", name = "Second Store", color = "#222222")
        db.storeDao().insert(first)
        db.storeDao().insert(second)
        val cardOfSecond = aLoyaltyCardEntity(id = cardId(10), storeId = "second")
        val cardOfFirst = aLoyaltyCardEntity(id = cardId(11), storeId = "first")
        dao.insert(cardOfSecond)
        dao.insert(cardOfFirst)

        assertThat(dao.getAllWithStore().first()).containsExactly(
            LoyaltyCardWithStore(cardOfSecond, second),
            LoyaltyCardWithStore(cardOfFirst, first),
        )
    }

    @Test
    fun getByIdWithStore_storesEveryCardField() = runTest {
        // Every field is set to a non-default value, so a column that isn't persisted or converted shows up.
        val store = aStoreEntity(id = "other")
        val card = aLoyaltyCardEntity(
            id = cardId(3),
            storeId = "other",
            label = "Gold card",
            number = "0042",
            scannedFormat = BarcodeFormat.EAN_13,
            createdAt = Instant.parse("2026-01-01T00:00:00.001Z"),
            lastUsedAt = Instant.parse("2026-02-02T00:00:00.002Z"),
            useCount = 7,
            note = "Expires in May",
            frontPhotoPath = "photos/front.jpg",
            backPhotoPath = "photos/back.jpg",
            updatedAt = Instant.parse("2026-03-03T00:00:00.003Z"),
        )
        db.storeDao().insert(store)
        dao.insert(card)
        dao.insert(aLoyaltyCardEntity(id = cardId(4), storeId = "other"))

        assertThat(dao.getByIdWithStore(cardId(3)).first()).isEqualTo(LoyaltyCardWithStore(card, store))
    }

    @Test
    fun aCardScannedAsGs1_128_isStoredAsGs1_128() = runTest { // #33: not as plain Code 128
        val card = aLoyaltyCardEntity(id = cardId(5), number = "9799123456789012", scannedFormat = BarcodeFormat.GS1_128)
        db.storeDao().insert(aStoreEntity(id = card.storeId))
        dao.insert(card)

        assertThat(dao.getByIdWithStore(cardId(5)).first()?.loyaltyCard?.scannedFormat).isEqualTo(BarcodeFormat.GS1_128)
    }

    @Test
    fun getByIdWithStore_unknownId_emitsNull() = runTest {
        assertThat(dao.getByIdWithStore(cardId(99)).first()).isNull()
    }

    @Test
    fun recordUse_countsTheUseAndStampsTheTime_ofThatCardOnly() = runTest {
        db.storeDao().insert(aStoreEntity())
        dao.insert(aLoyaltyCardEntity(id = cardId(1), useCount = 2, lastUsedAt = null))
        dao.insert(aLoyaltyCardEntity(id = cardId(2), useCount = 5))
        val at = Instant.parse("2026-04-04T00:00:00.004Z")

        dao.recordUse(cardId(1), at)

        val used = dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard
        assertThat(used.useCount).isEqualTo(3)
        assertThat(used.lastUsedAt).isEqualTo(at)
        assertThat(dao.getByIdWithStore(cardId(2)).first()!!.loyaltyCard.useCount).isEqualTo(5)
    }

    @Test
    fun recordUse_leavesUpdatedAtAlone() = runTest {
        db.storeDao().insert(aStoreEntity())
        dao.insert(aLoyaltyCardEntity(id = cardId(1), updatedAt = Instant.parse("2026-03-03T00:00:00Z")))

        dao.recordUse(cardId(1), Instant.parse("2026-04-04T00:00:00Z"))

        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard.updatedAt)
            .isEqualTo(Instant.parse("2026-03-03T00:00:00Z"))
    }

    @Test
    fun resetUsage_zeroesTheUsageOfThatCardOnly_andReturnsTheUsageBefore() = runTest { // #292
        db.storeDao().insert(aStoreEntity())
        val lastUsed = Instant.parse("2026-04-04T00:00:00.004Z")
        dao.insert(aLoyaltyCardEntity(id = cardId(1), useCount = 3, lastUsedAt = lastUsed))
        dao.insert(aLoyaltyCardEntity(id = cardId(2), useCount = 5, lastUsedAt = lastUsed))

        val before = dao.resetUsage(cardId(1))

        assertThat(before).isEqualTo(CardUsageRow(useCount = 3, lastUsedAt = lastUsed))
        val reset = dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard
        assertThat(reset.useCount).isEqualTo(0)
        assertThat(reset.lastUsedAt).isNull()
        val other = dao.getByIdWithStore(cardId(2)).first()!!.loyaltyCard
        assertThat(other.useCount).isEqualTo(5)
        assertThat(other.lastUsedAt).isEqualTo(lastUsed)
    }

    @Test
    fun resetUsage_leavesUpdatedAtAndTheRestOfTheRowAlone() = runTest { // #292: a reset isn't an edit of the card
        db.storeDao().insert(aStoreEntity())
        val stored = aLoyaltyCardEntity(id = cardId(1), label = "Gold card", useCount = 3, updatedAt = Instant.parse("2026-03-03T00:00:00Z"))
        dao.insert(stored)

        dao.resetUsage(cardId(1))

        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard).isEqualTo(stored.copy(useCount = 0, lastUsedAt = null))
    }

    @Test
    fun resetUsage_ofAnUnknownCard_returnsNull() = runTest { // #292
        assertThat(dao.resetUsage(cardId(9))).isNull()
    }

    @Test
    fun setUsage_writesBothColumns_andLeavesTheRestOfTheRowAlone() = runTest { // #292: Undo puts them back
        db.storeDao().insert(aStoreEntity())
        val stored = aLoyaltyCardEntity(id = cardId(1), useCount = 0, lastUsedAt = null, updatedAt = Instant.parse("2026-03-03T00:00:00Z"))
        dao.insert(stored)
        val lastUsed = Instant.parse("2026-04-04T00:00:00.004Z")

        dao.setUsage(cardId(1), useCount = 7, lastUsedAt = lastUsed)

        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard).isEqualTo(stored.copy(useCount = 7, lastUsedAt = lastUsed))
    }

    @Test
    fun resetUsages_zeroesThoseCardsOnly_andReturnsEachOnesUsageBefore() = runTest { // #292: Reset usage on My cards
        db.storeDao().insert(aStoreEntity())
        val usedA = Instant.parse("2026-04-04T00:00:00.004Z")
        val usedB = Instant.parse("2026-05-05T00:00:00.005Z")
        val usedC = Instant.parse("2026-06-06T00:00:00.006Z")
        dao.insert(aLoyaltyCardEntity(id = cardId(1), useCount = 4, lastUsedAt = usedA))
        dao.insert(aLoyaltyCardEntity(id = cardId(2), useCount = 0, lastUsedAt = null))
        dao.insert(aLoyaltyCardEntity(id = cardId(3), useCount = 7, lastUsedAt = usedB))
        dao.insert(aLoyaltyCardEntity(id = cardId(4), useCount = 5, lastUsedAt = usedC))

        val before = dao.resetUsages(setOf(cardId(1), cardId(2), cardId(3), cardId(99)))

        assertThat(before).containsExactly(
            cardId(1), CardUsageRow(4, usedA),
            cardId(2), CardUsageRow(0, null),
            cardId(3), CardUsageRow(7, usedB),
        )
        assertThat(usages()).containsExactly(
            cardId(1), CardUsageRow(0, null),
            cardId(2), CardUsageRow(0, null),
            cardId(3), CardUsageRow(0, null),
            cardId(4), CardUsageRow(5, usedC),
        )
    }

    @Test
    fun resetUsages_leavesUpdatedAtAndTheRestOfTheRowAlone() = runTest { // #292: a reset isn't an edit of the card
        db.storeDao().insert(aStoreEntity())
        val stored = aLoyaltyCardEntity(id = cardId(1), label = "Gold card", useCount = 3, updatedAt = Instant.parse("2026-03-03T00:00:00Z"))
        dao.insert(stored)

        dao.resetUsages(setOf(cardId(1)))

        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard).isEqualTo(stored.copy(useCount = 0, lastUsedAt = null))
    }

    @Test
    fun resetUsages_whenOneRowFails_changesNoCardAtAll() = runTest { // #292: one write, all or nothing
        db.storeDao().insert(aStoreEntity())
        val used = Instant.parse("2026-04-04T00:00:00.004Z")
        dao.insert(aLoyaltyCardEntity(id = cardId(1), useCount = 4, lastUsedAt = used))
        dao.insert(aLoyaltyCardEntity(id = cardId(2), useCount = 7, lastUsedAt = used))
        failUpdatesOf(cardId(2))

        val failure = runCatching { dao.resetUsages(setOf(cardId(1), cardId(2))) }.exceptionOrNull()

        assertThat(failure).isNotNull()
        assertThat(usages()).containsExactly(cardId(1), CardUsageRow(4, used), cardId(2), CardUsageRow(7, used))
    }

    @Test
    fun setUsages_writesEachCardsOwn_andSkipsAnUnknownCard() = runTest { // #292: Undo of a reset on My cards
        db.storeDao().insert(aStoreEntity())
        val stored = aLoyaltyCardEntity(id = cardId(1), label = "Gold card", useCount = 0, lastUsedAt = null)
        dao.insert(stored)
        dao.insert(aLoyaltyCardEntity(id = cardId(2), useCount = 0, lastUsedAt = null))
        val usedA = Instant.parse("2026-04-04T00:00:00.004Z")

        dao.setUsages(mapOf(cardId(1) to CardUsageRow(4, usedA), cardId(2) to CardUsageRow(7, null), cardId(99) to CardUsageRow(1, usedA)))

        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard).isEqualTo(stored.copy(useCount = 4, lastUsedAt = usedA))
        assertThat(usages()).containsExactly(cardId(1), CardUsageRow(4, usedA), cardId(2), CardUsageRow(7, null))
    }

    @Test
    fun setUsages_whenOneRowFails_putsBackNone() = runTest { // #292: one write, all or nothing
        db.storeDao().insert(aStoreEntity())
        dao.insert(aLoyaltyCardEntity(id = cardId(1), useCount = 0, lastUsedAt = null))
        dao.insert(aLoyaltyCardEntity(id = cardId(2), useCount = 0, lastUsedAt = null))
        failUpdatesOf(cardId(2))
        val used = Instant.parse("2026-04-04T00:00:00.004Z")

        val failure = runCatching { dao.setUsages(mapOf(cardId(1) to CardUsageRow(4, used), cardId(2) to CardUsageRow(7, used))) }.exceptionOrNull()

        assertThat(failure).isNotNull()
        assertThat(usages()).containsExactly(cardId(1), CardUsageRow(0, null), cardId(2), CardUsageRow(0, null))
    }

    /** Every card's usage by id, as stored. */
    private suspend fun usages() =
        dao.getAllWithStore().first().associate { it.loyaltyCard.id to CardUsageRow(it.loyaltyCard.useCount, it.loyaltyCard.lastUsedAt) }

    /** Makes SQLite abort any update of card [id]'s row, as a failing disk would part-way through a write. */
    private fun failUpdatesOf(id: String) {
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_update BEFORE UPDATE ON loyalty_cards WHEN OLD.id = '$id' BEGIN SELECT RAISE(ABORT, 'disk I/O error'); END"
        )
    }

    @Test
    fun updateEdit_writesTheEditedColumns_andLeavesTheRestAsStored() = runTest { // #8
        db.storeDao().insert(aStoreEntity(id = "first"))
        db.storeDao().insert(aStoreEntity(id = "second"))
        val stored = aLoyaltyCardEntity(
            id = cardId(1),
            storeId = "first",
            label = "Old label",
            number = "0042",
            scannedFormat = BarcodeFormat.EAN_13,
            createdAt = Instant.parse("2026-01-01T00:00:00Z"),
            lastUsedAt = Instant.parse("2026-02-02T00:00:00Z"),
            useCount = 7,
            note = "Expires in May",
            frontPhotoPath = "photos/front.jpg",
            backPhotoPath = "photos/back.jpg",
            updatedAt = Instant.parse("2026-03-03T00:00:00Z"),
        )
        dao.insert(stored)
        dao.insert(aLoyaltyCardEntity(id = cardId(2), storeId = "first", label = "Other"))

        dao.update(
            LoyaltyCardEdit(
                id = cardId(1),
                storeId = "second",
                label = null,
                number = "777",
                scannedFormat = null,
                barcodeFormat = BarcodeFormat.ITF,
                note = "PIN hint: birthday",
                frontPhotoPath = "new-front",
                backPhotoPath = null,
                showPhotoOnList = true,
                showPhotoOnWidget = true,
                updatedAt = Instant.parse("2026-04-04T00:00:00Z"),
            )
        )

        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard).isEqualTo(
            stored.copy(
                storeId = "second",
                label = null,
                number = "777",
                scannedFormat = null,
                barcodeFormat = BarcodeFormat.ITF,
                note = "PIN hint: birthday",
                frontPhotoPath = "new-front",
                backPhotoPath = null,
                showPhotoOnList = true,
                showPhotoOnWidget = true,
                updatedAt = Instant.parse("2026-04-04T00:00:00Z"),
            )
        )
        assertThat(dao.getByIdWithStore(cardId(2)).first()!!.loyaltyCard.label).isEqualTo("Other")
    }

    @Test
    fun updateReturningDroppedPhotos_returnsThePhotosTheEditNoLongerNames() = runTest { // #10
        db.storeDao().insert(aStoreEntity())
        dao.insert(aLoyaltyCardEntity(id = cardId(1), frontPhotoPath = "front", backPhotoPath = "back"))
        val edit = aLoyaltyCardEntity(id = cardId(1)).let {
            LoyaltyCardEdit(it.id, it.storeId, it.label, it.number, it.scannedFormat, it.barcodeFormat, it.note, "new-front", "back", it.showPhotoOnList, it.showPhotoOnWidget, it.updatedAt)
        }

        val dropped = dao.updateReturningDroppedPhotos(edit)

        assertThat(dropped).containsExactly("front")
        assertThat(dao.getByIdWithStore(cardId(1)).first()!!.loyaltyCard.frontPhotoPath).isEqualTo("new-front")
    }

    @Test
    fun deleteReturningPhotos_deletesThoseCardsOnly_andReturnsTheirPhotos() = runTest { // #10
        db.storeDao().insert(aStoreEntity())
        dao.insert(aLoyaltyCardEntity(id = cardId(1), frontPhotoPath = "front", backPhotoPath = "back"))
        dao.insert(aLoyaltyCardEntity(id = cardId(2), frontPhotoPath = "kept"))
        dao.insert(aLoyaltyCardEntity(id = cardId(3)))

        val photos = dao.deleteReturningPhotos(setOf(cardId(1), cardId(3), cardId(99)))

        assertThat(photos).containsExactly("front", "back")
        assertThat(dao.getAllWithStore().first().map { it.loyaltyCard.id }).containsExactly(cardId(2))
    }

    @Test
    fun deleteByIds_deletesThoseCardsOnly() = runTest { // #7: multi-select
        db.storeDao().insert(aStoreEntity())
        dao.insert(aLoyaltyCardEntity(id = cardId(1)))
        dao.insert(aLoyaltyCardEntity(id = cardId(2)))
        dao.insert(aLoyaltyCardEntity(id = cardId(3)))

        dao.deleteByIds(setOf(cardId(1), cardId(3), cardId(99)))

        assertThat(dao.getAllWithStore().first().map { it.loyaltyCard.id }).containsExactly(cardId(2))
    }

    @Test
    fun deletingAStore_deletesItsCards() = runTest {
        val store = aStoreEntity(id = "doomed")
        db.storeDao().insert(store)
        dao.insert(aLoyaltyCardEntity(id = cardId(1), storeId = "doomed"))

        db.storeDao().delete(store)

        assertThat(dao.getAllWithStore().first()).isEmpty()
    }
}
