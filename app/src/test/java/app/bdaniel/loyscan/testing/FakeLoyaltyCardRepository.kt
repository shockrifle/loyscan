package app.bdaniel.loyscan.testing

import app.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import app.bdaniel.loyscan.domain.CardUsage
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * In-memory [LoyaltyCardRepository]. Set [cards] to drive what observers see. With [photos], [update] deletes the photos
 * the edit drops from it, as the Room repository does (#141); without, photo files are left alone. With [stores], a new
 * store given to [add] or [update] is saved there with the card, both or neither, unless its id is taken (#349).
 */
class FakeLoyaltyCardRepository(
    cards: List<LoyaltyCard> = emptyList(),
    private val now: Instant = SOME_INSTANT,
    private val photos: FakeCardPhotos? = null,
    private val stores: FakeStoreRepository? = null,
) : LoyaltyCardRepository {

    val cards = MutableStateFlow(cards)

    /** When set, [add] throws it instead of saving, as Room does on a failed insert. */
    var addFailure: Exception? = null

    /** When set, [update] throws it instead of saving. */
    var updateFailure: Exception? = null

    /** When set, [delete] and [deleteAll] throw it instead of deleting. */
    var deleteFailure: Exception? = null

    /** When set, [recordUse] suspends until it completes, before writing: a use being written (#292, review of PR #306). */
    var recordUseStartGate: CompletableDeferred<Unit>? = null

    /** When set, [recordUse] throws it instead of counting, as a failed Room write does (#292). */
    var recordUseFailure: Exception? = null

    /** When set, [resetUsage] and [resetUsages] throw it instead of resetting (#292). */
    var resetUsageFailure: Exception? = null

    /** When set, [resetUsage] and [resetUsages] suspend until it completes, before writing. */
    var resetUsageGate: CompletableDeferred<Unit>? = null

    /** When set, [restoreUsage] and [restoreUsages] throw it instead of writing (#292). */
    var restoreUsageFailure: Exception? = null

    /** When set, [restoreUsage] and [restoreUsages] suspend until it completes, before writing. */
    var restoreUsageGate: CompletableDeferred<Unit>? = null

    /** When set, [add] suspends until it completes, as a Room insert in progress does. */
    var addGate: CompletableDeferred<Unit>? = null

    /** When set, [update] suspends until it completes. */
    var updateGate: CompletableDeferred<Unit>? = null

    /** When set, [delete] and [deleteAll] suspend until it completes, as a Room delete in progress does. */
    var deleteGate: CompletableDeferred<Unit>? = null

    /**
     * When set, [recordUse] suspends until it completes, after writing: a use whose row is written but whose call hasn't
     * returned yet, so a caller cancelled meanwhile has still counted it (#292).
     */
    var recordUseGate: CompletableDeferred<Unit>? = null

    /** When set, [getAllWithStore] emits nothing until it completes, as Room before its first query returns. */
    var loadGate: CompletableDeferred<Unit>? = null

    /** When set, [getByIdWithStore] emits nothing until it completes, as Room before its first query returns (#67). */
    var cardLoadGate: CompletableDeferred<Unit>? = null

    /** How many times [delete] or [deleteAll] was called. */
    var deleteCalls = 0
        private set

    override fun getAllWithStore(): Flow<List<LoyaltyCard>> = flow {
        loadGate?.await()
        emitAll(cards)
    }

    override fun getByIdWithStore(id: String): Flow<LoyaltyCard?> = flow {
        cardLoadGate?.await()
        emitAll(cards.map { all -> all.firstOrNull { it.id == id } })
    }

    /** Like the Room repository: counts a use at [now] on the card with this id, if there is one. */
    override suspend fun recordUse(id: String) {
        recordUseStartGate?.await()
        recordUseFailure?.let { throw it }
        cards.value = cards.value.map { if (it.id == id) it.copy(useCount = it.useCount + 1, lastUsedAt = now) else it }
        recordUseGate?.await()
    }

    /** Like the Room repository: the card's usage before, `null` for an unknown id; only the two usage fields change. */
    override suspend fun resetUsage(id: String): CardUsage? {
        resetUsageGate?.await()
        resetUsageFailure?.let { throw it }
        val before = cards.value.firstOrNull { it.id == id }?.let { CardUsage(it.useCount, it.lastUsedAt) }
        cards.value = cards.value.map { if (it.id == id) it.copy(useCount = 0, lastUsedAt = null) else it }
        return before
    }

    override suspend fun restoreUsage(id: String, usage: CardUsage) {
        restoreUsageGate?.await()
        restoreUsageFailure?.let { throw it }
        cards.value = cards.value.map { if (it.id == id) it.copy(useCount = usage.useCount, lastUsedAt = usage.lastUsedAt) else it }
    }

    /** Like the Room repository: each card's usage before, by id, unknown ids skipped; a failure changes no card. */
    override suspend fun resetUsages(ids: Set<String>): Map<String, CardUsage> {
        resetUsageGate?.await()
        resetUsageFailure?.let { throw it }
        val before = cards.value.filter { it.id in ids }.associate { it.id to CardUsage(it.useCount, it.lastUsedAt) }
        cards.value = cards.value.map { if (it.id in ids) it.copy(useCount = 0, lastUsedAt = null) else it }
        return before
    }

    override suspend fun restoreUsages(usages: Map<String, CardUsage>) {
        restoreUsageGate?.await()
        restoreUsageFailure?.let { throw it }
        cards.value = cards.value.map { card -> usages[card.id]?.let { card.copy(useCount = it.useCount, lastUsedAt = it.lastUsedAt) } ?: card }
    }

    private fun saveIfMissing(newStore: Store?) {
        if (newStore == null) return
        val saved = checkNotNull(stores) { "Give the fake a FakeStoreRepository to save a new store into" }.stores
        if (saved.value.none { it.id == newStore.id }) saved.value += newStore
    }

    override suspend fun add(card: LoyaltyCard, newStore: Store?) {
        addGate?.await()
        addFailure?.let { throw it }
        saveIfMissing(newStore)
        cards.value += card
    }

    /**
     * Like the Room repository: only the store, label, number, scanned format, barcode format (#187), note, photos and `updatedAt` change, and
     * a photo the edit replaces or removes is deleted from [photos].
     */
    override suspend fun update(card: LoyaltyCard, newStore: Store?) {
        updateGate?.await()
        updateFailure?.let { throw it }
        saveIfMissing(newStore)
        val stored = cards.value.firstOrNull { it.id == card.id }
        if (stored != null) {
            val kept = setOf(card.frontPhotoPath, card.backPhotoPath)
            photos?.delete(listOfNotNull(stored.frontPhotoPath, stored.backPhotoPath).filterNot { it in kept })
        }
        cards.value = cards.value.map {
            if (it.id != card.id) it
            else it.copy(
                store = card.store,
                label = card.label,
                number = card.number,
                scannedFormat = card.scannedFormat,
                barcodeFormat = card.barcodeFormat,
                note = card.note,
                frontPhotoPath = card.frontPhotoPath,
                backPhotoPath = card.backPhotoPath,
                showPhotoOnList = card.showPhotoOnList,
                showPhotoOnWidget = card.showPhotoOnWidget,
                updatedAt = card.updatedAt,
            )
        }
    }

    override fun countForStore(storeId: String): Flow<Int> = cards.map { all -> all.count { it.store.id == storeId } }

    override suspend fun delete(id: String) {
        deleteCalls++
        deleteGate?.await()
        deleteFailure?.let { throw it }
        cards.value = cards.value.filterNot { it.id == id }
    }

    override suspend fun deleteAll(ids: Set<String>) {
        deleteCalls++
        deleteGate?.await()
        deleteFailure?.let { throw it }
        cards.value = cards.value.filterNot { it.id in ids }
    }
}
