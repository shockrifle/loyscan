package app.bdaniel.loyscan

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import android.content.ClipData
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import coil.compose.AsyncImage
import app.bdaniel.loyscan.ui.theme.CardShape
import app.bdaniel.loyscan.ui.theme.Spacing
import app.bdaniel.loyscan.domain.LoyaltyCard
import app.bdaniel.loyscan.domain.cardFullName
import app.bdaniel.loyscan.data.share.CardLink
import app.bdaniel.loyscan.domain.Store
import app.bdaniel.loyscan.domain.LastUse
import app.bdaniel.loyscan.ui.CARD_ASPECT_RATIO
import app.bdaniel.loyscan.ui.CardPhoto
import app.bdaniel.loyscan.ui.CardShare
import app.bdaniel.loyscan.ui.rememberCardShare
import app.bdaniel.loyscan.ui.FullBrightness
import app.bdaniel.loyscan.ui.KeepScreenOn
import app.bdaniel.loyscan.ui.StatusBarIcons
import app.bdaniel.loyscan.ui.isPhoneInLandscape
import app.bdaniel.loyscan.ui.StoreInitials
import app.bdaniel.loyscan.ui.StoreLogoImage
import app.bdaniel.loyscan.ui.barcode.Barcode
import app.bdaniel.loyscan.ui.barcode.BarcodeEncoder
import app.bdaniel.loyscan.ui.barcode.EncodedBarcode
import app.bdaniel.loyscan.ui.barcode.cardLinkQrCode
import app.bdaniel.loyscan.ui.barcode.barcodeSize
import app.bdaniel.loyscan.ui.barcodeFormatName
import app.bdaniel.loyscan.ui.hiltImageLoader
import app.bdaniel.loyscan.ui.contrastingTextColor
import app.bdaniel.loyscan.ui.toBrandColorOrNull
import app.bdaniel.loyscan.ui.theme.icons.Icons
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

const val PHOTO_VIEWER_TAG = "photoViewer"

/** The store's logo in the card screen's band (#151, #210). */
const val STORE_LOGO_TAG = "storeLogo"

/** The card screen's band: Back, Edit and Delete, and the store's logo or initials, on the brand colour (#151, #210). */
const val STORE_HEADER_TAG = "storeHeader"

/** The store's initials in the band, when it has no logo or the logo can't be shown (#210). */
const val STORE_BAND_INITIALS_TAG = "storeBandInitials"

/** The band's logo or initials: their height, from the top of the icons to 16dp above the band's bottom (#210). */
private val BAND_LOGO_HEIGHT = 128.dp

/** The band's logo or initials on a phone in landscape, where the band is only the buttons' row (#234). */
private val SLIM_BAND_LOGO_HEIGHT = 40.dp

/** A button's touch target in the band, its 24dp icon centred in it: the row of Back, Edit and Delete is this tall. */
private val BAND_BUTTON_SIZE = 48.dp

/** Where a button's icon starts, (48 - 24) / 2 below the row's top: the logo's top lines up with it. */
private val BAND_ICON_TOP = 12.dp

/** The logo's inset on both sides: the end corner's two buttons and the row's padding, so it is centred and clear. */
private val BAND_LOGO_SIDE_INSET = BAND_BUTTON_SIZE * 2 + Spacing.xs

/**
 * The smallest a QR, Data Matrix or Aztec code's width, or a PDF417's height, gets on a phone in landscape; below it, the
 * number scrolls (#234).
 */
private val LANDSCAPE_CODE_MIN_SIZE = 96.dp

/**
 * A QR, Data Matrix or Aztec code's largest width, and a PDF417's largest height, on a phone in landscape (#234): what is left of the sheet's visible
 * [sheetHeight] once the rest above and below the code is laid out, as the sheet lays it out in landscape (its 16dp
 * padding, the one-line title, the 16dp gap, the surface's 16dp padding above and below, the 12dp gap and the number).
 * The lines' heights come from the type scale, so a larger font leaves the code less room. The sheet's 16dp padding
 * below the number isn't counted: the number may end at the sheet's edge, just above the navigation bar. Never above the card
 * sheet's [CARD_MATRIX_CODE_WIDTH], never below [LANDSCAPE_CODE_MIN_SIZE].
 */
