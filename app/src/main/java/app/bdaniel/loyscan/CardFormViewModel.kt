package app.bdaniel.loyscan

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.bdaniel.loyscan.CardFormState.NumberCheck
import app.bdaniel.loyscan.data.photos.CardPhotos
import app.bdaniel.loyscan.data.photos.PhotoCrop
import app.bdaniel.loyscan.data.photos.withoutMissing
import app.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.data.share.SharedStore
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.Store
import app.bdaniel.loyscan.domain.cardnumber.CardNumberEngine
import app.bdaniel.loyscan.domain.cardnumber.CardNumberRule
import app.bdaniel.loyscan.domain.matchingScan
import app.bdaniel.loyscan.domain.search
import app.bdaniel.loyscan.domain.cardnumber.Validation
import app.bdaniel.loyscan.ui.barcode.BarcodeEncoder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Clock
import java.util.UUID
import javax.inject.Inject

/** Which side of the physical card a photo shows (#10). */
enum class CardPhotoSide { FRONT, BACK }

/** What the card form shows, derived from its inputs. */
data class CardFormState(
    /** `null` until the store has loaded, or if no store has the route's id. */
    val store: Store? = null,
    val label: String = "",
    /** The note field's text: free text, e.g. a PIN hint or an expiry date (#9). */
    val note: String = "",
    /** The number field's text. An untouched scan shows the number the store's rule recovers from it. */
    val number: String = "",
    /** Set while the number is the untouched scan; editing the number makes it a typed number. */
    val scannedFormat: BarcodeFormat? = null,
    /**
     * False for a scan shown differently from its content (GS1 data as printed, control characters as spaces) that the
     * rule can't read back: an edit would make that rendering the number. [CardFormViewModel.typeNumberInstead] clears it.
     */
    val numberEditable: Boolean = true,
    val check: NumberCheck = NumberCheck.Empty,
    /** The number as the card will show it, when that differs from the field's text. */
    val shownAs: String? = null,
    val barcodeFormat: BarcodeFormat? = null,
    /**
     * The types the card can be switched to (#187), empty while the number is an untouched scan: the store's
     * [Store.barcodeFormatChoices], plus the card's own type when it isn't among them (an edited card kept a type
     * another store offered).
     */
    val barcodeFormatChoices: List<BarcodeFormat> = emptyList(),
    /** The number field asks for digits: the store's rule applies to this number and allows digits only (#187). */
    val numberDigitsOnly: Boolean = false,
    val saving: Boolean = false,
    /** The last save failed; the form stays open to try again. */
    val saveFailed: Boolean = false,
    /** The id of the saved card, once it is saved. */
    val savedCardId: String? = null,
    /**
     * Other stores whose rule reads the scan better than this store's (#6): any that reads it when this store has no
     * rule or its rule can't have produced it, and those naming the scan's GS1 format when this rule names the same
     * symbology without the mark. Ranked as [app.bdaniel.loyscan.domain.matchingScan] does. [CardFormViewModel.switchStore] picks one.
     */
    val suggestedStores: List<Store> = emptyList(),
    /** The form edits an existing card (#8) rather than adding one. */
    val editing: Boolean = false,
    /** The stores have loaded and none has the form's id: it was deleted while the form was open (#51). */
    val storeGone: Boolean = false,
    /** While editing, every store but this one, by name: the card can be moved to any of them (#8). */
    val otherStores: List<Store> = emptyList(),
    /** The front photo's name (#10): the edited card's, or one picked in this form; `null` for none. */
    val frontPhoto: String? = null,
    val backPhoto: String? = null,
    /**
     * The front photo is the card's tile on My cards (#184). Off for a new card, and while there is no front photo:
     * removing it turns the setting off, so a photo added after it starts off too.
     */
    val showPhotoOnList: Boolean = false,
    /** The front photo is the card's tile on the home-screen widget (#185); the same rules as [showPhotoOnList]. */
    val showPhotoOnWidget: Boolean = false,
    /** The side whose picked picture is being copied in or cropped; the card can't be saved until it is. */
    val importingPhoto: CardPhotoSide? = null,
    /** The last picked or taken picture couldn't be copied in or cropped. */
    val photoFailed: Boolean = false,
    /** The photo being framed in the crop screen (#10), or `null` when no crop screen is open. */
    val cropping: Cropping? = null,
    /**
     * A value the card would be saved with differs from what the form opened with (#209), so Back asks first. False
     * until the form has loaded, and once saving has started: Back then leaves and the save still ends (#64).
     */
    val hasChanges: Boolean = false,
) {
    /** A photo staged for a side, waiting to be framed in the crop screen (#10). */
    data class Cropping(val photo: String, val side: CardPhotoSide)

    /** Anything but an empty number can be saved, an invalid one "anyway"; not while a photo is being copied in or cropped. */
    val canSave: Boolean
        get() = store != null && check != NumberCheck.Empty && !saving && savedCardId == null &&
            importingPhoto == null && cropping == null

    sealed interface NumberCheck {
        data object Empty : NumberCheck
        data object Valid : NumberCheck
        data class Invalid(val errors: Set<Validation.Error>) : NumberCheck

        /**
         * A typed number for a store without a rule that the store's barcode format can't hold (e.g. not an EAN-13 for
         * an EAN-13 store, or one digit short, which ZXing would complete with a check digit): the card would be drawn in a
         * fallback format or as another number (#47 review).
         */
        data class DoesNotFitFormat(val format: BarcodeFormat) : NumberCheck

        /**
         * A typed number for a store without a rule that the store's 1D format holds, but in a barcode too wide for the
         * card screen to draw readably: the card would be drawn in a fallback format (#285).
         */
        data class TooLongForFormat(val format: BarcodeFormat) : NumberCheck

        /** The store's rule can't have produced the scanned content (the barcode format isn't compared, #47). */
        data object ScanDoesNotMatchStore : NumberCheck
    }
}

