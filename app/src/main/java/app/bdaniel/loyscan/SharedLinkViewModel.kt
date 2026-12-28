package app.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.data.share.LinkRead
import app.bdaniel.loyscan.data.share.SharedCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/** Where a shared card's link stands (#25): read and its store looked for, then [Open] on the card form. */
sealed interface SharedLinkState {
    data object Reading : SharedLinkState

    /** The card form to open, pre-filled with the shared card, for its store. */
    data class Open(val form: CardForm) : SharedLinkState

    data class Refused(val problem: Problem) : SharedLinkState

    enum class Problem {
        /** The link holds no card LoyScan can read ([LinkRead.NotACard]). */
        NOT_A_CARD,

        /** The link is from a newer LoyScan ([LinkRead.Newer]). */
        NEWER,
    }
}

/**
 * Opens a shared card's link (#25): reads it with [CardLink], looks for its store on this phone by id, then hands on the
 * card form. It saves nothing: a store this phone lacks goes with the form, which makes it when the card is saved (#349).
 * A custom store keeps the sender's id, and a catalogue store this phone's catalogue lacks becomes a custom store under
 * an id made from its slug ([sharedStoreId]), so a second link to either finds it.
 *
 * Not kept in the saved state: after process death the link is read again.
 * `wiki/decisions/2026-12-24-shared-card-link.md`.
 */
@HiltViewModel
class SharedLinkViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val stores: StoreRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<SharedLinkState>(SharedLinkState.Reading)
    val state: StateFlow<SharedLinkState> = _state.asStateFlow()

    init {
        when (val read = CardLink.read(savedStateHandle.toRoute<SharedLink>().fragment)) {
            LinkRead.NotACard -> _state.value = SharedLinkState.Refused(SharedLinkState.Problem.NOT_A_CARD)
            LinkRead.Newer -> _state.value = SharedLinkState.Refused(SharedLinkState.Problem.NEWER)
            is LinkRead.Card -> viewModelScope.launch { _state.value = SharedLinkState.Open(formFor(read.card)) }
        }
    }

    private suspend fun formFor(card: SharedCard): CardForm {
        val shared = card.store
        val here = stores.getAll().first().map { it.id }.toSet()
        val madeId = if (shared.custom) shared.id else sharedStoreId(shared.id)
        val form = when {
            shared.id in here -> CardForm(shared.id)
            madeId in here -> CardForm(madeId)
            else -> CardForm(madeId, sharedStore = shared.toRoute())
        }
        return if (card.scannedFormat != null) {
            form.copy(scannedContent = card.number, scannedFormat = card.scannedFormat, passLabel = card.label)
        } else {
            form.copy(sharedNumber = card.number, sharedFormat = card.barcodeFormat, passLabel = card.label)
        }
    }
}

/**
 * The id a catalogue store this phone lacks is saved under as a custom store (#25): the name-based UUID of its slug, so
 * every link to it finds the same store, and it is a UUID as every custom store's id is.
 */
internal fun sharedStoreId(slug: String): String =
    UUID.nameUUIDFromBytes("loyscan-shared-store:$slug".toByteArray(Charsets.UTF_8)).toString()