@Composable
private fun landscapeCodeMaxSize(sheetHeight: Dp): Dp {
    val typography = MaterialTheme.typography
    val lines = with(LocalDensity.current) {
        maxOf(typography.titleMedium.lineHeight.toDp(), typography.bodyLarge.lineHeight.toDp()) +
            typography.headlineMedium.lineHeight.toDp()
    }
    val rest = lines + Spacing.l * 4 + Spacing.m
    return (sheetHeight - rest).coerceIn(LANDSCAPE_CODE_MIN_SIZE, CARD_MATRIX_CODE_WIDTH)
}

/** A 1D barcode's height in scan mode, when it runs across the screen (landscape). */
private val SCAN_MODE_LINEAR_HEIGHT = 200.dp

/** A QR, Data Matrix or Aztec code's largest width on the card sheet, about 25 mm; scan mode draws it as large as fits (#212). */
private val CARD_MATRIX_CODE_WIDTH = 160.dp

/** The barcode's white surface on the card sheet. */
const val BARCODE_SURFACE_TAG = "barcodeSurface"

/** The row under the note and photos with how often and when the card was used, and Reset usage (#292). */
const val USAGE_ROW_TAG = "usageRow"

/** The QR code of the card's link in "Show as QR" (#25 slice 2). */
const val CARD_LINK_QR_TAG = "cardLinkQr"


