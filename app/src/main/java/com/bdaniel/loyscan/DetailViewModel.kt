package com.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.bdaniel.loyscan.data.photos.CardPhotos
import com.bdaniel.loyscan.data.photos.withoutMissing
import com.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import com.bdaniel.loyscan.domain.LoyaltyCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class DetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val loyaltyCardRepository: LoyaltyCardRepository,
    private val photos: CardPhotos,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<Detail>()
    private val cardId = route.cardId

    init {
        // Once per opened card: the ViewModel outlives rotation, so turning the phone doesn't count again.
        if (route.countUse) viewModelScope.launch { loyaltyCardRepository.recordUse(cardId) }
    }

    /** The card as stored; `null` when no card has the route's id. */
    private val stored = loyaltyCardRepository.getByIdWithStore(cardId)

    /** The card, or the last one shown once it is gone ([gone]): the band keeps its store. */
    val card: StateFlow<LoyaltyCard> =
        stored
            .filterNotNull()
            .map { photos.withoutMissing(it) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = LoyaltyCard.EMPTY
            )

    private val _deletion = MutableStateFlow(Deletion.NONE)

    /**
     * No card has the route's id (#67): deleted elsewhere, or never there (a stale route). Not before the repository's
     * first answer, and not while this screen's own delete runs or once it is done: that screen goes back instead.
     */
    val gone: StateFlow<Boolean> =
        combine(stored.map { it == null }, _deletion) { missing, deletion ->
            missing && deletion != Deletion.DELETING && deletion != Deletion.DELETED
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = false
        )

    /** Where deleting the card stands; [Deletion.DELETED] once it is gone. */
    val deletion: StateFlow<Deletion> = _deletion.asStateFlow()

    /** Deletes the card (#8). If that fails, [deletion] says so and it can be tried again. */
    fun delete() {
        if (_deletion.value == Deletion.DELETING || _deletion.value == Deletion.DELETED) return
        _deletion.value = Deletion.DELETING
        viewModelScope.launch {
            _deletion.value = try {
                // A delete still running when the card closes (Back) is finished (#65).
                withContext(NonCancellable) { loyaltyCardRepository.delete(cardId) }
                Deletion.DELETED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a failed delete mustn't crash the screen, as a failed save mustn't (#49)
                Timber.e(e, "Couldn't delete the card")
                Deletion.FAILED
            }
        }
    }

    /** The delete dialog was closed: a failure is forgotten, so the dialog opens afresh next time. */
    fun dismissDeletion() {
        if (_deletion.value == Deletion.FAILED) _deletion.value = Deletion.NONE
    }
}