package com.bdaniel.loyscan

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.bdaniel.loyscan.data.photos.CardPhotos
import com.bdaniel.loyscan.data.photos.LogoPicture
import com.bdaniel.loyscan.data.photos.PhotoCrop
import com.bdaniel.loyscan.di.ComputationDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import com.bdaniel.loyscan.data.photos.withoutMissing
import com.bdaniel.loyscan.data.repository.LoyaltyCardRepository
import com.bdaniel.loyscan.data.repository.StoreRepository
import androidx.compose.ui.graphics.toArgb
import com.bdaniel.loyscan.domain.LogoStyle
import com.bdaniel.loyscan.domain.LogoTreatment
import com.bdaniel.loyscan.ui.defaultLogoTint
import com.bdaniel.loyscan.ui.BackgroundCut
import com.bdaniel.loyscan.ui.backgroundCut
import com.bdaniel.loyscan.ui.preselectedTreatment
import com.bdaniel.loyscan.ui.toBrandColorOrNull
import com.bdaniel.loyscan.domain.Store
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** What a store's logo screen shows (#151). */
data class StoreLogoState(
    /** The store, its [Store.logo] `null` when it has none or its file is missing; `null` while loading or gone. */
    val store: Store? = null,
    /** The store has loaded. */
    val ready: Boolean = false,
    /** No store has the routed id (deleted while the screen was open). */
    val storeGone: Boolean = false,
    /** The staged picture the crop screen is open on, or `null`. */
    val cropping: String? = null,
    /** A picture is being copied in or stored, or the logo saved or removed: nothing else can start. */
    val working: Boolean = false,
    /** The last picture couldn't be used, or the logo couldn't be saved or removed. */
    val failed: Boolean = false,
    /** How the logo is drawn couldn't be saved (#240). */
    val styleFailed: Boolean = false,
    /** The front photos of the store's cards, a source for the logo; only those whose file is there. */
    val cardPhotos: List<CardPhotoChoice> = emptyList(),
    /** [cardPhotos] has loaded: an empty list before then says nothing about the store's cards. */
    val cardPhotosLoaded: Boolean = false,
    /**
     * The store has a logo to cut the background of (#252), whatever the logo (slice 2): one that can't be read opens the
     * panel with no preview, and nothing to apply.
     */
    val canRemoveBackground: Boolean = false,
    /** The Remove background panel, `null` while it is closed (#252). */
    val backgroundCut: BackgroundCutPreview? = null,
    /** The logo is a cut whose original can still be brought back (#252). */
    val canUndoBackground: Boolean = false,
    /** A copy of the logo is kept for Undo (#252), even when Undo isn't offered (the store gone): leaving deletes it. */
    val keepsUndoCopy: Boolean = false,
) {
    val canChange: Boolean get() = ready && !working && cropping == null && backgroundCut == null
}

/**
 * The Remove background panel (#252): the logo cut at [tolerance] (a CIE76 ΔE, 0 to [MAX_CUT_TOLERANCE]), `null` while
 * it is being read or cut.
 */
data class BackgroundCutPreview(val picture: LogoPicture?, val tolerance: Float)

/** Where the Remove background panel's tolerance starts (#252): a white box with compression noise goes, light greys stay. */
const val START_CUT_TOLERANCE = 10f

/** The Remove background panel's largest tolerance (#252): past it, pale tints of most colours go too. */
const val MAX_CUT_TOLERANCE = 40f

/** A card's front photo offered as the logo's source (#151): [title] is its label, or its number when it has none. */
data class CardPhotoChoice(val cardId: String, val title: String, val photo: String)