@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SharedTransitionScope.DetailScreen(
    cardId: String,
    color: String,
    added: Boolean = false,
    animatedVisibilityScope: AnimatedVisibilityScope,
    modifier: Modifier = Modifier,
    directions: DetailDirections,
    viewModel: DetailViewModel = hiltViewModel(),
    cardShare: CardShare = rememberCardShare(),
) {
    val card by viewModel.card.collectAsState()
    val deletion by viewModel.deletion.collectAsState()
    val usage by viewModel.usage.collectAsState()
    // Deleted elsewhere, or never there (#67): the band stays, with Back only, over a line saying so.
    val gone by viewModel.gone.collectAsState()
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(deletion) {
        if (deletion == Deletion.DELETED) directions.toBack()
    }
    // At the till the barcode must be readable, whatever the user's brightness setting.
    FullBrightness()
    // The opening counts as a use only once this screen has stayed resumed a while (#292): the back-stack entry is
    // paused under Edit, and with the app when it is left.
    LifecycleResumeEffect(viewModel) {
        viewModel.onResumed()
        onPauseOrDispose { viewModel.onPaused() }
    }
    // The route's colour draws the transition's first frames, before Room emits; the stored one from then on, so an
    // edit of the store made while this card was on the back stack shows on return (#226).
    val shownColor = if (card.id.isEmpty()) color else card.store.color
    val brandColor = shownColor.toBrandColorOrNull() ?: MaterialTheme.colorScheme.surfaceVariant
    // The band runs behind the status bar: its icons follow the band's own (#233).
    StatusBarIcons(dark = brandColor.contrastingTextColor() == Color.Black)
    val barcode = remember(card.barcodeContent, card.barcodeFormat) {
        BarcodeEncoder.encode(card.barcodeContent, card.barcodeFormat)
    }
    // A phone in landscape: the band is one slim row and the sheet's top is tighter, so the barcode and the number
    // fit the short screen (#234).
    val landscape = isPhoneInLandscape()
    var scanMode by rememberSaveable { mutableStateOf(false) }
    /** The side whose photo is shown full screen (#10), kept through a rotation. */
    var openPhoto by rememberSaveable { mutableStateOf<CardPhotoSide?>(null) }
    /** "Show as QR" (#25 slice 2) is open, kept through a rotation. */
    var showingQr by rememberSaveable { mutableStateOf(false) }
    // Share card and Show as QR (#25): the link, none until the card has loaded nor for a card over the link's caps; its
    // QR code, none for a link over a QR code's capacity. A version-40 code is costly, so both are kept.
    val link = remember(card) { card.takeIf { it.id.isNotEmpty() }?.let(CardLink::of) }
    val linkQrCode = remember(link) { link?.let(::cardLinkQrCode) }
    val snackbarHostState = remember { SnackbarHostState() }
    // A card that goes closes what was open over it, for good: they don't come back if the card does (an import).
    LaunchedEffect(gone) {
        if (gone) {
            confirmingDelete = false
            scanMode = false
            openPhoto = null
            showingQr = false
        }
    }
    // A card just added offers another once (#6). Kept until the snackbar ends, so turning the phone shows it again,
    // and gone after that or after Edit, so it isn't made again on return from the picker or the form. Scan mode
    // would hide it while it times out, so it waits until scan mode closes.
    var offeringAnother by rememberSaveable { mutableStateOf(added) }
    val cardAdded = stringResource(R.string.card_added)
    val addAnother = stringResource(R.string.add_another_card)
    LaunchedEffect(offeringAnother, scanMode) {
        if (!offeringAnother || scanMode) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(cardAdded, actionLabel = addAnother, duration = SnackbarDuration.Long)
        offeringAnother = false
        if (result == SnackbarResult.ActionPerformed) directions.toAddCard()
    }

    // A reset offers Undo (#292) for a Long snackbar, kept in the ViewModel so a rotation shows it again; it waits while
    // scan mode would hide it, as "Card added" does.
    val undo by viewModel.undo.collectAsState()
    val usageReset = stringResource(R.string.usage_reset)
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(undo, scanMode) {
        val offered = undo ?: return@LaunchedEffect
        if (scanMode) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(usageReset, actionLabel = undoLabel, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoReset(offered) else viewModel.forgetUndo(offered)
    }
    // Leaving the screen (Edit covers it) ends Undo; a rotation doesn't.
    val activity = LocalActivity.current
    DisposableEffect(viewModel) {
        onDispose { if (activity?.isChangingConfigurations != true) viewModel.forgetUndo() }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                StoreBand(
                    store = card.store,
                    slim = landscape,
                    brandColor = brandColor,
                    gone = gone,
                    onBack = { directions.toBack() },
                    // Edit needs the card's id, which is empty until Room emits.
                    onEdit = if (card.id.isEmpty()) null else {
                        {
                            offeringAnother = false
                            directions.toEdit(card.id, card.store.id)
                        }
                    },
                    onDelete = { confirmingDelete = true },
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            modifier = Modifier.sharedElement(
                // From the route, like the colour: the loaded card's id is empty until Room emits (#16).
                sharedContentState = rememberSharedContentState(key = cardTransitionKey(cardId)),
                animatedVisibilityScope = animatedVisibilityScope
            ),
            containerColor = Color.Transparent
        ) { paddingValues ->
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                if (gone) {
                    Text(stringResource(R.string.card_gone), modifier = Modifier.padding(Spacing.l))
                } else Card(
                    modifier = Modifier
                        .fillMaxSize()
                ) {
                    // The sheet's visible height, inside the band and the navigation bar: in landscape a matrix code's
                    // width and a PDF417's height are capped so the code and the number fit it (#234).
                    BoxWithConstraints {
                        val landscapeCodeSize = if (landscape) landscapeCodeMaxSize(maxHeight) else null
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(Spacing.l),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (landscape) {
                                // Side by side on one line, each cut short rather than wrapped (#234).
                                OneLine(
                                    first = {
                                        card.label?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                    second = { Text(text = card.store.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            } else {
                                card.label?.let { Text(text = it, style = MaterialTheme.typography.titleMedium) }
                                Text(text = card.store.name)
                            }
                            if (barcode != null) {
                                val showFullScreen = stringResource(R.string.show_full_screen)
                                Box(
                                    modifier = Modifier
                                        .padding(top = if (landscape) Spacing.l else Spacing.xl)
                                        .fillMaxWidth()
                                        // White whatever the theme, with a margin for the quiet zone: scanners need it.
                                        .background(Color.White, MaterialTheme.shapes.medium)
                                        .testTag(BARCODE_SURFACE_TAG)
                                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scanMode = true }) }
                                        .semantics { onClick(label = showFullScreen) { scanMode = true; true } }
                                        .padding(Spacing.l),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    // In landscape a matrix code's width and a stacked code's (PDF417) height are capped, so
                                    // the number stays on screen (#234); a 1D code is 120dp high either way.
                                    val stackedCap = if (landscapeCodeSize != null && !barcode.isLinear && !barcode.isMatrixCode) {
                                        Modifier.heightIn(max = landscapeCodeSize)
                                    } else Modifier
                                    Barcode(
                                        barcode,
                                        stackedCap.barcodeSize(barcode, matrixMaxWidth = landscapeCodeSize ?: CARD_MATRIX_CODE_WIDTH),
                                    )
                                }
                                // The card's own format couldn't be drawn (no writer, or content it can't hold).
                                if (barcode.format != card.barcodeFormat) {
                                    Text(
                                        text = stringResource(R.string.barcode_shown_as, barcodeFormatName(barcode.format)),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = Spacing.xs),
                                    )
                                }
                                // ZXing's EAN and UPC writers complete a number one digit short with the check digit
                                // they compute, so the barcode holds another number than the card's (#54).
                                if (barcode.content != card.barcodeContent) {
                                    Text(
                                        text = stringResource(R.string.barcode_encodes, barcode.content),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = Spacing.xs),
                                    )
                                }
                            } else if (card.barcodeContent.isNotEmpty()) {
                                // Too long for every format the card screen can draw readably (#285); the number is below.
                                // Empty content is a card not loaded yet.
                                Text(
                                    text = stringResource(R.string.barcode_too_long),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = Spacing.xl),
                                )
                            }
                            CopyableNumber(
                                number = card.displayNumber,
                                // With the barcode: the till reads one or the other.
                                modifier = Modifier.padding(top = Spacing.m),
                            )
                            // Under the number, so the barcode keeps its place at the top (#9).
                            card.note?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier
                                        .padding(top = Spacing.xl)
                                        .fillMaxWidth()
                                        .testTag(CARD_NOTE_TAG),
                                )
                            }
                            // Last: the photos are for the user, the barcode and number are for the till (#10).
                            val photos = CardPhotoSide.entries.mapNotNull { side -> card.photo(side)?.let { side to it } }
                            if (photos.isNotEmpty()) {
                                Row(
                                    // With the note when there is one, a group of their own after the number.
                                    modifier = Modifier.padding(top = if (card.note != null) Spacing.m else Spacing.xl).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                                ) {
                                    photos.forEach { (side, name) ->
                                        AsyncImage(
                                            model = CardPhoto(name),
                                            contentDescription = side.photoDescription,
                                            imageLoader = hiltImageLoader(),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(CARD_ASPECT_RATIO)
                                                .clip(CardShape)
                                                .clickable(onClickLabel = stringResource(R.string.show_full_screen)) { openPhoto = side },
                                        )
                                    }
                                    // A single photo keeps the size it has next to the other.
                                    if (photos.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                            // Last, under the note and photos: for the user, not the till (#292).
                            usage?.let { UsageRow(it, onReset = viewModel::resetUsage, modifier = Modifier.padding(top = Spacing.xl)) }
                            // Share card (#25): the link, with a line saying what the recipient can do with it; Show as QR
                            // (#25 slice 2): the same link as a QR code. Side by side, or one under the other when they
                            // don't fit (a large font).
                            val shareText = link?.let { stringResource(R.string.share_card_text, cardFullName(card.store.name, card.label), it) }
                            FlowRow(modifier = Modifier.padding(top = Spacing.m)) {
                                TextButton(onClick = { shareText?.let(cardShare::share) }, enabled = shareText != null) {
                                    Text(stringResource(R.string.share_card))
                                }
                                TextButton(onClick = { showingQr = true }, enabled = linkQrCode != null) {
                                    Text(stringResource(R.string.show_as_qr))
                                }
                            }
                            // A loaded card with no link is over the link's caps, one with a link but no code over a QR
                            // code's: say so rather than leave the buttons off (#25 review).
                            when {
                                card.id.isEmpty() -> Unit
                                link == null ->
                                    Text(stringResource(R.string.share_card_too_long), style = MaterialTheme.typography.bodySmall)
                                linkQrCode == null ->
                                    Text(stringResource(R.string.card_link_too_long_for_qr), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
        if (scanMode && barcode != null && !gone) {
            ScanMode(barcode, card.displayNumber, onExit = { scanMode = false })
        }
        openPhoto?.takeUnless { gone }?.let { side ->
            card.photo(side)?.let { PhotoViewer(it, side.photoDescription, onExit = { openPhoto = null }) }
        }
        if (showingQr && !gone) {
            linkQrCode?.let { CardLinkQrDialog(it, onDismiss = { showingQr = false }) }
        }
        if (confirmingDelete && deletion != Deletion.DELETED && !gone) {
            ConfirmDelete(
                failed = deletion == Deletion.FAILED,
                deleting = deletion == Deletion.DELETING,
                onConfirm = viewModel::delete,
                onDismiss = {
                    confirmingDelete = false
                    viewModel.dismissDeletion()
                },
            )
        }
    }
}

/**
 * How often and when the card was used, and Reset usage (#292). TalkBack reads the line without its dot.
 */
@Composable
private fun UsageRow(usage: Usage, onReset: () -> Unit, modifier: Modifier = Modifier) {
    val last = usage.last?.let { lastUseText(it) }
    val (text, spoken) = when {
        usage.useCount == 0 -> stringResource(R.string.card_not_used_yet).let { it to it }
        last == null -> pluralStringResource(R.plurals.card_used_times, usage.useCount, usage.useCount).let { it to it }
        else -> pluralStringResource(R.plurals.card_used_times_last, usage.useCount, usage.useCount, last) to
            pluralStringResource(R.plurals.card_used_times_last_spoken, usage.useCount, usage.useCount, last)
    }
    Row(
        modifier = modifier.fillMaxWidth().testTag(USAGE_ROW_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f).semantics { contentDescription = spoken },
        )
        TextButton(onClick = onReset, enabled = usage.resettable) { Text(stringResource(R.string.reset_usage)) }
    }
}

/** When the card was last used, in the screen's language; seven days or more ago as the short localised date. */
@Composable
private fun lastUseText(last: LastUse): String = when (last) {
    LastUse.Today -> stringResource(R.string.last_used_today)
    LastUse.Yesterday -> stringResource(R.string.last_used_yesterday)
    is LastUse.DaysAgo -> pluralStringResource(R.plurals.last_used_days_ago, last.days, last.days)
    is LastUse.On -> {
        val locale = LocalConfiguration.current.locales[0]
        remember(last.date, locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(last.date) }
    }
}

/**
 * The card screen's top (#210): one band in the [brandColor], behind the status bar too. Back sits in its start corner,
 * Edit and Delete in its end one, and between them, centred, the store's logo, [BAND_LOGO_HEIGHT] tall from the top of
 * the icons, with 16dp of band below; else its initials as its tile draws them ([StoreInitials]), never its name: the
 * sheet shows the name.
 * TalkBack reads the logo or initials as a heading with the store's name. [onEdit] is null while Edit can't open yet.
 * When the card is [gone] (#67), only Back is offered.
 * When [slim] (a phone in landscape, #234), the band is only the buttons' row, the logo [SLIM_BAND_LOGO_HEIGHT] tall
 * and centred in it, so the barcode keeps its room.
 * Why one band: `wiki/decisions/2026-11-24-detail-header-band.md`; why slim: `wiki/decisions/2026-12-03-landscape-card-band.md`.
 */
@Composable
private fun StoreBand(
    store: Store,
    brandColor: Color,
    slim: Boolean,
    gone: Boolean,
    onBack: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    // The store's logo (#151) when it loads; one that can't be loaded shows the initials, as a missing one does.
    var logoFailed by remember(store.logo) { mutableStateOf(false) }
    val logo = store.logo?.takeUnless { logoFailed }
    // The system bars a top app bar keeps clear of: the status bar above, a bar or cut-out at the side in landscape.
    val insets = TopAppBarDefaults.windowInsets
    // Black or white on the brand colour, as the initials and the tile's text are.
    val contentColor = brandColor.contrastingTextColor()
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(
            modifier = Modifier
                .testTag(STORE_HEADER_TAG)
                .fillMaxWidth()
                .background(brandColor)
                .windowInsetsPadding(insets),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(BAND_BUTTON_SIZE).padding(horizontal = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.back))
                }
                Spacer(Modifier.weight(1f))
                if (!gone) {
                    IconButton(onClick = { onEdit?.invoke() }, enabled = onEdit != null) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                    }
                }
            }
            // Beside the buttons rather than below them, so the logo can be large (#210).
            Box(
                modifier = Modifier
                    .then(
                        if (slim) Modifier.align(Alignment.CenterStart).padding(horizontal = BAND_LOGO_SIDE_INSET)
                        else Modifier.padding(start = BAND_LOGO_SIDE_INSET, top = BAND_ICON_TOP, end = BAND_LOGO_SIDE_INSET, bottom = Spacing.l)
                    )
                    .fillMaxWidth()
                    .height(if (slim) SLIM_BAND_LOGO_HEIGHT else BAND_LOGO_HEIGHT)
                    // No empty heading while the card loads (the transition's first frames).
                    .then(
                        if (store.name.isEmpty()) Modifier
                        else Modifier.semantics(mergeDescendants = true) { heading(); contentDescription = store.name }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (logo != null) {
                    StoreLogoImage( // TalkBack: the heading says the store's name.
                        logo = logo,
                        treatment = store.logoTreatment,
                        brandColor = store.color, // a logo comes with the stored store, never with the route's colour
                        onError = { logoFailed = true },
                        modifier = Modifier.fillMaxSize().testTag(STORE_LOGO_TAG),
                    )
                } else {
                    // Kept out of the heading, so TalkBack reads the store's name, not the letters.
                    StoreInitials(
                        initials = store.initials,
                        color = contentColor,
                        modifier = Modifier.clearAndSetSemantics { testTag = STORE_BAND_INITIALS_TAG },
                    )
                }
            }
        }
    }
}

