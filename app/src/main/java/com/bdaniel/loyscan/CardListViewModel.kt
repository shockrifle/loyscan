package com.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bdaniel.loyscan.data.photos.CardPhotos
import com.bdaniel.loyscan.data.photos.withoutMissing
import com.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import com.bdaniel.loyscan.data.repository.UserPreferencesRepository
import com.bdaniel.loyscan.domain.CardSort
import com.bdaniel.loyscan.domain.CardUsage
import com.bdaniel.loyscan.domain.LoyaltyCard
import com.bdaniel.loyscan.domain.search
import com.bdaniel.loyscan.domain.sortedBy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

/**
 * The user's cards in the chosen sort order (#7), narrowed by a search, and the ones selected to be deleted or edited.
 * A card's photos whose files are missing are left off it, as on the card screen.
 * The sort is a stored preference; the query and the selection live in the saved state, so they survive process death
 * but not a restart.
 */
@HiltViewModel
class CardListViewModel @Inject constructor(
    private val loyaltyCardRepository: LoyaltyCardRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val savedStateHandle: SavedStateHandle,
    private val photos: CardPhotos,
) : ViewModel() {

    val query: StateFlow<String> = savedStateHandle.getStateFlow(QUERY, "")

    val sort: StateFlow<CardSort> = userPreferencesRepository.cardSort.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CardSort.NAME
    )

    /** `null` until the cards and the sort have loaded, so an empty result is told apart from not knowing yet. */
    val cards: StateFlow<List<LoyaltyCard>?> =
        combine(
            loyaltyCardRepository.getAllWithStore()
                // With no card left (the last one deleted), an old search would hide the empty state and the next card.
                .onEach { if (it.isEmpty()) savedStateHandle[QUERY] = "" }
                // A front photo whose file is missing is no tile photo, not an empty image (#89).
                .map { cards -> photos.withoutMissing(cards) },
            userPreferencesRepository.cardSort,
            query,
        ) { cards, sort, query ->
            cards.sortedBy(sort).search(query)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    /** A new search ends the selection, so a card the search hides is never selected, nor deleted. */
    fun onQueryChange(query: String) {
        if (query != this.query.value) clearSelection()
        savedStateHandle[QUERY] = query
    }

    /** A sort that can't be saved is not applied: the list keeps the stored one. */
    fun onSortChange(sort: CardSort) {
        viewModelScope.launch {
            try {
                userPreferencesRepository.setCardSort(sort)
            } catch (exception: IOException) {
                Timber.e(exception, "Couldn't save the card sort")
            }
        }
    }

    private val storedSelection: StateFlow<List<String>> = savedStateHandle.getStateFlow(SELECTION, emptyList())

    /**
     * The ids of the selected cards (long-press multi-select), in the saved state. A card deleted elsewhere drops out;
     * until the cards have loaded (after process death), the saved ids stand.
     */
    val selection: StateFlow<Set<String>> =
        combine(storedSelection, cards) { selected, cards ->
            if (cards == null) selected.toSet() else cards.map { it.id }.filter { it in selected }.toSet()
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            // The saved ids from the first frame, or a selection restored after process death would start empty.
            initialValue = storedSelection.value.toSet()
        )

    private val _deletion = MutableStateFlow(Deletion.NONE)

    /** Where deleting the selected cards stands. Once they are gone, the selection ends and this is back to NONE. */
    val deletion: StateFlow<Deletion> = _deletion.asStateFlow()

    /** Selects the card, or deselects it if it is selected. */
    fun toggleSelection(id: String) {
        val selected = storedSelection.value
        savedStateHandle[SELECTION] = ArrayList(if (id in selected) selected - id else selected + id)
    }

    fun clearSelection() {
        savedStateHandle[SELECTION] = ArrayList<String>()
    }

    /** Deletes the selected cards in one write. If that fails, [deletion] says so and it can be tried again. */
    fun deleteSelection() {
        if (_deletion.value == Deletion.DELETING) return
        // From the saved state, not [selection], which only follows while the screen observes it.
        val ids = storedSelection.value.toSet()
        _deletion.value = Deletion.DELETING
        viewModelScope.launch {
            _deletion.value = try {
                // A delete still running when the list is cleared is finished, as on the card screen (#65).
                withContext(NonCancellable) { loyaltyCardRepository.deleteAll(ids) }
                clearSelection()
                Deletion.NONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a failed delete mustn't crash the list, as a failed save mustn't (#49)
                Timber.e(e, "Couldn't delete the cards")
                Deletion.FAILED
            }
        }
    }

    /** The delete dialog was closed: a failure is forgotten, so the dialog opens afresh next time. */
    fun dismissDeletion() {
        if (_deletion.value == Deletion.FAILED) _deletion.value = Deletion.NONE
    }

    /**
     * Whether Reset usage has anything to reset (#292): a selected card with a use or a last-used date, as on the card
     * screen, so it also clears a stray date.
     */
    val canResetUsage: StateFlow<Boolean> =
        combine(selection, cards) { selected, cards ->
            cards.orEmpty().any { it.id in selected && (it.useCount > 0 || it.lastUsedAt != null) }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false
        )

    private val _undo = MutableStateFlow<UsagesUndo?>(null)

    /** What the last Reset usage cleared, for its Undo (#292); `null` once it is used, forgotten or there is none. */
    val undo: StateFlow<UsagesUndo?> = _undo.asStateFlow()

    /** A reset is being written: a second tap meanwhile is ignored, so the Undo keeps the usage from before the first. */
    private var resettingUsage = false

    /** Counts the times the list was left ([forgetUndo] without an Undo): a reset still being written then offers none. */
    private var undoForgotten = 0

    /**
     * Sets the selected cards' usage to never used in one write (#292), ends the selection and offers the Undo. If the
     * write fails, it is logged and the cards stay selected, so it can be tried again.
     */
    fun resetSelectionUsage() {
        // From the saved state, as a delete takes them; cards deleted elsewhere since are skipped by the write.
        val ids = storedSelection.value.toSet()
        if (resettingUsage || ids.isEmpty()) return
        resettingUsage = true
        val forgotten = undoForgotten
        viewModelScope.launch {
            try {
                // Finished even if the list is cleared meanwhile, as a delete is (#65).
                val before = withContext(NonCancellable) { loyaltyCardRepository.resetUsages(ids) }
                clearSelection()
                // With every selected card gone, nothing was reset, so there is nothing to undo.
                if (before.isNotEmpty() && forgotten == undoForgotten) _undo.value = UsagesUndo(before)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a failed write mustn't crash the list, as a failed delete mustn't (#49)
                Timber.e(e, "Couldn't reset the cards' usage")
            } finally {
                resettingUsage = false
            }
        }
    }

    /** Puts back each card's usage [undo] holds, if it is still the Undo on offer. */
    fun undoReset(undo: UsagesUndo) {
        if (_undo.value !== undo) return
        _undo.value = null
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { loyaltyCardRepository.restoreUsages(undo.before) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't undo the usage reset")
            }
        }
    }

    /**
     * Ends Undo: [undo]'s, if it is still the one on offer (its snackbar ended), or, without one, any (the list was
     * left), a reset still being written included.
     */
    fun forgetUndo(undo: UsagesUndo? = null) {
        if (undo != null) {
            // Only that snackbar's end: a reset being written meanwhile still offers its own Undo (review of PR #307).
            if (_undo.value === undo) _undo.value = null
            return
        }
        undoForgotten++
        _undo.value = null
    }

    private companion object {
        const val QUERY = "query"
        const val SELECTION = "selection"
    }
}

/** What Reset usage cleared on My cards, each card's usage by id, for its Undo (#292). Not a data class: each reset's Undo is its own. */
class UsagesUndo(val before: Map<String, CardUsage>) {
    /** How many cards were reset. */
    val count: Int get() = before.size
}