/**
 * A store's logo (#151): the user picks a picture, frames it in a square crop, and it becomes the logo every card of
 * the store shows; or removes it. Like the card form's photos ([CardFormViewModel]), a pick is staged at once and the
 * staged name kept in the [SavedStateHandle], so the crop screen survives process death. The logo is stored and saved
 * in one non-cancellable step, so leaving the screen doesn't lose it, and a logo that can't be saved is deleted.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class StoreLogoViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val storeRepository: StoreRepository,
    cardRepository: LoyaltyCardRepository,
    private val photos: CardPhotos,
    @param:ComputationDispatcher private val computation: CoroutineDispatcher,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<StoreLogo>()
    private val storeId = route.storeId

    private val found: StateFlow<Found> = storeRepository.getAll()
        .map { stores ->
            stores.firstOrNull { it.id == storeId }
                ?.let { store -> Found.Store(store.copy(logo = store.logo?.takeIf { photos.exists(it) })) }
                ?: Found.Gone
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Found.Loading)

    private val cardPhotos: StateFlow<List<CardPhotoChoice>?> = cardRepository.getAllWithStore()
        .map { cards ->
            cards.filter { it.store.id == storeId && it.frontPhotoPath != null }
                .let { photos.withoutMissing(it) }
                .mapNotNull { card ->
                    card.frontPhotoPath?.let { CardPhotoChoice(card.id, card.label ?: card.displayNumber, it) }
                }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val cropping = savedStateHandle.getStateFlow<String?>(CROP_LOGO, null)
    private val progress = MutableStateFlow(Progress())

    /** The store's logo, read and ready to cut (#252); `null` cut when it can't be read or is all clear. */
    private val logoCut: StateFlow<LogoCut?> = found
        .map { (it as? Found.Store)?.store?.logo }
        .distinctUntilChanged()
        .mapLatest { logo ->
            logo?.let { LogoCut(it, photos.readLogo(it)?.let { picture -> withContext(computation) { backgroundCut(picture) } }) }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val cutTolerance = savedStateHandle.getStateFlow<Float?>(CUT_TOLERANCE, null)

    private val cutPicture: StateFlow<LogoPicture?> = combine(logoCut, cutTolerance) { cut, tolerance -> cut?.cut to tolerance }
        .mapLatest { (cut, tolerance) -> if (cut == null || tolerance == null) null else withContext(computation) { cut.at(tolerance.toDouble()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val undoLogo = savedStateHandle.getStateFlow<String?>(UNDO_LOGO, null)

    /** Undo is there while the store's logo is still the cut it made and the kept copy of the original is there. */
    private val canUndo: StateFlow<Boolean> = combine(found, undoLogo, savedStateHandle.getStateFlow<String?>(UNDO_CUT, null)) { found, copy, cut ->
        Triple((found as? Found.Store)?.store?.logo, copy, cut)
    }
        .distinctUntilChanged()
        .mapLatest { (logo, copy, cut) -> copy != null && logo != null && logo == cut && photos.exists(copy) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val background: StateFlow<BackgroundState> = combine(found, logoCut, cutTolerance, cutPicture, canUndo) { found, cut, tolerance, picture, canUndo ->
        val logo = (found as? Found.Store)?.store?.logo
        BackgroundState(
            canRemove = logo != null,
            preview = tolerance?.let { BackgroundCutPreview(picture, it) },
            canUndo = canUndo,
        )
    }.combine(undoLogo) { background, copy -> background.copy(keepsCopy = copy != null) }.stateIn(viewModelScope, SharingStarted.Eagerly, BackgroundState())

    /** The screen was left, or its ViewModel cleared: an Apply finishing later deletes the copy it kept (#252). */
    @Volatile
    private var gone = false

    val state: StateFlow<StoreLogoState> = combine(found, cardPhotos, cropping, progress, background) { found, cardPhotos, cropping, progress, background ->
        StoreLogoState(
            store = (found as? Found.Store)?.store,
            ready = found is Found.Store,
            storeGone = found is Found.Gone,
            cropping = cropping,
            working = progress.working,
            failed = progress.failed,
            styleFailed = progress.styleFailed,
            cardPhotos = cardPhotos.orEmpty(),
            cardPhotosLoaded = cardPhotos != null,
            canRemoveBackground = background.canRemove,
            backgroundCut = background.preview,
            canUndoBackground = background.canUndo,
            keepsUndoCopy = background.keepsCopy,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, StoreLogoState())

    init {
        route.picture?.let(::openCropOnce)
    }

    /**
     * Opens the crop on the staged [picture] the route brought (#151: shared to LoyScan as a store logo), once: a
     * Cancel, a Crop or process death doesn't bring it back. For a store that is gone it is discarded; a file that is
     * no longer there (swept meanwhile) opens nothing.
     */
    private fun openCropOnce(picture: String) {
        if (savedStateHandle.get<Boolean>(ROUTE_PICTURE_TAKEN) == true) return
        viewModelScope.launch {
            val found = found.first { it !is Found.Loading }
            savedStateHandle[ROUTE_PICTURE_TAKEN] = true
            when {
                found is Found.Gone -> photos.discard(listOf(picture))
                !photos.exists(picture) -> Unit
                // A picture picked while the file was checked is in the crop already: the user's latest choice stays.
                savedStateHandle.get<String>(CROP_LOGO) != null -> photos.discard(listOf(picture))
                else -> savedStateHandle[CROP_LOGO] = picture
            }
        }
    }

    /**
     * A picture picked for the logo, `null` when the picker was cancelled: copied in, an SVG drawn as a PNG (#211), then
     * the crop screen opens on it.
     */
    fun onPicked(picture: Uri?) {
        if (picture == null) return
        stageForCrop { photos.stageLogo(picture) }
    }

    /**
     * The front photo [photo] of one of the store's cards chosen for the logo: a copy is staged, so the card keeps its
     * photo, and the crop screen opens on it. A photo that isn't one of [StoreLogoState.cardPhotos] (the list changed
     * meanwhile) is refused, and says so.
     */
    fun onCardPhoto(photo: String) {
        if (cardPhotos.value.orEmpty().none { it.photo == photo }) {
            if (canChange()) progress.value = Progress(failed = true)
            return
        }
        stageForCrop { photos.stagePhoto(photo) }
    }

    /** Copies a picture in with [stage], then opens the crop screen on it; one at a time. */
    private fun stageForCrop(stage: suspend () -> String) {
        if (!canChange()) return
        progress.value = Progress(working = true)
        viewModelScope.launch {
            val staged = try {
                stage()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't copy the logo picture in")
                progress.value = Progress(failed = true)
                return@launch
            }
            savedStateHandle[CROP_LOGO] = staged
            progress.value = Progress()
        }
    }

    /**
     * Stores the staged picture framed by [crop] as the store's logo; the logo it replaces is deleted by the repository.
     * It is saved drawn the way the contrast check chose (#240, [treatmentFor]).
     */
    fun confirmCrop(crop: PhotoCrop) {
        val staged = savedStateHandle.get<String>(CROP_LOGO) ?: return
        savedStateHandle[CROP_LOGO] = null
        progress.value = Progress(working = true)
        viewModelScope.launch {
            progress.value = try {
                withContext(NonCancellable) { // finished even if the screen closes meanwhile (#65)
                    val logo = photos.cropLogo(staged, crop)
                    try {
                        storeRepository.setLogo(storeId, logo, treatmentFor(logo))
                    } catch (e: Exception) {
                        photos.discard(listOf(logo)) // nothing names it
                        throw e
                    }
                    endUndo() // a new logo: the one before the cut is no longer the one to go back to (#252)
                }
                Progress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't store the logo")
                Progress(failed = true)
            }
        }
    }

    /** Closes the crop screen without keeping the picture: the staged file is deleted. */
    fun cancelCrop() {
        val staged = savedStateHandle.get<String>(CROP_LOGO) ?: return
        savedStateHandle[CROP_LOGO] = null
        photos.discard(listOf(staged))
    }

    /** Removes the store's logo, which brings back the name on the brand colour; the repository deletes its file. */
    fun removeLogo() {
        if (!canChange() || (found.value as? Found.Store)?.store?.logo == null) return
        progress.value = Progress(working = true)
        viewModelScope.launch {
            progress.value = try {
                withContext(NonCancellable) {
                    storeRepository.setLogo(storeId, null)
                    endUndo()
                }
                Progress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't remove the logo")
                Progress(failed = true)
            }
        }
    }

    /**
     * Draws the store's logo in [style] (#240), `null` for As is, saved at once. Single colour or Recolour starts in white
     * or black, whichever contrasts more with the brand colour, unless a colour is already saved; As is clears the colour
     * and keeps the outline, which goes with any style. Only while the store has a logo.
     */
    fun onLogoStyle(style: LogoStyle?) {
        val store = (found.value as? Found.Store)?.store ?: return
        val current = store.logoTreatment
        saveLogoTreatment(
            if (style == null) current.copy(style = null, tint = null)
            else current.copy(style = style, tint = current.tint ?: defaultTint(store.color)),
        )
    }

    /** Draws the store's logo in [tint] (`#RRGGBB`, #240), saved at once; only while a style other than As is is chosen. */
    fun onLogoTint(tint: String) {
        val current = (found.value as? Found.Store)?.store?.logoTreatment ?: return
        if (current.style == null) return
        saveLogoTreatment(current.copy(tint = tint))
    }

    /** Draws the store's logo with an Outline, or without (#240), saved at once, with any style; only while it has a logo. */
    fun onLogoOutline(on: Boolean) {
        val current = (found.value as? Found.Store)?.store?.logoTreatment ?: return
        saveLogoTreatment(current.copy(outline = on))
    }

    private fun saveLogoTreatment(treatment: LogoTreatment) {
        if (!canChange() || (found.value as? Found.Store)?.store?.logo == null) return
        // One quick write per tap: no progress bar flashing on every swatch, only an earlier failure cleared. Only
        // styleFailed is touched: a picture copied in meanwhile keeps the screen working (review of PR #244).
        progress.update { it.copy(styleFailed = false) }
        viewModelScope.launch {
            val failed = try {
                withContext(NonCancellable) { storeRepository.setLogoTreatment(storeId, treatment) }
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't save how the logo is drawn")
                true
            }
            progress.update { it.copy(styleFailed = failed) }
        }
    }

    /** White or black, whichever contrasts more with the brand [color] (#240); white on a colour that can't be read. */
    private fun defaultTint(color: String): String = color.toBrandColorOrNull()?.toArgb()?.let(::defaultLogoTint) ?: WHITE

    /**
     * How the new [logo] is drawn on the store's brand colour as it is now (#240): As is unless it blends in. As is when
     * its pixels can't be read or the colour isn't one: the logo is saved all the same.
     */
    private suspend fun treatmentFor(logo: String): LogoTreatment {
        val brand = (found.value as? Found.Store)?.store?.color?.toBrandColorOrNull()?.toArgb() ?: return LogoTreatment.AS_IS
        val pixels = photos.logoPixels(logo) ?: return LogoTreatment.AS_IS
        return preselectedTreatment(pixels, brand)
    }

    /** Opens the Remove background panel (#252) on the logo cut at [START_CUT_TOLERANCE], while the store has a logo. */
    fun openRemoveBackground() {
        if (!canChange() || !background.value.canRemove) return
        savedStateHandle[CUT_TOLERANCE] = START_CUT_TOLERANCE
    }

    /** Cuts the panel's preview at [tolerance], kept within 0 to [MAX_CUT_TOLERANCE] (#252). */
    fun onCutTolerance(tolerance: Float) {
        if (savedStateHandle.get<Float>(CUT_TOLERANCE) == null || progress.value.working) return
        savedStateHandle[CUT_TOLERANCE] = tolerance.coerceIn(0f, MAX_CUT_TOLERANCE)
    }

    /** Closes the Remove background panel; nothing is written (#252). */
    fun cancelRemoveBackground() {
        if (progress.value.working) return
        savedStateHandle[CUT_TOLERANCE] = null
    }

    /**
     * Saves the logo cut at the panel's tolerance as the store's new logo (#252), drawn as the contrast check chooses for
     * it, without an Outline, as a new logo is ([treatmentFor]). A copy of the logo it replaces is kept for
     * [undoRemoveBackground], with how it was drawn; the repository deletes the original. One step that isn't cancelled,
     * as a crop's: a failure leaves the logo as it was and deletes what it wrote.
     */
    fun applyRemoveBackground() {
        val tolerance = savedStateHandle.get<Float>(CUT_TOLERANCE) ?: return
        val store = (found.value as? Found.Store)?.store ?: return
        val original = store.logo ?: return
        val cut = logoCut.value?.takeIf { it.logo == original }?.cut ?: return
        if (progress.value.working) return
        progress.value = Progress(working = true)
        viewModelScope.launch {
            val written = mutableListOf<String>()
            progress.value = try {
                withContext(NonCancellable) {
                    val picture = withContext(computation) { cut.at(tolerance.toDouble()) }
                    val copy = photos.stagePhoto(original).also { written += it }
                    val logo = photos.storeLogo(picture).also { written += it }
                    storeRepository.setLogo(storeId, logo, treatmentFor(logo))
                    endUndo() // an earlier cut's copy: Undo goes back one step
                    if (gone) {
                        photos.discard(listOf(copy)) // no Undo is left to use it
                    } else {
                        savedStateHandle[UNDO_LOGO] = copy
                        savedStateHandle[UNDO_CUT] = logo
                        savedStateHandle[UNDO_STYLE] = store.logoTreatment.style?.name
                        savedStateHandle[UNDO_TINT] = store.logoTreatment.tint
                        savedStateHandle[UNDO_OUTLINE] = store.logoTreatment.outline
                    }
                }
                Progress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't remove the logo's background")
                photos.discard(written) // nothing names them
                Progress(failed = true)
            }
            savedStateHandle[CUT_TOLERANCE] = null
        }
    }

    /**
     * Brings back the logo the last [applyRemoveBackground] replaced, drawn as it was (#252); the repository deletes the
     * cut. Only while the store's logo is still that cut and the kept copy is there; a failure keeps Undo.
     */
    fun undoRemoveBackground() {
        if (!canChange() || !canUndo.value) return
        val copy = savedStateHandle.get<String>(UNDO_LOGO) ?: return
        val treatment = LogoTreatment(
            style = savedStateHandle.get<String>(UNDO_STYLE)?.let(LogoStyle::valueOf),
            tint = savedStateHandle.get<String>(UNDO_TINT),
            outline = savedStateHandle.get<Boolean>(UNDO_OUTLINE) == true,
        )
        progress.value = Progress(working = true)
        viewModelScope.launch {
            progress.value = try {
                withContext(NonCancellable) {
                    storeRepository.setLogo(storeId, copy, treatment)
                    clearUndo()
                }
                Progress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Couldn't bring the logo back")
                Progress(failed = true)
            }
        }
    }

    /** The screen is being left (#252): the copy kept for Undo is deleted, and one an Apply still running keeps too. */
    fun leave() {
        gone = true
        endUndo()
    }

    override fun onCleared() {
        // Deletes nothing: an activity destroyed with the screen kept restores it from the saved state, Undo included (#95).
        gone = true
    }

    /** Ends Undo: the kept copy is deleted. */
    private fun endUndo() {
        savedStateHandle.get<String>(UNDO_LOGO)?.let { photos.discard(listOf(it)) }
        clearUndo()
    }

    private fun clearUndo() {
        // Set to null, not removed: a removed key's StateFlow is no longer updated when the key is set again.
        listOf(UNDO_LOGO, UNDO_CUT, UNDO_STYLE, UNDO_TINT, UNDO_OUTLINE).forEach { savedStateHandle[it] = null }
    }

    // Reads the inputs, not `state`, so a guard holds whatever the screen observes.
    private fun canChange() =
        found.value is Found.Store && !progress.value.working && savedStateHandle.get<String>(CROP_LOGO) == null &&
            savedStateHandle.get<Float>(CUT_TOLERANCE) == null

    private class LogoCut(val logo: String, val cut: BackgroundCut?)

    private data class BackgroundState(
        val canRemove: Boolean = false,
        val preview: BackgroundCutPreview? = null,
        val canUndo: Boolean = false,
        val keepsCopy: Boolean = false,
    )

    private data class Progress(val working: Boolean = false, val failed: Boolean = false, val styleFailed: Boolean = false)

    private sealed interface Found {
        data object Loading : Found
        data object Gone : Found
        data class Store(val store: com.bdaniel.loyscan.domain.Store) : Found
    }

    private companion object {
        const val CROP_LOGO = "cropLogo"
        const val ROUTE_PICTURE_TAKEN = "routePictureTaken"
        const val CUT_TOLERANCE = "cutTolerance"
        const val UNDO_LOGO = "undoLogo"
        const val UNDO_CUT = "undoCut"
        const val UNDO_STYLE = "undoStyle"
        const val UNDO_TINT = "undoTint"
        const val UNDO_OUTLINE = "undoOutline"
        const val WHITE = "#FFFFFF"
    }
}
