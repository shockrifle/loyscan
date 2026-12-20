package app.bdaniel.loyscan

import app.bdaniel.loyscan.domain.LogoTreatment
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import app.bdaniel.loyscan.data.photos.PhotoCrop
import app.bdaniel.loyscan.data.photos.LogoPicture
import app.bdaniel.loyscan.ui.lab
import app.bdaniel.loyscan.ui.preselectedTreatment
import app.bdaniel.loyscan.ui.toBrandColorOrNull
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.bdaniel.loyscan.data.photos.CardPhotos
import app.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import app.bdaniel.loyscan.data.repository.StoreRepository
import app.bdaniel.loyscan.domain.BarcodeFormat
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.Store
import app.bdaniel.loyscan.domain.matchingScan
import app.bdaniel.loyscan.domain.namedExactly
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import app.bdaniel.loyscan.di.ComputationDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import kotlin.math.hypot

/** The number the card of a new store will get (#188), shown on its form. */
sealed interface ScanLine {
    /** A scan: [number] as a card of a store without a rule shows it, in [format]. */
    data class Scanned(val number: String, val format: BarcodeFormat) : ScanLine

    /** "Enter manually", or a shared picture without a barcode: the number is typed on the card form. */
    data object ByHand : ScanLine
}

/** What the custom-store form shows. */
data class CustomStoreState(
    val name: String = "",
    /** One of [CustomStoreViewModel.COLORS], as `#RRGGBB`. */
    val color: String = CustomStoreViewModel.COLORS.first().hex,
    val saving: Boolean = false,
    /** The last save failed; the form stays open to try again. */
    val saveFailed: Boolean = false,
    /** The id of the created store, once it is saved. */
    val createdStoreId: String? = null,
    /** The form edits an existing custom store (#53) rather than creating one. */
    val editing: Boolean = false,
    /** False while the edited store is loading, or when it is gone: the fields aren't shown. */
    val ready: Boolean = true,
    /** No custom store has the edited id (deleted, or a catalogue store's id). */
    val storeGone: Boolean = false,
    /** The edit is saved. */
    val saved: Boolean = false,
    /** The edited store's name as saved, which the delete confirmation names; `null` when creating. */
    val storedName: String? = null,
    /** How many cards the edited store has; they are deleted with it. */
    val cardCount: Int = 0,
    /** Where deleting the edited store stands; [Deletion.DELETED] once it is gone. */
    val deletion: Deletion = Deletion.NONE,
    /** The edited store's id, which its logo screen opens on (#151); `null` when creating. */
    val storeId: String? = null,
    /**
     * The edited store's logo (#151), or the logo held for the new store (#188); `null` when it has none or its file is
     * missing.
     */
    val logo: String? = null,
    /** How [logo] is drawn (#240); a new store's as Create will save it, checked against [color]. */
    val logoTreatment: LogoTreatment = LogoTreatment.AS_IS,
    /**
     * The name or colour differs from what the form opened with (#209), or the new-store form holds a logo (#188), so
     * Back asks first. False until the form is ready, and once saving or deleting has started: Back then leaves and the
     * write still ends (#65).
     */
    val hasChanges: Boolean = false,
    /** What the new-store form says about the card's number (#188): the scan it follows, or that it is typed by hand. */
    val scan: ScanLine? = null,
    /**
     * The stores whose card-number rule reads the scan (#188), ranked as the card form ranks its suggestions
     * ([app.bdaniel.loyscan.domain.matchingScan]); none after Enter manually and on the edit form.
     */
    val scanSuggestions: List<Store> = emptyList(),
    /**
     * The stores, the user's own too, named as the typed name or with it as an alias (#188), except those in
     * [scanSuggestions] and the store this form created; none on the edit form. Create still works.
     */
    val nameMatches: List<Store> = emptyList(),
    /**
     * The ids of [scanSuggestions], which the card form after this one doesn't suggest again (#188). Not [nameMatches]:
     * the card form suggests a store only for the scan.
     */
    val passedOver: List<String> = emptyList(),
    /** The staged picture the new store's logo crop is open on (#188), or `null`. */
    val cropping: String? = null,
    /** A picture for the new store's logo is being copied in or cropped (#188): Create and another pick wait. */
    val logoWorking: Boolean = false,
    /** The last picture for the new store's logo couldn't be used (#188). */
    val logoFailed: Boolean = false,
    /** A Create was handed the new store's logo (#188), maybe on the form before process death: it is the store's now. */
    val logoHanded: Boolean = false,
    /** The new-store form holds a logo whose background can be cut (#252), whatever the logo. */
    val canRemoveBackground: Boolean = false,
    /** The Remove background panel over the form, `null` while it is closed (#252). */
    val backgroundCut: BackgroundCutPreview? = null,
    /** The held logo is a cut whose original can still be brought back (#252). */
    val canUndoBackground: Boolean = false,
) {
    val canSave: Boolean get() =
        ready && name.isNotBlank() && !saving && createdStoreId == null && !saved && !logoWorking && cropping == null &&
            backgroundCut == null
    /** A picture can be chosen for the new store's logo, or the held one removed (#188); never on the edit form. */
    val canChangeLogo: Boolean get() =
        !editing && !logoWorking && cropping == null && !saving && createdStoreId == null && !logoHanded && backgroundCut == null
}