/**
 * [first] and [second] side by side on one line, [first] first, 8dp apart (#234). Each takes its whole width when both
 * fit; when they don't, neither is cut below half the line while the other leaves it room, so a short label leaves a long
 * store name the rest. Each child is one line and cuts itself short. Their baselines line up.
 */
@Composable
private fun OneLine(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    Layout(contents = listOf(first, second)) { (firsts, seconds), constraints ->
        val gap = Spacing.s.roundToPx()
        val a = firsts.firstOrNull()
        val b = seconds.firstOrNull()
        val room = (constraints.maxWidth - if (a != null && b != null) gap else 0).coerceAtLeast(0)
        val wantA = a?.maxIntrinsicWidth(constraints.maxHeight) ?: 0
        val wantB = b?.maxIntrinsicWidth(constraints.maxHeight) ?: 0
        val widthA = minOf(wantA, maxOf(room / 2, room - wantB))
        val widthB = minOf(wantB, room - widthA)
        val placeA = a?.measure(Constraints(maxWidth = widthA))
        val placeB = b?.measure(Constraints(maxWidth = widthB))
        val baselineA = placeA?.get(FirstBaseline)?.takeIf { it != AlignmentLine.Unspecified } ?: 0
        val baselineB = placeB?.get(FirstBaseline)?.takeIf { it != AlignmentLine.Unspecified } ?: 0
        val baseline = maxOf(baselineA, baselineB)
        val topA = baseline - baselineA
        val topB = baseline - baselineB
        val height = maxOf(topA + (placeA?.height ?: 0), topB + (placeB?.height ?: 0))
        val width = (placeA?.width ?: 0) + (placeB?.width ?: 0) + if (placeA != null && placeB != null) gap else 0
        layout(width, height) {
            placeA?.placeRelative(0, topA)
            placeB?.placeRelative(width - placeB.width, topB)
        }
    }
}

