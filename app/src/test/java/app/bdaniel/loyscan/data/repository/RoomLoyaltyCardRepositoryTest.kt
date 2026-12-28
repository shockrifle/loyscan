package app.bdaniel.loyscan.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.data.photos.FileCardPhotos
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.CardUsage
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.testing.aLoyaltyCard
import app.bdaniel.loyscan.testing.aLoyaltyCardEntity
import app.bdaniel.loyscan.testing.aStore
import app.bdaniel.loyscan.testing.aStoreEntity
import app.bdaniel.loyscan.testing.cardId
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The Room-backed repository over a real in-memory database: DAO rows come out as domain models. */
@RunWith(AndroidJUnit4::class)
class RoomLoyaltyCardRepositoryTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var photos: FileCardPhotos
    private lateinit var repository: RoomLoyaltyCardRepository

    private val store = aStore(id = "other", name = "Other Store", color = "#112233")
    private val card = aLoyaltyCard(id = cardId(3), label = "Gold card", store = store, number = "0042")
    private val newStore = aStore(
        id = "0b7e5b1c-3f0e-4c11-9f43-2a6d2f1c9e01", name = "My Gym", color = "#AA0011", isCustom = true,
        defaultBarcodeFormat = BarcodeFormat.QR_CODE,
        cardNumberRule = CardNumberRule(id = "example", format = BarcodeFormat.CODE_128, minLength = 4, maxLength = 4, prefix = "99"),
        updatedAt = Instant.parse("2026-12-24T10:00:00Z"),
    )

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        photos = FileCardPhotos(temporaryFolder.newFolder("card_photos"), ApplicationProvider.getApplicationContext<Context>().contentResolver)
        repository = RoomLoyaltyCardRepository(db.loyaltyCardDao(), Clock.fixed(NOW, ZoneOffset.UTC), photos)
        db.storeDao().insert(aStoreEntity(id = "other", name = "Other Store", color = "#112233"))
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(3), label = "Gold card", storeId = "other", number = "0042"))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun getAllWithStore_returnsDomainCards() = runTest {
        assertThat(repository.getAllWithStore().first()).containsExactly(card)
    }

    @Test
    fun getByIdWithStore_emitsAgain_whenItsCustomStoresColourChanges() = runTest { // #226: an open card redraws
        db.storeDao().insert(aStoreEntity(id = "custom", name = "My Shop", color = "#1E5AA8", isCustom = true))
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(4), storeId = "custom"))
        val stores = RoomStoreRepository(db.storeDao(), photos)

        repository.getByIdWithStore(cardId(4)).test {
            val shown = awaitItem()!!
            assertThat(shown.store.color).isEqualTo("#1E5AA8")

            stores.update(shown.store.copy(color = "#EF6C00"))
            assertThat(awaitItem()!!.store.color).isEqualTo("#EF6C00")
        }
    }

    @Test
    fun getAllWithStore_emitsAgain_whenItsStoresLogoIsSetOrRemoved() = runTest { // #181: the widget redraws on it
        val stores = RoomStoreRepository(db.storeDao(), photos)

        repository.getAllWithStore().test {
            assertThat(awaitItem().single().store.logo).isNull()

            stores.setLogo("other", "logo-1")
            assertThat(awaitItem().single().store.logo).isEqualTo("logo-1")

            stores.setLogo("other", null)
            assertThat(awaitItem().single().store.logo).isNull()
        }
    }

    @Test
    fun getAllWithStore_emitsAgain_onAUse_aResetAndItsUndo_anEdit_andADelete() = runTest { // #23: the shortcuts follow it
        repository.getAllWithStore().test {
            assertThat(awaitItem().single().useCount).isEqualTo(0)

            repository.recordUse(cardId(3))
            assertThat(awaitItem().single().useCount).isEqualTo(1)

            val before = repository.resetUsages(setOf(cardId(3)))
            assertThat(awaitItem().single().useCount).isEqualTo(0)

            repository.restoreUsages(before)
            assertThat(awaitItem().single().useCount).isEqualTo(1)

            repository.update(card.copy(label = "Family", useCount = 1, lastUsedAt = NOW))
            assertThat(awaitItem().single().label).isEqualTo("Family")

            repository.delete(cardId(3))
            assertThat(awaitItem()).isEmpty()
        }
    }

    @Test
    fun getByIdWithStore_returnsTheDomainCard() = runTest {
        assertThat(repository.getByIdWithStore(cardId(3)).first()).isEqualTo(card)
    }

    @Test
    fun add_withANewStore_savesBoth() = runTest { // #349: a shared card's store is made when the card is saved
        val shared = aLoyaltyCard(id = cardId(4), store = newStore, number = "1234")

        repository.add(shared, newStore)

        assertThat(repository.getByIdWithStore(cardId(4)).first()).isEqualTo(shared)
        assertThat(storesNamed("My Gym")).containsExactly(newStore)
    }

    @Test
    fun add_withANewStoreWhoseIdIsTaken_keepsTheStoreHere_andSavesTheCardInIt() = runTest { // #349
        repository.add(aLoyaltyCard(id = cardId(4), store = newStore), newStore)

        val renamed = newStore.copy(name = "Another name", color = "#000000")
        repository.add(aLoyaltyCard(id = cardId(5), store = renamed), renamed)

        assertThat(repository.getByIdWithStore(cardId(5)).first()!!.store).isEqualTo(newStore)
        assertThat(storesNamed("Another name")).isEmpty()
    }

    @Test
    fun add_thatFails_leavesNoNewStore() = runTest { // #349
        val taken = aLoyaltyCard(id = cardId(3), store = newStore)

        val failure = runCatching { repository.add(taken, newStore) }.exceptionOrNull()

        assertThat(failure).isNotNull()
        assertThat(storesNamed("My Gym")).isEmpty()
        assertThat(repository.getAllWithStore().first()).containsExactly(card)
    }

    @Test
    fun update_withANewStore_savesIt_andMovesTheCardToIt() = runTest { // #349
        repository.update(card.copy(store = newStore), newStore)

        assertThat(repository.getByIdWithStore(cardId(3)).first()).isEqualTo(card.copy(store = newStore))
        assertThat(storesNamed("My Gym")).containsExactly(newStore)
    }

    @Test
    fun update_thatFails_leavesNoNewStore() = runTest { // #349
        // SQLite aborts the card's update after the store's insert, as a failing disk would.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_update BEFORE UPDATE ON loyalty_cards BEGIN SELECT RAISE(ABORT, 'disk I/O error'); END"
        )

        val failure = runCatching { repository.update(card.copy(store = newStore), newStore) }.exceptionOrNull()

        assertThat(failure).isNotNull()
        assertThat(storesNamed("My Gym")).isEmpty()
        assertThat(repository.getAllWithStore().first()).containsExactly(card)
    }

    private suspend fun storesNamed(name: String) =
        RoomStoreRepository(db.storeDao(), photos).getAll().first().filter { it.name == name }

    @Test
    fun recordUse_countsAUseAtTheClocksTime() = runTest {
        repository.recordUse(cardId(3))

        assertThat(repository.getByIdWithStore(cardId(3)).first()).isEqualTo(card.copy(useCount = 1, lastUsedAt = NOW))
    }

    @Test
    fun resetUsage_readsBackAsNeverUsed_andReturnsTheUsageBefore() = runTest { // #292
        repository.recordUse(cardId(3))
        repository.recordUse(cardId(3))

        val before = repository.resetUsage(cardId(3))

        assertThat(before).isEqualTo(CardUsage(useCount = 2, lastUsedAt = NOW))
        assertThat(repository.getByIdWithStore(cardId(3)).first()).isEqualTo(card.copy(useCount = 0, lastUsedAt = null))
    }

    @Test
    fun resetUsage_ofAnUnknownCard_returnsNull() = runTest { // #292
        assertThat(repository.resetUsage(cardId(9))).isNull()
    }

    @Test
    fun restoreUsage_putsBackBothColumns_andKeepsAnEditMadeInBetween() = runTest { // #292: Undo
        repository.recordUse(cardId(3))
        val before = repository.resetUsage(cardId(3))!!
        repository.update(card.copy(label = "Silver card"))

        repository.restoreUsage(cardId(3), before)

        assertThat(repository.getByIdWithStore(cardId(3)).first())
            .isEqualTo(card.copy(label = "Silver card", useCount = 1, lastUsedAt = NOW))
    }

    @Test
    fun resetUsages_readsBackAsNeverUsed_andReturnsEachCardsUsageBefore() = runTest { // #292: Reset usage on My cards
        val other = aLoyaltyCard(id = cardId(4), store = store, label = "Other card")
        repository.add(other)
        repository.recordUse(cardId(3))
        repository.recordUse(cardId(3))

        val before = repository.resetUsages(setOf(cardId(3), cardId(4), cardId(9)))

        assertThat(before).containsExactly(cardId(3), CardUsage(useCount = 2, lastUsedAt = NOW), cardId(4), CardUsage(useCount = 0, lastUsedAt = null))
        assertThat(repository.getAllWithStore().first()).containsExactly(card.copy(useCount = 0, lastUsedAt = null), other)
    }

    @Test
    fun restoreUsages_putsBackEachCardsOwn_keepsAnEditInBetween_andSkipsADeletedCard() = runTest { // #292: Undo
        val other = aLoyaltyCard(id = cardId(4), store = store, label = "Other card")
        repository.add(other)
        repository.recordUse(cardId(3))
        repository.recordUse(cardId(4))
        repository.recordUse(cardId(4))
        val before = repository.resetUsages(setOf(cardId(3), cardId(4)))
        repository.update(card.copy(label = "Silver card"))
        repository.delete(cardId(4))

        repository.restoreUsages(before)

        assertThat(repository.getAllWithStore().first()).containsExactly(card.copy(label = "Silver card", useCount = 1, lastUsedAt = NOW))
    }

    @Test
    fun add_storesTheCard_andItReadsBackWithItsStore() = runTest {
        val added = aLoyaltyCard(id = cardId(4), store = store, label = null, number = "5901234123457", scannedFormat = BarcodeFormat.EAN_13, showPhotoOnList = true, showPhotoOnWidget = true)

        repository.add(added)

        assertThat(repository.getByIdWithStore(cardId(4)).first()).isEqualTo(added)
    }

    @Test
    fun update_savesTheEdit_butKeepsTheStoredUseAndCreation() = runTest { // #8, note: #9, photos: #10, photo on the list: #184, on the widget: #185
        repository.recordUse(cardId(3))
        val edited = card.copy(
            label = null,
            number = "777",
            scannedFormat = BarcodeFormat.QR_CODE,
            note = "PIN hint: birthday",
            frontPhotoPath = "front",
            backPhotoPath = "back",
            showPhotoOnList = true,
            showPhotoOnWidget = true,
            updatedAt = NOW,
            // An edit doesn't change these, whatever the card passed in says.
            createdAt = NOW,
            useCount = 0,
            lastUsedAt = null,
        )

        repository.update(edited)

        assertThat(repository.getByIdWithStore(cardId(3)).first()).isEqualTo(
            card.copy(
                label = null,
                number = "777",
                scannedFormat = BarcodeFormat.QR_CODE,
                note = "PIN hint: birthday",
                frontPhotoPath = "front",
                backPhotoPath = "back",
                showPhotoOnList = true,
                showPhotoOnWidget = true,
                updatedAt = NOW,
                useCount = 1,
                lastUsedAt = NOW,
            )
        )
    }

    @Test
    fun update_deletesAReplacedOrRemovedPhoto_andKeepsTheOthers() = runTest { // #10
        val replaced = storedPhoto("replaced")
        val removed = storedPhoto("removed")
        val replacement = storedPhoto("replacement")
        val anotherCards = storedPhoto("another")
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(4), storeId = "other", frontPhotoPath = "another"))
        repository.update(card.copy(frontPhotoPath = "replaced", backPhotoPath = "removed"))

        repository.update(card.copy(frontPhotoPath = "replacement", backPhotoPath = null))

        assertThat(replaced.exists()).isFalse()
        assertThat(removed.exists()).isFalse()
        assertThat(replacement.exists()).isTrue()
        assertThat(anotherCards.exists()).isTrue()
    }

    @Test
    fun update_keepingThePhotos_deletesNone() = runTest { // #10
        val front = storedPhoto("front")
        repository.update(card.copy(frontPhotoPath = "front"))

        repository.update(card.copy(label = "Renamed", frontPhotoPath = "front"))

        assertThat(front.exists()).isTrue()
    }

    @Test
    fun delete_removesTheCard() = runTest {
        repository.delete(cardId(3))

        assertThat(repository.getByIdWithStore(cardId(3)).first()).isNull()
    }

    @Test
    fun delete_deletesTheCardsPhotos() = runTest { // #10, from the card's screen
        val front = storedPhoto("front")
        val back = storedPhoto("back")
        repository.update(card.copy(frontPhotoPath = "front", backPhotoPath = "back"))

        repository.delete(cardId(3))

        assertThat(front.exists()).isFalse()
        assertThat(back.exists()).isFalse()
    }

    @Test
    fun deleteAll_deletesThoseCardsPhotos_only() = runTest { // #10, multi-select
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(4), storeId = "other", frontPhotoPath = "fourth"))
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(5), storeId = "other", backPhotoPath = "fifth"))
        repository.update(card.copy(backPhotoPath = "third"))
        val third = storedPhoto("third")
        val fourth = storedPhoto("fourth")
        val fifth = storedPhoto("fifth")

        repository.deleteAll(setOf(cardId(3), cardId(4)))

        assertThat(third.exists()).isFalse()
        assertThat(fourth.exists()).isFalse()
        assertThat(fifth.exists()).isTrue()
    }

    @Test
    fun deleteAll_removesThoseCards() = runTest { // #7: multi-select
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(4), storeId = "other"))
        db.loyaltyCardDao().insert(aLoyaltyCardEntity(id = cardId(5), storeId = "other"))

        repository.deleteAll(setOf(cardId(3), cardId(4)))

        assertThat(repository.getAllWithStore().first().map { it.id }).containsExactly(cardId(5))
    }

    @Test
    fun getByIdWithStore_unknownId_emitsNull() = runTest {
        assertThat(repository.getByIdWithStore(cardId(99)).first()).isNull()
    }

    @Test
    fun countForStore_countsThatStoresCards_andFollowsChanges() = runTest { // #53
        db.storeDao().insert(aStoreEntity(id = "empty", name = "Empty Store"))

        assertThat(repository.countForStore("other").first()).isEqualTo(1)
        assertThat(repository.countForStore("empty").first()).isEqualTo(0)

        repository.add(aLoyaltyCard(id = cardId(4), store = store))

        assertThat(repository.countForStore("other").first()).isEqualTo(2)
    }

    /** A photo file as [FileCardPhotos] keeps it, named [name]. */
    private fun storedPhoto(name: String): File = photos.file(name).apply { writeBytes(byteArrayOf(1)) }

    private companion object {
        val NOW: Instant = Instant.parse("2026-05-05T05:05:05Z")
    }
}