/**
 * "Other card" in the store picker (#6): a store that isn't in the catalogue, with a name and a colour. Its barcode type
 * isn't asked (#187): a new store's typed cards start at Code 128, an edited store keeps its own, and each card's type is
 * chosen on the card form. Creating it saves it, so the card is then added for it like for any store.
 * With [CustomStore.storeId] it edits that custom store instead (#53): the form starts as the store, which can also be
 * deleted with its cards, and its logo shown and changed on its logo screen (#151).
 */
@HiltViewModel
class CustomStoreViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val storeRepository: StoreRepository,
    cardRepository: LoyaltyCardRepository,
    private val photos: CardPhotos,
    private val clock: Clock,
    @param:ComputationDispatcher private val computation: CoroutineDispatcher,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<CustomStore>()

    /**
     * A new store's opening name and colour: a Wallet pass's, its colour the custom-store colour nearest it (#22), else
     * the defaults. From the route, so they outlast process death with nothing saved for them.
     */
    private val opening = Inputs(name = route.passName.orEmpty(), color = nearestColor(route.passColor))

    /** The route holds it, so it survives process death. */
    private val scan: ScanLine? = when {
        route.storeId != null -> null
        route.scannedContent != null && route.scannedFormat != null -> {
            // As a card of a store without a rule shows it: GS1 data as printed, control characters as spaces.
            val card = LoyaltyCard.EMPTY.copy(number = route.scannedContent, scannedFormat = route.scannedFormat, barcodeFormat = route.scannedFormat)
            ScanLine.Scanned(card.displayNumber, route.scannedFormat)
        }
        route.manualEntry -> ScanLine.ByHand
        else -> null
    }

    /** A new store's scan, as scanned, which a catalogue store's rule may read (#188). */
    private val scanned: Pair<String, BarcodeFormat>? =
        if (route.storeId != null) null else route.scannedContent?.let { content -> route.scannedFormat?.let { content to it } }

    /** Every store, `null` until loaded: the edited store is found here, a new store's suggestions too (#188). */
    private val stores: StateFlow<List<Store>?> = storeRepository.getAll().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The store being edited, or [Edited.New] when creating one. */
    private val edited: StateFlow<Edited> =
        route.storeId?.let { id ->
            stores
                .map { stores ->
                    if (stores == null) return@map Edited.Loading
                    // A logo whose file is missing is no logo (#151), checked once per list update, not per keystroke.
                    stores.firstOrNull { it.id == id && it.isCustom }
                        ?.let { store -> Edited.Found(store.copy(logo = store.logo?.takeIf { photos.exists(it) })) }
                        ?: Edited.Gone
                }
                .stateIn(viewModelScope, SharingStarted.Eagerly, Edited.Loading)
        } ?: MutableStateFlow(Edited.New)

    // `null` until changed: the edited store's value, or a new store's default.
    private val nameFlow = savedStateHandle.getStateFlow<String?>(NAME, null)

    /**
     * The name field's text (#60): Compose state, so a keystroke is in the field at once. [onNameChange] writes it and
     * the saved state; an edit form seeds it once from the store as loaded, only while the saved key is `null`, and never
     * writes the store's name into the key. Declared before that seeding, which can run inline while this is built.
     */
    var name: String by mutableStateOf(savedStateHandle.get<String>(NAME) ?: route.passName.orEmpty())
        private set

    init {
        if (route.storeId != null) {
            viewModelScope.launch {
                val found = edited.filterIsInstance<Edited.Found>().first()
                // Once only, checked when the store arrives: a name typed before it, or since, wins.
                if (savedStateHandle.get<String>(NAME) == null) name = found.store.name
            }
        }
    }

    private val color = savedStateHandle.getStateFlow<String?>(COLOR, null)
    private val progress = MutableStateFlow(Progress())
    private val cardCount = route.storeId?.let(cardRepository::countForStore) ?: flowOf(0)
    private val deletion = MutableStateFlow(Deletion.NONE)

    init {
        // A Wallet pass's logo is the new store's opening logo (#22 slice 3): held as a picked one is, once, so a removal or
        // a replacement outlasts process death. The form doesn't own it ([discardOwned]); Create gives the store a copy.
        if (route.storeId == null && route.passLogo != null && savedStateHandle.get<Boolean>(PASS_LOGO_HELD) != true) {
            savedStateHandle[NEW_LOGO] = route.passLogo
            savedStateHandle[PASS_LOGO_HELD] = true
        }
    }

    // The new store's logo (#188): the staged picture under the crop, and the cropped logo held until Create. Both are
    // files in the photos' directory named in the saved state, so they outlast process death; the sweep takes them if
    // the form never comes back.
    private val cropping = savedStateHandle.getStateFlow<String?>(CROP_LOGO, null)
    private val newLogo = savedStateHandle.getStateFlow<String?>(NEW_LOGO, null)
    private val handedLogo = savedStateHandle.getStateFlow<String?>(HANDED_LOGO, null)
    private val logoProgress = MutableStateFlow(LogoProgress())

    // Remove background on the held logo (#252): the panel's tolerance, and the held logo it replaced, kept for Undo.
    // Both in the saved state, set to null rather than removed (a removed key's flow stops updating).
    private val cutTolerance = savedStateHandle.getStateFlow<Float?>(CUT_TOLERANCE, null)
    private val undoLogo = savedStateHandle.getStateFlow<String?>(UNDO_LOGO, null)

    /** The held logo, read and ready to cut; collected eagerly, as Apply reads it without a subscriber. */
    private val logoCut: StateFlow<LogoCut?> = newLogo.logoCuts(photos, computation).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val cutPicture: StateFlow<LogoPicture?> =
        cutPictures(logoCut, cutTolerance, computation).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Undo is there while an original is kept and its file is there, the form holds a logo, and Create neither runs nor
     * has been handed the logo (a form restored while its Create ran has).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val canUndo: StateFlow<Boolean> =
        combine(undoLogo, newLogo, handedLogo, progress) { original, held, handed, progress ->
            original.takeIf { held != null && handed == null && !progress.saving && progress.createdStoreId == null }
        }
            .mapLatest { original -> original != null && photos.exists(original) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val background: Flow<BackgroundState> =
        combine(newLogo, logoCut, cutTolerance, cutPicture, canUndo) { held, cut, tolerance, picture, canUndo ->
            BackgroundState(
                canRemove = route.storeId == null && held != null,
                preview = tolerance?.let { BackgroundCutPreview(picture.takeIf { cut?.logo == held }, it) },
                canUndo = canUndo,
            )
        }

    /** Set by [discard]: a crop still being stored then is deleted, not held. */
    private var discarded = false

    /**
     * Set when the form is gone (PR #261 review): Back with no name and no logo yet leaves without Discard, and a crop
     * still being stored is deleted, as no form will name it: a form restored after its activity was destroyed (#95)
     * has the saved state from before.
     */
    @Volatile
    private var closed = false

    override fun onCleared() {
        closed = true
    }

    /** The held logo with its pixels, read once per logo for the contrast check (#240); `null` for none or a missing file. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val held: Flow<HeldLogo?> = newLogo.mapLatest { name ->
        name?.takeIf { photos.exists(it) }?.let { HeldLogo(it, photos.logoPixels(it)) }
    }

    private val logo: Flow<LogoInputs> =
        combine(cropping, newLogo, held, logoProgress, handedLogo) { cropping, newLogo, held, progress, handed ->
            // `held` lags `newLogo` by a file check; until then the logo isn't shown yet.
            LogoInputs(cropping, newLogo, held?.takeIf { it.name == newLogo }, progress, handed = handed != null)
        }

    val state: StateFlow<CustomStoreState> =
        combine(edited, nameFlow, color, combine(progress, cardCount, deletion, ::Triple), combine(stores, logo, background, ::Triple)) {
                edited, name, color, (progress, cardCount, deletion), (stores, logo, background) ->
            val inputs = inputs(edited, name, color)
            val scanSuggestions = scanned?.let { (content, format) -> stores.orEmpty().matchingScan(content, format) }.orEmpty()
            CustomStoreState(
                name = inputs.name,
                color = inputs.color,
                saving = progress.saving,
                saveFailed = progress.saveFailed,
                createdStoreId = progress.createdStoreId,
                editing = route.storeId != null,
                ready = edited is Edited.New || edited is Edited.Found,
                // Deleting it makes it gone too, and Room may say so before the delete returns; the screen is leaving
                // then, so that isn't news.
                storeGone = edited is Edited.Gone && deletion != Deletion.DELETING && deletion != Deletion.DELETED,
                saved = progress.saved,
                storedName = (edited as? Edited.Found)?.store?.name,
                cardCount = cardCount,
                deletion = deletion,
                storeId = route.storeId,
                logo = if (edited is Edited.New) logo.held?.name else (edited as? Edited.Found)?.store?.logo,
                logoTreatment = if (edited is Edited.New) {
                    logo.held?.let { treatmentFor(it.pixels, inputs.color) } ?: LogoTreatment.AS_IS
                } else {
                    (edited as? Edited.Found)?.store?.logoTreatment ?: LogoTreatment.AS_IS
                },
                // A held logo is a change (#188): Back asks before Discard deletes it. A pass's own, untouched, isn't (#22).
                hasChanges = (edited is Edited.New || edited is Edited.Found) &&
                    (inputs.differFrom(inputs(edited, null, null)) || (edited is Edited.New && logo.differsFrom(route.passLogo))) &&
                    !progress.saving && progress.createdStoreId == null && !progress.saved && deletion == Deletion.NONE,
                scan = scan,
                scanSuggestions = scanSuggestions,
                passedOver = scanSuggestions.map { it.id },
                nameMatches = if (route.storeId != null) emptyList() else stores.orEmpty().namedExactly(inputs.name)
                    .filter { it !in scanSuggestions && it.id != progress.createdStoreId },
                cropping = logo.cropping,
                logoWorking = logo.progress.working,
                logoFailed = logo.progress.failed,
                logoHanded = logo.handed,
                // A held logo whose file is gone is no logo (PR #302 review).
                canRemoveBackground = background.canRemove && logo.held != null,
                backgroundCut = background.preview,
                canUndoBackground = background.canUndo,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CustomStoreState(
                name = if (route.storeId == null) opening.name else "",
                color = opening.color,
                editing = route.storeId != null,
                ready = route.storeId == null,
                storeId = route.storeId,
                scan = scan,
            )
        )

    fun onNameChange(name: String) {
        this.name = name
        savedStateHandle[NAME] = name
    }

    fun onColorChange(color: String) {
        savedStateHandle[COLOR] = color
    }

    /**
     * Creates the store once; [CustomStoreState.createdStoreId] then names it. When editing, saves the edit once;
     * [CustomStoreState.saved] then says so. If saving fails, [CustomStoreState.saveFailed] says so and it can be
     * saved again.
     */
    fun save() {
        // Reads the inputs, not `state`, which stops updating without a subscriber.
        val current = progress.value
        val edited = edited.value
        val inputs = inputs(edited, nameFlow.value, color.value)
        val name = inputs.name.trim()
        if (name.isEmpty() || current.saving || current.createdStoreId != null || current.saved) return
        // A picture still being copied in or framed would be left behind (#188).
        if (logoProgress.value.working || savedStateHandle.get<String>(CROP_LOGO) != null) return
        if (savedStateHandle.get<Float>(CUT_TOLERANCE) != null) return // the Remove background panel is open (#252)
        val store = when (edited) {
            // Where its typed cards start (#187); an edited store keeps its own.
            Edited.New -> Store.EMPTY.copy(id = UUID.randomUUID().toString(), isCustom = true, defaultBarcodeFormat = BarcodeFormat.CODE_128)
                .copy(name = name, color = inputs.color, updatedAt = clock.instant())
            // An edit that writes the store as it is keeps its updatedAt (#57).
            is Edited.Found -> edited.store.copy(name = name, color = inputs.color)
                .let { if (it == edited.store) it else it.copy(updatedAt = clock.instant()) }
            Edited.Loading, Edited.Gone -> return
        }
        progress.value = Progress(saving = true)
        // Named before the save starts, so a form restored while it runs doesn't delete it on Discard (#188, as #141).
        val logo = if (edited is Edited.New) savedStateHandle.get<String>(NEW_LOGO) else null
        if (logo != null) savedStateHandle[HANDED_LOGO] = logo
        viewModelScope.launch {
            var copy: String? = null // of a pass's logo (#22), deleted if the save fails
            progress.value = try {
                withContext(NonCancellable) { // a save still running when the form closes is finished (#65)
                    if (edited is Edited.Found) {
                        storeRepository.update(store)
                    } else {
                        storeRepository.add(withLogo(store, logo) { copy = it })
                        endUndo() // the store has the cut: the original before it goes (#252)
                    }
                }
                if (edited is Edited.Found) Progress(saved = true) else Progress(createdStoreId = store.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // as a failed card save (#49): the form stays open
                Timber.e(e, "Couldn't save the store")
                copy?.let { photos.discard(listOf(it)) }
                savedStateHandle[HANDED_LOGO] = null // still the form's: Create can try again, Discard deletes it
                Progress(saveFailed = true)
            }
        }
    }

    /**
     * A picture picked for the new store's logo (#188), `null` when the picker was cancelled: copied in, an SVG drawn as
     * a PNG (#211), then the square crop opens on it, as on the logo screen ([StoreLogoViewModel.onPicked]).
     */
    fun onLogoPicked(picture: Uri?) {
        if (picture == null || !canChangeLogo()) return
        logoProgress.value = LogoProgress(working = true)
        viewModelScope.launch {
            val staged = try {
                photos.stageLogo(picture)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't copy the logo picture in")
                logoProgress.value = LogoProgress(failed = true)
                return@launch
            }
            savedStateHandle[CROP_LOGO] = staged
            logoProgress.value = LogoProgress()
        }
    }

    /**
     * Stores the staged picture framed by [crop] as the new store's logo (#188), a temporary file until Create saves it
     * with the store. The logo it replaces is deleted once the new one is held; a crop that fails keeps it.
     */
    fun confirmLogoCrop(crop: PhotoCrop) {
        val staged = savedStateHandle.get<String>(CROP_LOGO) ?: return
        savedStateHandle[CROP_LOGO] = null
        logoProgress.value = LogoProgress(working = true)
        viewModelScope.launch {
            logoProgress.value = try {
                // Finished even if the form closes meanwhile (#65), and then deleted in the same step: once the form's
                // scope is cancelled, nothing after this block runs.
                withContext(NonCancellable) {
                    val logo = photos.cropLogo(staged, crop)
                    if (discarded || closed) {
                        photos.discard(listOf(logo)) // the form was left meanwhile: nothing will save it
                    } else {
                        val replaced = savedStateHandle.get<String>(NEW_LOGO)
                        savedStateHandle[NEW_LOGO] = logo
                        replaced?.let { discardOwned(listOf(it)) }
                        endUndo() // a new logo: the one before a cut is no longer the one to go back to (#252)
                    }
                }
                LogoProgress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't store the logo")
                LogoProgress(failed = true)
            }
        }
    }

    /** Closes the logo crop without keeping the picture: the staged file is deleted, a held logo stays. */
    fun cancelLogoCrop() {
        val staged = savedStateHandle.get<String>(CROP_LOGO) ?: return
        savedStateHandle[CROP_LOGO] = null
        photos.discard(listOf(staged))
    }

    /** Deletes the logo held for the new store (#188): its tile shows the initials again. */
    fun removeLogo() {
        if (!canChangeLogo()) return
        val held = savedStateHandle.get<String>(NEW_LOGO) ?: return
        savedStateHandle[NEW_LOGO] = null
        discardOwned(listOf(held))
        endUndo() // the original before a cut goes too (#252)
    }

    /**
     * The new-store form is left without Create (#188): Discard on Back, or Use <store>. The logo held for it and a
     * picture staged for its crop are deleted at once. Not once Create has been handed the logo, even on a form restored
     * while that Create ran (#99): the store names it. `onCleared` deletes nothing, as on the card form (#95).
     */
    fun discard() {
        val current = progress.value
        if (current.saving || current.createdStoreId != null || savedStateHandle.get<String>(HANDED_LOGO) != null) return
        discarded = true
        val files = listOfNotNull(
            savedStateHandle.get<String>(NEW_LOGO),
            savedStateHandle.get<String>(CROP_LOGO),
            savedStateHandle.get<String>(UNDO_LOGO), // the original before a cut (#252)
        )
        savedStateHandle[NEW_LOGO] = null
        savedStateHandle[CROP_LOGO] = null
        savedStateHandle[UNDO_LOGO] = null
        discardOwned(files)
    }

    // Reads the inputs, not `state`, so a guard holds whatever the screen observes.
    private fun canChangeLogo(): Boolean {
        val current = progress.value
        return route.storeId == null && !logoProgress.value.working && savedStateHandle.get<String>(CROP_LOGO) == null &&
            !current.saving && current.createdStoreId == null && savedStateHandle.get<String>(HANDED_LOGO) == null &&
            savedStateHandle.get<Float>(CUT_TOLERANCE) == null
    }

    /** The Remove background panel is open and nothing runs (#252): its slider, Cancel and Apply work. */
    private fun panelIdle(): Boolean {
        val current = progress.value
        return savedStateHandle.get<Float>(CUT_TOLERANCE) != null && !logoProgress.value.working && !current.saving &&
            current.createdStoreId == null && savedStateHandle.get<String>(HANDED_LOGO) == null
    }

    /** Opens the Remove background panel (#252) on the held logo cut at [START_CUT_TOLERANCE], whatever the logo. */
    fun openRemoveBackground() {
        if (!canChangeLogo() || savedStateHandle.get<String>(NEW_LOGO) == null) return
        savedStateHandle[CUT_TOLERANCE] = START_CUT_TOLERANCE
    }

    /** Cuts the panel's preview at [tolerance], kept within 0 to [MAX_CUT_TOLERANCE] (#252). */
    fun onCutTolerance(tolerance: Float) {
        if (!panelIdle()) return
        savedStateHandle[CUT_TOLERANCE] = tolerance.coerceIn(0f, MAX_CUT_TOLERANCE)
    }

    /** Closes the Remove background panel; nothing is written (#252). */
    fun cancelRemoveBackground() {
        if (!panelIdle()) return
        savedStateHandle[CUT_TOLERANCE] = null
    }

    /**
     * Holds the logo cut at the panel's tolerance instead of the held one (#252), drawn as the contrast check chooses, as
     * any held logo. The held file itself is kept for [undoRemoveBackground] (no copy: the form owns it); a second Apply
     * deletes the original before it, so Undo goes back one step. One step that isn't cancelled, as a crop's: a failure
     * keeps the held logo and deletes what it wrote; an Apply finishing once the form is gone deletes the cut, which
     * nothing names. The panel closes either way.
     */
    fun applyRemoveBackground() {
        val tolerance = savedStateHandle.get<Float>(CUT_TOLERANCE) ?: return
        if (!panelIdle()) return
        val held = savedStateHandle.get<String>(NEW_LOGO) ?: return
        val cut = logoCut.value?.takeIf { it.logo == held }?.cut ?: return
        logoProgress.value = LogoProgress(working = true)
        viewModelScope.launch {
            val written = mutableListOf<String>()
            logoProgress.value = try {
                withContext(NonCancellable) {
                    val picture = withContext(computation) { cut.at(tolerance.toDouble()) }
                    val logo = photos.storeLogo(picture).also { written += it }
                    if (discarded || closed) {
                        photos.discard(listOf(logo)) // the form was left meanwhile: nothing will hold it
                    } else {
                        endUndo() // an earlier cut's original: Undo goes back one step
                        savedStateHandle[UNDO_LOGO] = held
                        savedStateHandle[NEW_LOGO] = logo
                    }
                }
                LogoProgress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't remove the logo's background")
                photos.discard(written) // nothing names them
                LogoProgress(failed = true)
            }
            savedStateHandle[CUT_TOLERANCE] = null
        }
    }

    /** Holds the logo the last [applyRemoveBackground] replaced again (#252); the cut is deleted. */
    fun undoRemoveBackground() {
        if (!canChangeLogo() || !canUndo.value) return
        val original = savedStateHandle.get<String>(UNDO_LOGO) ?: return
        val cut = savedStateHandle.get<String>(NEW_LOGO)
        savedStateHandle[NEW_LOGO] = original
        savedStateHandle[UNDO_LOGO] = null
        cut?.let { discardOwned(listOf(it)) }
    }

    /** Ends Undo (#252): the original kept for it is deleted. */
    private fun endUndo() {
        savedStateHandle.get<String>(UNDO_LOGO)?.let { discardOwned(listOf(it)) }
        savedStateHandle[UNDO_LOGO] = null
    }

    /**
     * Deletes the form's own [names] in the background. Not a Wallet pass's logo (#22 slice 3): the form holds it without
     * owning it, so "Other card" again from the same pass still has it; the sweep deletes it once no store names it.
     */
    private fun discardOwned(names: Collection<String>) {
        val owned = names.filter { it != route.passLogo }
        if (owned.isNotEmpty()) photos.discard(owned)
    }

    /**
     * [store] with the new store's [logo] (#188), drawn as the contrast check chooses for the colour it is saved with
     * (#240). A logo whose file is gone (swept while the form was away) is none. A Wallet pass's logo isn't the form's
     * (#22 slice 3): the store gets a copy, handed to [onCopied], so "Other card" from the same pass still has it.
     */
    private suspend fun withLogo(store: Store, logo: String?, onCopied: (String) -> Unit): Store {
        val kept = logo?.takeIf { photos.exists(it) } ?: return store
        val own = if (kept == route.passLogo) photos.stagePhoto(kept).also(onCopied) else kept
        return store.copy(logo = own, logoTreatment = treatmentFor(photos.logoPixels(own), store.color))
    }

    /** As the logo screen checks a new logo (#240): As is when its pixels can't be read or [color] isn't one. */
    private fun treatmentFor(pixels: IntArray?, color: String): LogoTreatment {
        val brand = color.toBrandColorOrNull()?.toArgb() ?: return LogoTreatment.AS_IS
        return pixels?.let { preselectedTreatment(it, brand) } ?: LogoTreatment.AS_IS
    }

    /** Deletes the edited store and its cards (#53). If that fails, [CustomStoreState.deletion] says so. */
    fun delete() {
        val store = (edited.value as? Edited.Found)?.store ?: return
        if (deletion.value == Deletion.DELETING || deletion.value == Deletion.DELETED) return
        deletion.value = Deletion.DELETING
        viewModelScope.launch {
            deletion.value = try {
                withContext(NonCancellable) { storeRepository.delete(store.id) } // as a save (#65)
                Deletion.DELETED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // as a failed card delete (#8): said in the dialog
                Timber.e(e, "Couldn't delete the store")
                Deletion.FAILED
            }
        }
    }

    /** The delete dialog was closed: a failure is forgotten, so the dialog opens afresh next time. */
    fun dismissDeletion() {
        if (deletion.value == Deletion.FAILED) deletion.value = Deletion.NONE
    }

    /** The fields as shown: what was changed, else the edited store's, else a new store's opening values. */
    private fun inputs(edited: Edited, name: String?, color: String?): Inputs {
        val store = (edited as? Edited.Found)?.store
        return Inputs(
            name = name ?: store?.name ?: opening.name,
            color = color ?: store?.color ?: opening.color,
        )
    }

    private data class Inputs(val name: String, val color: String) {
        /** As save would store them (#209): the name trimmed, so spaces alone aren't a change. */
        fun differFrom(opening: Inputs) = name.trim() != opening.name.trim() || color != opening.color
    }

    private sealed interface Edited {
        data object New : Edited
        data object Loading : Edited
        data object Gone : Edited
        data class Found(val store: Store) : Edited
    }

    private class HeldLogo(val name: String, val pixels: IntArray?)

    private data class BackgroundState(
        val canRemove: Boolean = false,
        val preview: BackgroundCutPreview? = null,
        val canUndo: Boolean = false,
    )

    private data class LogoProgress(val working: Boolean = false, val failed: Boolean = false)

    /** [named] is the held logo's name as saved, [held] the logo once its file is found. */
    private data class LogoInputs(
        val cropping: String?,
        val named: String?,
        val held: HeldLogo?,
        val progress: LogoProgress,
        val handed: Boolean,
    ) {
        /**
         * The held logo differs from the one the form opened with (#188, #209): any logo, or for a pass's form (#22
         * slice 3) anything but the pass's own. A held logo whose file is gone is none.
         */
        fun differsFrom(opening: String?): Boolean = named != opening && (named == null || held != null)
    }

    private data class Progress(
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
        val createdStoreId: String? = null,
        val saved: Boolean = false,
    )

    /** A colour a custom store can have; [name] is what a screen reader says, as a string resource (#72). */
    data class Swatch(@StringRes val name: Int, val hex: String)

    companion object {
        /**
         * The custom-store colour other than white and black nearest [hex] (`#RRGGBB`, a Wallet pass's, #22 slice 2) by CIE76 ΔE in Lab, which
         * sends a dark navy to blue where RGB distance picks grey. A neutral colour is white from L* 90, black up to L* 20,
         * and the first colour between (a grey), as for `null` or anything else (#340).
         * Known odd picks: pure blue lands on purple, saddle-brown on red ([wiki: 2026-12-19-wallet-pass-import]).
         */
        fun nearestColor(hex: String?): String {
            val pixel = hex?.takeIf { HEX_COLOR.matches(it) }?.substring(1)?.toInt(16) ?: return COLORS.first().hex
            val target = lab(pixel)
            // A neutral has no near hue: Lab sent white to teal and black to brown (review of #22). A light one is white,
            // a dark one black; a grey between says nothing about a brand, and gets the default (#340).
            if (hypot(target[1], target[2]) < NEUTRAL_CHROMA) {
                return when {
                    target[0] >= WHITE_LIGHTNESS -> WHITE.hex
                    target[0] <= BLACK_LIGHTNESS -> BLACK.hex
                    else -> COLORS.first().hex
                }
            }
            // White and black aren't brand hues: in the search they'd take dark navies and pale yellows (#340).
            return (COLORS - WHITE - BLACK).minBy { swatch ->
                val lab = lab(swatch.hex.substring(1).toInt(16))
                (0..2).sumOf { (lab[it] - target[it]).let { d -> d * d } }
            }.hex
        }

        private val HEX_COLOR = Regex("#[0-9A-Fa-f]{6}")

        /** Lab chroma under which a colour is neutral: greys are near 0, an off-white 2.5; the grey swatch is 9.9. */
        private const val NEUTRAL_CHROMA = 5.0

        /** L* from which a neutral is white: an off-white `#F5F5F0` is 96.5, `#E3E3E3` 90.2 (#340). */
        private const val WHITE_LIGHTNESS = 90.0

        /** L* up to which a neutral is black: `#1C1C1E` is 11, `#303030` 19.9 (#340). */
        private const val BLACK_LIGHTNESS = 20.0

        /** White and black (#340): store colours after the eight, and the logo screen's first two ([LOGO_COLOURS]). */
        val WHITE = Swatch(R.string.colour_white, "#FFFFFF")
        val BLACK = Swatch(R.string.colour_black, "#000000")

        val COLORS: List<Swatch> = listOf(
            Swatch(R.string.colour_blue, "#1E5AA8"),
            Swatch(R.string.colour_red, "#C62828"),
            Swatch(R.string.colour_green, "#2E7D32"),
            Swatch(R.string.colour_orange, "#EF6C00"),
            Swatch(R.string.colour_purple, "#6A1B9A"),
            Swatch(R.string.colour_teal, "#00796B"),
            Swatch(R.string.colour_brown, "#5D4037"),
            Swatch(R.string.colour_grey, "#455A64"),
            WHITE,
            BLACK,
        )

        private const val NAME = "name"
        private const val COLOR = "color"
        private const val CROP_LOGO = "cropLogo"
        private const val NEW_LOGO = "newLogo"
        private const val HANDED_LOGO = "handedLogo"
        private const val CUT_TOLERANCE = "cutTolerance"
        private const val UNDO_LOGO = "undoLogo"
        private const val PASS_LOGO_HELD = "passLogoHeld"
    }
}