/**
 * "Show as QR" (#25 slice 2): the card's link as a QR code, for another phone's camera, as large as the dialog allows,
 * black on white with its quiet zone, and what whoever scans it can do with the card. The screen is already at full
 * brightness.
 */
@Composable
private fun CardLinkQrDialog(code: EncodedBarcode, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            // The code takes what the warning leaves, square: as wide as the dialog in portrait, as tall as it can be on a
            // phone in landscape, where a full-width square would push the warning out (#25 review).
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.l), horizontalAlignment = Alignment.CenterHorizontally) {
                Barcode(
                    code,
                    Modifier
                        .weight(1f, fill = false)
                        .aspectRatio(1f)
                        .background(Color.White)
                        .testTag(CARD_LINK_QR_TAG),
                )
                Text(stringResource(R.string.card_link_qr_warning))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** Asks before deleting the card. A failed delete is said here, and "Delete" tries again. */
@Composable
private fun ConfirmDelete(failed: Boolean, deleting: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        // The list's dialog for one card: the same words.
        title = { Text(pluralStringResource(R.plurals.delete_cards_question, 1)) },
        text = {
            Text(
                pluralStringResource(if (failed) R.plurals.delete_cards_failed else R.plurals.delete_cards_explanation, 1),
                color = if (failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = !deleting) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The barcode alone, as large as the screen allows, black on white, with the screen kept on. In portrait a 1D barcode
 * takes all the height the number leaves, and [Barcode] runs it down the long side (#34). A tap or back closes it.
 */
@Composable
private fun ScanMode(barcode: EncodedBarcode, number: String, onExit: () -> Unit) {
    KeepScreenOn()
    // White behind the status bar too, whatever the band's colour (#233).
    StatusBarIcons(dark = true)
    BackHandler(onBack = onExit)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .clickable(onClickLabel = stringResource(R.string.close_full_screen), onClick = onExit)
            .testTag("scanMode")
            // Inside the system bars: the app draws edge to edge (#108, the number sat under the navigation bar).
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(Spacing.xl),
    ) {
        val alongTheHeight = barcode.isLinear && maxHeight > maxWidth
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Weighted, so it is measured after the number and gets only the height left (landscape).
            Barcode(
                barcode,
                if (alongTheHeight) Modifier.weight(1f).fillMaxWidth()
                else Modifier.weight(1f, fill = false).barcodeSize(barcode, linearHeight = SCAN_MODE_LINEAR_HEIGHT),
            )
            Text(
                text = number,
                color = Color.Black,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(top = Spacing.xl),
            )
        }
    }
}

private fun LoyaltyCard.photo(side: CardPhotoSide): String? =
    if (side == CardPhotoSide.FRONT) frontPhotoPath else backPhotoPath

/** One of the card's photos (#10), whole, on black over the whole screen. A tap or back closes it. */
@Composable
private fun PhotoViewer(photo: String, description: String, onExit: () -> Unit) {
    BackHandler(onBack = onExit)
    // Black behind the status bar too, whatever the band's colour (#233).
    StatusBarIcons(dark = false)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClickLabel = stringResource(R.string.close_full_screen), onClick = onExit)
            .testTag(PHOTO_VIEWER_TAG)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(Spacing.l),
    ) {
        AsyncImage(
            model = CardPhoto(photo),
            contentDescription = description,
            imageLoader = hiltImageLoader(),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** The number in large type; a tap copies it, exactly as shown. */
@Composable
private fun CopyableNumber(number: String, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipLabel = stringResource(R.string.card_number_clip_label)
    val copied = stringResource(R.string.number_copied)
    Text(
        text = number,
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier.clickable(onClickLabel = stringResource(R.string.copy_number)) {
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, number))) }
            // From Android 13 the system confirms a copy itself.
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            }
        },
    )
}
