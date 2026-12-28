package app.bdaniel.loyscan.data.repository

import app.bdaniel.loyscan.domain.CardUsage
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.Store
import kotlinx.coroutines.flow.Flow

/** Cards with their store, as domain models. ViewModels depend on this; tests swap in a fake. */
interface LoyaltyCardRepository {

    fun getAllWithStore(): Flow<List<LoyaltyCard>>

    /** Emits `null` while no card has this id (never existed, or deleted). */
    fun getByIdWithStore(id: String): Flow<LoyaltyCard?>

    /** Counts one use of the card, now. Does nothing for an unknown id. */
    suspend fun recordUse(id: String)

    /**
     * Sets the card's usage to never used, in one write that leaves `updatedAt` alone (#292: a reset isn't an edit), and
     * returns the usage it had, for an Undo; `null` for an unknown id.
     */
    suspend fun resetUsage(id: String): CardUsage?

    /** Puts back a card's usage, e.g. the one [resetUsage] returned; the rest of the row stays as stored. */
    suspend fun restoreUsage(id: String, usage: CardUsage)

    /**
     * Sets these cards' usage to never used, in one write (#292: Reset usage on My cards; all or none) that leaves
     * `updatedAt` alone, and returns each one's usage before, by id, for an Undo. Unknown ids are skipped.
     */
    suspend fun resetUsages(ids: Set<String>): Map<String, CardUsage>

    /** Puts back each card's usage, e.g. what [resetUsages] returned, in one write. A card gone since is skipped. */
    suspend fun restoreUsages(usages: Map<String, CardUsage>)

    /**
     * Saves a new card. Its store must already exist, or be [newStore] (#349: a shared card's), which is saved with the
     * card in one write, both or neither. A store that already has [newStore]'s id is kept as it is.
     */
    suspend fun add(card: LoyaltyCard, newStore: Store? = null)

    /**
     * Saves an edit of an existing card (#8): its store, label, number, scanned format, note (#9), photos (#10) and
     * `updatedAt`. Its creation time and uses stay as stored. A photo the edit replaces or removes is deleted. Does
     * nothing for an unknown id, but [newStore] is saved first, as [add] does.
     */
    suspend fun update(card: LoyaltyCard, newStore: Store? = null)

    /** Deletes the card and its photos (#10). Does nothing for an unknown id. */
    suspend fun delete(id: String)

    /** Deletes these cards and their photos in one write (#7: multi-select). Unknown ids are skipped. */
    suspend fun deleteAll(ids: Set<String>)

    /** How many cards the store [storeId] has, updated as cards change (#53). */
    fun countForStore(storeId: String): Flow<Int>
}
