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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@HiltViewModel
class DetailViewModel(
    savedStateHandle: SavedStateHandle,
    private val loyaltyCardRepository: LoyaltyCardRepository,
    private val photos: CardPhotos,
    /** How long the screen must stay resumed before the opening counts as a use (#292). */
    private val useDelay: Duration,
) : ViewModel() {

    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        loyaltyCardRepository: LoyaltyCardRepository,
        photos: CardPhotos,
    ) : this(savedStateHandle, loyaltyCardRepository, photos, USE_DELAY)

    private val route = savedStateHandle.toRoute<Detail>()
    private val cardId = route.cardId

    /**
     * This opening's use is counted, or never will be: once per ViewModel, which outlives a rotation. Not right after
     * adding or editing the card (`Detail.countUse`).
     */
    private var useSettled = !route.countUse

    /** Counts the use once the screen has been resumed for [useDelay] in a row; [onPaused] cancels it. */
    private var useTimer: Job? = null

    /** Between [onResumed] and [onPaused]: a failed delete starts the [useDelay] again only then. */
    private var resumed = false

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
        // A card being deleted isn't used at a till, even when the screen stays resumed past [useDelay] meanwhile.
        val useWasSettled = useSettled
        useSettled = true
        useTimer?.cancel()
        viewModelScope.launch {
            _deletion.value = try {
                // A delete still running when the card closes (Back) is finished (#65).
                withContext(NonCancellable) { loyaltyCardRepository.delete(cardId) }
                Deletion.DELETED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a failed delete mustn't crash the screen, as a failed save mustn't (#49)
                Timber.e(e, "Couldn't delete the card")
                // The card stays: its opening can still count, after a fresh [useDelay] (review of PR #305).
                useSettled = useWasSettled
                if (resumed) onResumed()
                Deletion.FAILED
            }
        }
    }

    /**
     * The card screen is resumed: a misclick or a glance (Back, Edit or another app within [useDelay]) isn't a use at a
     * till, so the use counts only once it has stayed resumed that long (#292). Overlays (scan mode, the photo viewer,
     * the delete dialog) keep it resumed.
     */
    fun onResumed() {
        resumed = true
        if (useSettled || useTimer?.isActive == true) return
        useTimer = viewModelScope.launch {
            delay(useDelay)
            // Settled before the write, which a pause can't cancel: a pause during it mustn't count it again.
            useSettled = true
            try {
                withContext(NonCancellable) { loyaltyCardRepository.recordUse(cardId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a use that can't be written mustn't crash the card, as a failed delete mustn't (#49)
                Timber.e(e, "Couldn't count the card's use")
            }
        }
    }

    /** The card screen is paused (covered, or the app left): the next [onResumed] starts [useDelay] afresh. */
    fun onPaused() {
        resumed = false
        useTimer?.cancel()
        useTimer = null
    }

    /** The delete dialog was closed: a failure is forgotten, so the dialog opens afresh next time. */
    fun dismissDeletion() {
        if (_deletion.value == Deletion.FAILED) _deletion.value = Deletion.NONE
    }

    companion object {
        /** How long a card's screen stays resumed before its opening counts as a use (#292). */
        val USE_DELAY = 2.seconds
    }
}
