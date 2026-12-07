package com.bdaniel.loyscan

import com.bdaniel.loyscan.data.photos.CardPhotos
import com.bdaniel.loyscan.data.photos.LogoPicture
import com.bdaniel.loyscan.ui.BackgroundCut
import com.bdaniel.loyscan.ui.backgroundCut
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

/**
 * The Remove background panel (#252): the logo cut at [tolerance] (a CIE76 ΔE, 0 to [MAX_CUT_TOLERANCE]), `null` while
 * it is being read or cut, or when the logo can't be read or is all clear.
 */
data class BackgroundCutPreview(val picture: LogoPicture?, val tolerance: Float)

/** Where the Remove background panel's tolerance starts (#252): a white box with compression noise goes, light greys stay. */
const val START_CUT_TOLERANCE = 10f

/** The Remove background panel's largest tolerance (#252): past it, pale tints of most colours go too. */
const val MAX_CUT_TOLERANCE = 40f

/** A logo file, read and ready to cut (#252); a `null` [cut] when it can't be read or is all clear. */
class LogoCut(val logo: String, val cut: BackgroundCut?)

/**
 * Each logo named here, read whole and readied for its cut on [computation] (#252), shared by the logo screen and the
 * new-store form; `null` for no logo. A new name drops the read of the one before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<String?>.logoCuts(photos: CardPhotos, computation: CoroutineDispatcher): Flow<LogoCut?> =
    distinctUntilChanged().mapLatest { logo ->
        logo?.let { LogoCut(it, photos.readLogo(it)?.let { picture -> withContext(computation) { backgroundCut(picture) } }) }
    }

/** The panel's preview (#252): [cuts]' logo cut at each [tolerance], on [computation]; `null` while the panel is closed. */
@OptIn(ExperimentalCoroutinesApi::class)
fun cutPictures(cuts: Flow<LogoCut?>, tolerance: Flow<Float?>, computation: CoroutineDispatcher): Flow<LogoPicture?> =
    combine(cuts, tolerance) { cut, at -> cut?.cut to at }
        .mapLatest { (cut, at) -> if (cut == null || at == null) null else withContext(computation) { cut.at(at.toDouble()) } }
