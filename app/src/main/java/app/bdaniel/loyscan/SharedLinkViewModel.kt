package app.bdaniel.loyscan

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.data.share.LinkRead
import app.bdaniel.loyscan.data.share.SharedCard
import app.bdaniel.loyscan.data.share.SharedStore
import app.bdaniel.loyscan.domain.Store
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Clock
import java.util.UUID
import javax.inject.Inject

/** Where a shared card's link stands (#25): read and its store found or made, then [Open] on the card form. */
sealed interface SharedLinkState {
    data object Reading : SharedLinkState

    /** The card form to open, pre-filled with the shared card, for its store on this phone. */
    data class Open(val form: CardForm) : SharedLinkState

    data class Refused(val problem: Problem) : SharedLinkState

    enum class Problem {
        /** The link holds no card LoyScan can read ([LinkRead.NotACard]). */
        NOT_A_CARD,

        /** The link is from a newer LoyScan ([LinkRead.Newer]). */
        NEWER,

        /** The card's store couldn't be saved on this phone. */
        FAILED,
    }
}

/**
 * Opens a shared card's link (#25): reads it with [CardLink], finds its store on this phone by id, or makes it, then
 * hands on the card form. A custom store is made under the sender's id, and a catalogue store this phone's catalogue
 * lacks becomes a custom store under an id made from its slug ([sharedStoreId]), so a second link to either finds it.
 * Not kept in the saved state: after process death the link is read again, and finding or making the store again
 * finds the one made. `wiki/decisions/2026-12-24-shared-card-link.md`.
 */
@HiltViewModel
class SharedLinkViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val stores: StoreRepository,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow<SharedLinkState>(SharedLinkState.Reading)
    val state: StateFlow<SharedLinkState> = _state.asStateFlow()

    init {
        when (val read = CardLink.read(savedStateHandle.toRoute<SharedLink>().fragment)) {
            LinkRead.NotACard -> _state.value = SharedLinkState.Refused(SharedLinkState.Problem.NOT_A_CARD)
            LinkRead.Newer -> _state.value = SharedLinkState.Refused(SharedLinkState.Problem.NEWER)
            is LinkRead.Card -> viewModelScope.launch {
                _state.value = storeFor(read.card.store)
                    ?.let { SharedLinkState.Open(read.card.formFor(it)) }
                    ?: SharedLinkState.Refused(SharedLinkState.Problem.FAILED)
            }
        }
    }

    /** The id of [shared]'s store on this phone, made first if it isn't here; `null` when it couldn't be made. */
    private suspend fun storeFor(shared: SharedStore): String? {
        if (stores.getAll().first().any { it.id == shared.id }) return shared.id
        val id = if (shared.custom) shared.id else sharedStoreId(shared.id)
        if (stores.getAll().first().any { it.id == id }) return id
        return try {
            stores.add(
                Store.EMPTY.copy(
                    id = id,
                    name = shared.name,
                    color = shared.color,
                    defaultBarcodeFormat = shared.format,
                    cardNumberRule = shared.rule,
                    isCustom = true,
                    updatedAt = clock.instant(),
                ),
            )
            id
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Another link to the same store may have made it meanwhile (a second LoyScan task): then it is here.
            if (stores.getAll().first().any { it.id == id }) {
                id
            } else {
                Timber.e(e, "Couldn't save a shared card's store")
                null
            }
        }
    }

    private fun SharedCard.formFor(storeId: String): CardForm =
        if (scannedFormat != null) {
            CardForm(storeId, scannedContent = number, scannedFormat = scannedFormat, passLabel = label)
        } else {
            CardForm(storeId, sharedNumber = number, sharedFormat = barcodeFormat, passLabel = label)
        }
}

/**
 * The id a catalogue store this phone lacks is saved under as a custom store (#25): the name-based UUID of its slug, so
 * every link to it finds the same store, and it is a UUID as every custom store's id is.
 */
internal fun sharedStoreId(slug: String): String =
    UUID.nameUUIDFromBytes("loyscan-shared-store:$slug".toByteArray(Charsets.UTF_8)).toString()