/**
 * Last step of adding a card: the label, number, note (#9) and photos (#10) for the routed store, the number from a scan or typed. The
 * store can be switched to one whose rule reads the scan; the scan, label and note stay. With [CardForm.cardId] it edits that card (#8): the form
 * starts as the card, a scanned card as its untouched scan, and the card can be moved to any other store.
 */
@HiltViewModel
class CardFormViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    storeRepository: StoreRepository,
    private val cardRepository: LoyaltyCardRepository,
    private val clock: Clock,
    private val photos: CardPhotos,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<CardForm>()
    private val routedScan = route.scannedContent?.let { content -> route.scannedFormat?.let { content to it } }

    /**
     * The card being edited, `null` until it has loaded and while adding one. A photo whose file is missing is left off,
     * so that side offers "Add" and the save clears its name (#87).
     */
    private val original: StateFlow<LoyaltyCard?> =
        (route.cardId?.let { cardRepository.getByIdWithStore(it) } ?: flowOf(null))
            .map { card -> card?.let { photos.withoutMissing(it) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** A shared card's store this phone lacked when its link was opened (#349): saved with the card, not before. */
    private val newStore: Store? = route.sharedStore?.let { SharedStore.fromRoute(it).toStore(route.storeId, updatedAt = clock.instant()) }

    /** The stores here, and [newStore] until one of them has its id: that one is used as it is, as any store here. */
    private val stores: Flow<List<Store>> = storeRepository.getAll().map { here ->
        if (newStore == null || here.any { it.id == newStore.id }) here else here + newStore
    }

    /** The routed store, until [switchStore] picks another. */
    private val storeId = savedStateHandle.getStateFlow(STORE_ID, route.storeId)

    /** `null` until the label is changed: the edited card's label, or none. */
    private val labelFlow = savedStateHandle.getStateFlow<String?>(LABEL, null)

    /** `null` until the note is changed: the edited card's note, or none. */
    private val noteFlow = savedStateHandle.getStateFlow<String?>(NOTE, null)

    /**
     * The label field's text (#60): Compose state, so a keystroke reaches the field at once. [onLabelChange] writes it
     * and the saved key; an edit form seeds it once from the card, below.
     */
    var label: String by mutableStateOf(savedStateHandle.get<String>(LABEL) ?: route.passLabel.orEmpty())
        private set

    /** The note field's text (#60), as [label]. */
    var note: String by mutableStateOf(savedStateHandle.get<String>(NOTE) ?: "")
        private set

    init {
        if (route.cardId != null) {
            viewModelScope.launch {
                val card = original.filterNotNull().first()
                // Once only, checked when the card arrives: text typed before it, or since, wins. The keys stay null.
                if (savedStateHandle.get<String>(LABEL) == null) label = card.label.orEmpty()
                if (savedStateHandle.get<String>(NOTE) == null) note = card.note.orEmpty()
            }
        }
    }

    /** `null` until the number is changed: the untouched scan, the edited card's typed number, or nothing typed. */
    private val typedNumber = savedStateHandle.getStateFlow<String?>(TYPED_NUMBER, null)

    /** `null` until a type is picked (#187): the type [draft] works out. */
    private val chosenFormat = savedStateHandle.getStateFlow<BarcodeFormat?>(CHOSEN_FORMAT, null)

    /**
     * Per side, `null` until the photo is changed: the edited card's, or none. Then the name of a photo picked in this
     * form, which this form deletes if it isn't saved, or [REMOVED].
     */
    private val pickedPhotos = combine(
        savedStateHandle.getStateFlow<String?>(FRONT_PHOTO, null),
        savedStateHandle.getStateFlow<String?>(BACK_PHOTO, null),
        savedStateHandle.getStateFlow<Boolean?>(SHOW_PHOTO_ON_LIST, null),
        savedStateHandle.getStateFlow<Boolean?>(SHOW_PHOTO_ON_WIDGET, null),
        ::PickedPhotos,
    )

    /**
     * The photo staged for the crop screen and the side it is for (#10), kept in the saved state so the crop screen
     * survives process death (the staged file is on disk, as a capture is), `null` when no crop screen is open.
     */
    private val croppingPhoto = combine(
        savedStateHandle.getStateFlow<String?>(CROP_PHOTO, null),
        savedStateHandle.getStateFlow<String?>(CROP_SIDE, null),
    ) { photo, side ->
        // Both keys are written together, but each getStateFlow emits on its own: build a Cropping only once both are set.
        if (photo != null && side != null) CardFormState.Cropping(photo, CardPhotoSide.valueOf(side)) else null
    }

    private val progress = MutableStateFlow(Progress())

    /**
     * The id a new card is saved under, fixed when the add form is first created (#99). It goes into the saved state
     * at once, so every snapshot of it carries the id: a form restored after its activity was destroyed while a save
     * ran drafts the same card, and saving again updates it instead of adding a second one. A write made only when
     * saving would be too late, since the activity saves its state when it stops, before that save ends.
     */
    private val newCardId: String? = if (route.cardId != null) {
        null
    } else {
        savedStateHandle.get<String>(NEW_CARD_ID)
            ?: UUID.randomUUID().toString().also { savedStateHandle[NEW_CARD_ID] = it }
    }

    /**
     * Started eagerly, not while subscribed: [onNumberChange] and [save] guard on `state.value`, which must stay current
     * with nothing observing it (#50). Eagerly still starts at the initial value, so the guards also refuse until the
     * store has loaded.
     */
    val state: StateFlow<CardFormState> =
        combine(storeId, stores, original, combine(combine(labelFlow, noteFlow, typedNumber, chosenFormat, ::TextInputs), pickedPhotos, croppingPhoto, ::Inputs), progress) {
                id, stores, original, inputs, progress ->
            formState(id, stores, original, inputs, progress)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = CardFormState()
        )

    /**
     * The number field's text (#60): Compose state, so a keystroke reaches the field at once. [onNumberChange] and
     * [typeNumberInstead] write it and the saved key. Until then it follows the form's shown number ([state]'s), which
     * changes with its source: the card or store loading, a store switch reading the scan differently, the card changed.
     */
    var number: String by mutableStateOf(savedStateHandle.get<String>(TYPED_NUMBER) ?: "")
        private set

    init {
        viewModelScope.launch {
            // Checked per write, not once: once typed (or restored typed), no shown number overwrites it. The key stays null.
            state.collect { if (savedStateHandle.get<String>(TYPED_NUMBER) == null) number = it.number }
        }
    }

    fun onLabelChange(label: String) {
        this.label = label
        savedStateHandle[LABEL] = label
    }

    fun onNoteChange(note: String) {
        this.note = note
        savedStateHandle[NOTE] = note
    }

    /** Whether the front photo is the card's tile on My cards (#184). */
    fun onShowPhotoOnListChange(show: Boolean) {
        savedStateHandle[SHOW_PHOTO_ON_LIST] = show
    }

    /** Whether the front photo is the card's tile on the home-screen widget (#185). */
    fun onShowPhotoOnWidgetChange(show: Boolean) {
        savedStateHandle[SHOW_PHOTO_ON_WIDGET] = show
    }

    fun onNumberChange(number: String) {
        // A scan shown as something other than its content can't be edited, or the rendering would become the number.
        // Before the form has loaded, editability isn't known yet: the field isn't shown, so nothing is lost (#50).
        val current = state.value
        if (current.store == null || !current.numberEditable) return
        this.number = number
        savedStateHandle[TYPED_NUMBER] = number
    }

    /**
     * Picks the card's barcode type (#187), one of [CardFormState.barcodeFormatChoices]. Not for an untouched scan, which
     * is drawn as scanned, nor once saving has started, as [switchStore].
     */
    fun onBarcodeFormatChange(format: BarcodeFormat) {
        val current = state.value
        if (current.store == null || current.barcodeFormatChoices.isEmpty()) return
        val progress = progress.value
        if (progress.saving || progress.savedCardId != null) return
        savedStateHandle[CHOSEN_FORMAT] = format
    }

    /**
     * Makes the form [storeId]'s, keeping the scan or typed number, the label and the note; for a store from
     * [CardFormState.suggestedStores] or, while editing, [CardFormState.otherStores]. Not once saving has started: the
     * saved card opens in the form's store's colour (#8 review).
     */
    fun switchStore(storeId: String) {
        val progress = progress.value
        if (progress.saving || progress.savedCardId != null) return
        savedStateHandle[STORE_ID] = storeId
    }

    /**
     * Stages the picture picked for [side] and opens the crop screen on it (#10); `null` is a cancelled pick. One
     * picture at a time, and none while a photo is being copied in or cropped, or once saving has started.
     */
    fun onPhotoPicked(side: CardPhotoSide, picture: Uri?) {
        if (picture != null) stageForCrop(side, picture)
    }

    /**
     * A file for the camera app to write [side]'s photo into (#10), or `null` while no photo can be added: one is being
     * copied in, or saving has started. Kept in the saved state, since this process may die while the camera app is
     * in front.
     */
    fun startCapture(side: CardPhotoSide): Uri? {
        if (!canChangePhotos()) return null
        discardCapture()
        val capture = photos.newCapture()
        savedStateHandle[CAPTURE] = capture.name
        savedStateHandle[CAPTURE_URI] = capture.uri
        savedStateHandle[CAPTURE_SIDE] = side.name
        return capture.uri
    }

    /**
     * The camera app is done with [startCapture]'s file (#10): a photo [taken] is a staged file already (the camera app
     * wrote it), so the crop screen opens on it; otherwise its file is deleted.
     */
    fun onPhotoTaken(taken: Boolean) {
        val name = savedStateHandle.get<String>(CAPTURE) ?: return
        val side = savedStateHandle.get<String>(CAPTURE_SIDE)?.let(CardPhotoSide::valueOf)
        clearCapture()
        if (taken && side != null) openCrop(name, side) else photos.discard(listOf(name))
    }

    /**
     * Copies [picture] in as it is and opens the crop screen on the staged file (#10). Returns without staging while no
     * photo can be added. A copy that fails (e.g. a cloud picture that can't be downloaded) or isn't a picture says so.
     */
    private fun stageForCrop(side: CardPhotoSide, picture: Uri) {
        if (!canChangePhotos()) return
        progress.value = progress.value.copy(importing = side, photoFailed = false)
        viewModelScope.launch {
            val name = try {
                photos.stage(picture)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't copy the picked photo in")
                progress.update { it.copy(importing = null, photoFailed = true) }
                return@launch
            }
            progress.update { it.copy(importing = null) }
            openCrop(name, side)
        }
    }

    /** Opens the crop screen on the staged photo [name] for [side] (#10): kept in the saved state, so it survives process death. */
    private fun openCrop(name: String, side: CardPhotoSide) {
        savedStateHandle[CROP_SIDE] = side.name
        savedStateHandle[CROP_PHOTO] = name
    }

    /**
     * Stores the photo framed in the crop screen (#10): the staged picture re-encoded, cropped to [crop]
     * ([app.bdaniel.loyscan.data.photos.PhotoCrop.WHOLE] keeps it all). A photo picked earlier in this form for that
     * side is deleted, unless a save was handed it ([discardUnlessSaved]); the edited card's own goes when the edit is
     * saved. A crop that fails says so.
     */
    fun confirmCrop(crop: PhotoCrop) {
        val name = savedStateHandle.get<String>(CROP_PHOTO) ?: return
        val side = savedStateHandle.get<String>(CROP_SIDE)?.let(CardPhotoSide::valueOf) ?: return
        clearCropping()
        progress.value = progress.value.copy(importing = side, photoFailed = false)
        viewModelScope.launch {
            val cropped = try {
                photos.crop(name, crop)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't crop the photo")
                progress.update { it.copy(importing = null, photoFailed = true) }
                return@launch
            }
            val replaced = picked(side)
            savedStateHandle[side.key] = cropped
            progress.update { it.copy(importing = null) }
            discardUnlessSaved(replaced)
        }
    }

    /** Closes the crop screen without keeping the photo (#10): the staged file is deleted. */
    fun cancelCrop() {
        val name = savedStateHandle.get<String>(CROP_PHOTO)
        clearCropping()
        name?.let { photos.discard(listOf(it)) }
    }

    // Set to null, not removed: a removed key doesn't notify its getStateFlow, so the crop screen would linger in state.
    private fun clearCropping() {
        savedStateHandle[CROP_PHOTO] = null
        savedStateHandle[CROP_SIDE] = null
    }

    /** One picture at a time, and none while one is being cropped or once saving has started. */
    private fun canChangePhotos(): Boolean {
        val current = progress.value
        return !current.saving && current.savedCardId == null && current.importing == null &&
            savedStateHandle.get<String>(CROP_PHOTO) == null
    }

    /** Deletes the file of a capture the camera app never answered, before a new one replaces it. */
    private fun discardCapture() {
        savedStateHandle.get<String>(CAPTURE)?.let { photos.discard(listOf(it)) }
        clearCapture()
    }

    private fun clearCapture() {
        savedStateHandle.remove<String>(CAPTURE)
        savedStateHandle.remove<Uri>(CAPTURE_URI)
        savedStateHandle.remove<String>(CAPTURE_SIDE)
    }

    /** Removes [side]'s photo (#10), as [onPhotoPicked] replaces it. Not once saving has started. */
    fun removePhoto(side: CardPhotoSide) {
        if (!canChangePhotos()) return
        val replaced = picked(side)
        savedStateHandle[side.key] = REMOVED
        // Without a front photo there's nothing to show on My cards (#184) or the widget (#185); a photo added after it
        // starts off.
        if (side == CardPhotoSide.FRONT) {
            savedStateHandle[SHOW_PHOTO_ON_LIST] = false
            savedStateHandle[SHOW_PHOTO_ON_WIDGET] = false
        }
        discardUnlessSaved(replaced)
    }

    /**
     * Deletes a pick this form replaced or removed, unless a save was handed it (#141): a card may name it then (a form
     * restored after its save stored the card drafts that card), so the file stays until this form saves the change,
     * when the repository's update deletes it, or the orphan sweep finds no card naming it.
     */
    private fun discardUnlessSaved(name: String?) {
        if (name != null && name !in handedToSaves()) photos.discard(listOf(name))
    }

    private fun handedToSaves(): List<String> = savedStateHandle.get<ArrayList<String>>(SAVED_PHOTOS).orEmpty()

    /**
     * Deliberately deletes nothing (#95). onCleared also runs when the activity is destroyed with the form still on the
     * back stack and its process alive ("Don't keep activities", a background kill), and the form restored from the same
     * saved state still names the photos picked in it, so their files must survive. It can't tell that from a real close,
     * so an abandoned pick, like an unanswered camera capture or a photo staged for the crop screen but not yet framed,
     * is left to the orphan sweep — including one a save leaves when it fails after the form closed, which for the same
     * reason no longer deletes its picks either.
     */
    override fun onCleared() = Unit

    /** The name of the photo picked in this form for [side], if there is one. */
    private fun picked(side: CardPhotoSide): String? = savedStateHandle.get<String>(side.key)?.takeIf { it != REMOVED }

    private fun pickedNames(): List<String> = CardPhotoSide.entries.mapNotNull(::picked)

    /**
     * The form is left without saving (#209): the photos picked in it are deleted, unless a save was handed them (#141),
     * as a card may name them then. The edited card's own photos stay. Unlike [onCleared], this is a real close.
     */
    fun discard() {
        photos.discard(pickedNames().filterNot { it in handedToSaves() })
    }

    /** Drops the scan, for a number typed from the card instead. Not once saving has started, as [switchStore] (#70). */
    fun typeNumberInstead() {
        val progress = progress.value
        if (progress.saving || progress.savedCardId != null) return
        number = ""
        savedStateHandle[TYPED_NUMBER] = ""
    }

    /**
     * Saves the card once; [CardFormState.savedCardId] then names it. If saving fails, [CardFormState.saveFailed] says
     * so and the card can be saved again. A save still running when the form closes (Back) is finished (#64).
     */
    fun save() {
        val current = state.value
        val store = current.store
        if (!current.canSave || store == null) return
        val original = original.value
        if (route.cardId != null && original == null) return
        progress.value = Progress(saving = true)
        val now = clock.instant()
        val draft = draft(store, original, typedNumber.value, chosenFormat.value).copy(
            label = current.label.trim().ifEmpty { null },
            note = current.note.trim().ifEmpty { null },
            frontPhotoPath = current.frontPhoto,
            backPhotoPath = current.backPhoto,
            showPhotoOnList = current.showPhotoOnList,
            showPhotoOnWidget = current.showPhotoOnWidget,
            updatedAt = now,
        )
        // Only under the shared card's own store, not one switched to; the repository keeps a store that is here (#349).
        val storeToMake = newStore?.takeIf { it.id == store.id }?.copy(updatedAt = now)
        val drafted = original?.let { draft } ?: draft.copy(id = checkNotNull(newCardId), createdAt = now)
        val picked = pickedNames()
        // Before the save starts, so the state the activity saves when it stops carries it (#141, as newCardId for #99).
        val listed = handedToSaves()
        val handed = picked.filterNot { it in listed }
        savedStateHandle[SAVED_PHOTOS] = ArrayList(listed + handed)
        viewModelScope.launch {
            progress.value = try {
                withContext(NonCancellable) {
                    // A new card this form already saved before it was restored (#99): saving again updates it.
                    val saved = original ?: cardRepository.getByIdWithStore(drafted.id).first()
                    // A pick restored after process death may have been swept since, if it waited over a day: that side
                    // stays as the card had it, so the edit doesn't delete the card's own photo.
                    val gone = picked.filterNot { photos.exists(it) }.toSet()
                    fun unlessGone(photo: String?, cards: String?) = if (photo in gone) cards else photo
                    val frontPhoto = unlessGone(drafted.frontPhotoPath, original?.frontPhotoPath)
                    val card = drafted.copy(
                        frontPhotoPath = frontPhoto,
                        backPhotoPath = unlessGone(drafted.backPhotoPath, original?.backPhotoPath),
                        // Only a card with a front photo shows one on My cards (#184) or the widget (#185). A swept
                        // front pick leaves the card's own photo, and its own settings: the switches were set for the pick.
                        showPhotoOnList = if (drafted.frontPhotoPath in gone) {
                            original?.showPhotoOnList == true && frontPhoto != null
                        } else {
                            drafted.showPhotoOnList && frontPhoto != null
                        },
                        showPhotoOnWidget = if (drafted.frontPhotoPath in gone) {
                            original?.showPhotoOnWidget == true && frontPhoto != null
                        } else {
                            drafted.showPhotoOnWidget && frontPhoto != null
                        },
                    )
                    if (saved == null) cardRepository.add(card, storeToMake) else cardRepository.update(card, storeToMake)
                }
                Progress(savedCardId = drafted.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a failed insert mustn't crash the form (#49)
                Timber.e(e, "Couldn't save the card")
                // No card names the picks this save added; those listed before may be named by an earlier save's card.
                savedStateHandle[SAVED_PHOTOS] = ArrayList(handedToSaves() - handed.toSet())
                Progress(saveFailed = true)
            }
        }
    }

    /** The scan the form starts from: the routed one, or the edited card's when it was scanned. */
    private fun scan(original: LoyaltyCard?): Pair<String, BarcodeFormat>? =
        routedScan ?: original?.scannedFormat?.let { original.number to it }

    /** The number typed so far, or `null` while it is the untouched scan; [typed] is `null` until the number changes. */
    private fun typedOrNull(original: LoyaltyCard?, typed: String?): String? =
        typed ?: if (scan(original) != null) null else original?.number ?: route.sharedNumber.orEmpty()

    /**
     * The card as it would be saved: the untouched scan verbatim with its format, else the typed number (trimmed). An
     * edit starts from the [original] card, so its id, creation and uses stay.
     *
     * Its type (#187): an untouched scan's format; an edited typed card's own, also in another store (the owner's choice).
     * An edited scan the store's rule reads starts at the rule's type: the field showed the core the rule recovered, so
     * only the rule makes the barcode from it again (#187 review: a Tesco card read without its GS1 mark). Any other
     * edited scan starts at its own format when the store offers it for a typed number, else at the store's starting
     * type, as a new typed card does. A type [chosen] on the form comes first for a typed number, in any store.
     */
    private fun draft(store: Store, original: LoyaltyCard?, typed: String?, chosen: BarcodeFormat?): LoyaltyCard {
        val typedNumber = typedOrNull(original, typed)
        val scan = scan(original)
        val untouchedScan = scan?.takeIf { typedNumber == null }
        val rule = store.cardNumberRule
        val ruleReadsScan = scan != null && rule != null && CardNumberEngine.match(scan.first, scan.second, rule) != null
        val barcodeFormat = untouchedScan?.second
            ?: chosen
            ?: original?.takeIf { it.scannedFormat == null }?.barcodeFormat
            // A shared typed card opens in the type it was shared in (#25).
            ?: route.sharedFormat.takeIf { original == null && route.sharedNumber != null }
            ?: rule?.format?.takeIf { ruleReadsScan }
            ?: scan?.second?.takeIf { it in store.barcodeFormatChoices }
            ?: store.startingBarcodeFormat
        return (original ?: LoyaltyCard.EMPTY).copy(
            store = store,
            number = untouchedScan?.first ?: typedNumber.orEmpty().trim(),
            scannedFormat = untouchedScan?.second,
            barcodeFormat = barcodeFormat,
        )
    }

    private fun formState(
        storeId: String,
        stores: List<Store>,
        original: LoyaltyCard?,
        inputs: Inputs,
        progress: Progress,
    ): CardFormState {
        val editing = route.cardId != null
        // A new card opens with a Wallet pass's label (#22 slice 2), from the route.
        val openingLabel = original?.label ?: route.passLabel.takeIf { !editing }
        val label = inputs.text.label ?: openingLabel.orEmpty()
        val note = inputs.text.note ?: original?.note.orEmpty()
        val changedNumber = inputs.text.typedNumber
        val chosenFormat = inputs.text.chosenFormat
        val typed = typedOrNull(original, changedNumber)
        val store = stores.firstOrNull { it.id == storeId }
        // Nothing to show until the store has loaded, and the edited card (which may be gone). The stores have loaded
        // here, so a missing store is gone, e.g. a custom store deleted (#51).
        if (store == null || editing && original == null) {
            return CardFormState(
                label = label, note = note, number = typed.orEmpty(), editing = editing, storeGone = store == null,
                cropping = inputs.cropping,
            )
        }
        val draft = draft(store, original, changedNumber, chosenFormat)
        val scannedFormat = draft.scannedFormat
        val rule = store.cardNumberRule
        // A typed number goes by the rule only while the card is in the rule's type (#187).
        val typedRule = rule?.takeIf { it.format == draft.barcodeFormat }
        val ruleReadsScan = scannedFormat != null && rule != null &&
            CardNumberEngine.match(draft.number, scannedFormat, rule) != null
        val check = if (scannedFormat != null) {
            if (rule == null || ruleReadsScan) NumberCheck.Valid else NumberCheck.ScanDoesNotMatchStore
        } else {
            when (val validation = CardNumberEngine.validate(typed.orEmpty(), typedRule)) {
                is Validation.Valid ->
                    // Without a rule that applies nothing else checks the number against the card's type.
                    if (typedRule == null && !BarcodeEncoder.holdsAsIs(draft.barcodeContent, draft.barcodeFormat)) {
                        if (BarcodeEncoder.tooWideToRead(draft.barcodeContent, draft.barcodeFormat)) {
                            NumberCheck.TooLongForFormat(draft.barcodeFormat)
                        } else {
                            NumberCheck.DoesNotFitFormat(draft.barcodeFormat)
                        }
                    } else {
                        NumberCheck.Valid
                    }
                is Validation.Invalid ->
                    if (Validation.Error.EMPTY in validation.errors) NumberCheck.Empty else NumberCheck.Invalid(validation.errors)
            }
        }
        val number = if (scannedFormat != null) draft.displayNumber else typed.orEmpty()
        val frontPhoto = inputs.photos.front.photo(original?.frontPhotoPath)
        val backPhoto = inputs.photos.back.photo(original?.backPhotoPath)
        val showPhotoOnList = frontPhoto != null && (inputs.photos.showOnList ?: original?.showPhotoOnList ?: false)
        val showPhotoOnWidget = frontPhoto != null && (inputs.photos.showOnWidget ?: original?.showPhotoOnWidget ?: false)
        // What the form opened with (#209): the edited card, or the routed store and scan. Both come from the route and
        // the repository, so they outlast process death with nothing saved for them. Text is compared as save trims it.
        val opening = draft(store, original, typed = null, chosen = null) // its number, scan and type; the store by id
        val changed = store.id != (original?.store?.id ?: route.storeId) ||
            draft.number != opening.number || draft.scannedFormat != opening.scannedFormat ||
            draft.barcodeFormat != opening.barcodeFormat ||
            label.trim() != openingLabel.orEmpty().trim() || note.trim() != original?.note.orEmpty().trim() ||
            frontPhoto != original?.frontPhotoPath || backPhoto != original?.backPhotoPath ||
            showPhotoOnList != (original?.frontPhotoPath != null && original.showPhotoOnList) ||
            showPhotoOnWidget != (original?.frontPhotoPath != null && original.showPhotoOnWidget)
        return CardFormState(
            store = store,
            label = label,
            note = note,
            number = number,
            scannedFormat = scannedFormat,
            // Editable when the field holds the scan's core (read back by the rule) or its content as it is.
            numberEditable = scannedFormat == null || ruleReadsScan || number == draft.number,
            check = check,
            shownAs = draft.displayNumber.takeIf { check != NumberCheck.Empty && it != number.trim() },
            barcodeFormat = draft.barcodeFormat,
            barcodeFormatChoices = if (scannedFormat != null) {
                emptyList()
            } else {
                (store.barcodeFormatChoices + draft.barcodeFormat).distinct()
            },
            numberDigitsOnly = (if (scannedFormat == null) typedRule else rule)?.charset == CardNumberRule.Charset.DIGITS,
            saving = progress.saving,
            saveFailed = progress.saveFailed,
            savedCardId = progress.savedCardId,
            suggestedStores = suggestedStores(store, stores, draft, ruleReadsScan),
            editing = editing,
            // Adding a card offers none: back returns to the picker.
            otherStores = if (editing) stores.filter { it.id != store.id }.search("") else emptyList(),
            frontPhoto = frontPhoto,
            backPhoto = backPhoto,
            showPhotoOnList = showPhotoOnList,
            showPhotoOnWidget = showPhotoOnWidget,
            importingPhoto = progress.importing,
            photoFailed = progress.photoFailed,
            cropping = inputs.cropping,
            hasChanges = changed && !progress.saving && progress.savedCardId == null,
        )
    }

    /** A side's photo: the card's own until it is changed, then the picked one or none. */
    private fun String?.photo(cards: String?): String? = when (this) {
        null -> cards
        REMOVED -> null
        else -> this
    }

    /**
     * For an untouched scan (#6, decision 2026-10-22-store-suggestion-trigger): every other store whose rule reads it
     * when this store has no rule or its rule rejects it; the stores whose rule names its exact format when the scan has
     * the GS1 mark and this rule names the same symbology without it; otherwise none. A scan without the mark against a
     * GS1 rule offers nothing: a missing mark is weak evidence (a plain read of a Tesco card), a present one is strong.
     */
    private fun suggestedStores(
        store: Store,
        stores: List<Store>,
        draft: LoyaltyCard,
        ruleReadsScan: Boolean,
    ): List<Store> {
        val format = draft.scannedFormat ?: return emptyList()
        // Not those passed over on the new-store form this one follows (#188).
        val matching = stores.filter { it.id != store.id && it.id !in route.passedOver }.matchingScan(draft.number, format)
        if (!ruleReadsScan) return matching
        val markOnlyOnTheScan = format != format.symbology && store.cardNumberRule?.format == format.symbology
        return if (markOnlyOnTheScan) matching.filter { it.cardNumberRule?.format == format } else emptyList()
    }

    private data class Progress(
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
        val savedCardId: String? = null,
        val importing: CardPhotoSide? = null,
        val photoFailed: Boolean = false,
    )

    /** What the user changed, each `null` until changed. */
    private data class Inputs(
        val text: TextInputs,
        val photos: PickedPhotos,
        val cropping: CardFormState.Cropping?,
    )

    /** The label, note, number and type (#187) as changed, each `null` until changed. */
    private data class TextInputs(val label: String?, val note: String?, val typedNumber: String?, val chosenFormat: BarcodeFormat?)

    /** Per side, as [pickedPhotos] says; [showOnList] (#184) and [showOnWidget] (#185) are `null` until their switch is changed. */
    private data class PickedPhotos(val front: String?, val back: String?, val showOnList: Boolean?, val showOnWidget: Boolean?)

    private val CardPhotoSide.key get() = if (this == CardPhotoSide.FRONT) FRONT_PHOTO else BACK_PHOTO

    private companion object {
        const val STORE_ID = "chosenStoreId"
        const val LABEL = "label"
        const val NOTE = "note"
        const val TYPED_NUMBER = "typedNumber"
        const val CHOSEN_FORMAT = "chosenFormat"
        const val FRONT_PHOTO = "frontPhoto"
        const val BACK_PHOTO = "backPhoto"
        const val SHOW_PHOTO_ON_LIST = "showPhotoOnList"
        const val SHOW_PHOTO_ON_WIDGET = "showPhotoOnWidget"

        /** The photos picked in this form that a save was handed (#141): a card may name them, so they aren't discarded. */
        const val SAVED_PHOTOS = "savedPhotos"

        /** The id a new card is saved under (#99), kept from the add form's creation. */
        const val NEW_CARD_ID = "newCardId"

        /** The file handed to the camera app (#10), until it answers: its name, its Uri and the side it is for. */
        const val CAPTURE = "capture"
        const val CAPTURE_URI = "captureUri"
        const val CAPTURE_SIDE = "captureSide"

        /** The photo staged for the crop screen (#10), until it is framed or dropped: its name and the side it is for. */
        const val CROP_PHOTO = "cropPhoto"
        const val CROP_SIDE = "cropSide"

        /** A side's photo was removed in this form. Never a photo's name, which is a UUID. */
        const val REMOVED = ""
    }
}
