package app.bdaniel.loyscan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import android.net.Uri
import androidx.compose.material3.LinearProgressIndicator
import app.bdaniel.loyscan.ui.LeaveFormDialog
import app.bdaniel.loyscan.ui.LogoSearch
import app.bdaniel.loyscan.ui.PhotoCropScreen
import app.bdaniel.loyscan.ui.BackgroundRemovalScreen
import app.bdaniel.loyscan.ui.rememberLogoSearch
import app.bdaniel.loyscan.ui.scanner.PicturePicker
import app.bdaniel.loyscan.ui.scanner.rememberPicturePicker
import app.bdaniel.loyscan.ui.LogoPreview
import app.bdaniel.loyscan.ui.barcodeFormatName
import app.bdaniel.loyscan.ui.theme.Spacing
import app.bdaniel.loyscan.ui.theme.icons.Icons
import app.bdaniel.loyscan.ui.ColourSwatch

const val CUSTOM_STORE_NAME_TAG = "customStoreName"

/**
 * "Other card": a store that isn't listed, with a name and a colour (its cards' barcode type is chosen on the card form,
 * #187). It follows the scan (#188) and says what was scanned, or that the number is typed by hand; creating it opens
 * its card form. It offers the listed stores the scan or the typed name points to, each with "Use <store>", which opens
 * that store's card form instead, and a logo slot whose logo is held until Create (#188). Editing a custom store (#53)
 * saves it and goes back; it can also be deleted, after a confirmation that says how many cards go with it, and its logo
 * is shown with a way to its logo screen (#151).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomStoreScreen(
    directions: CustomStoreDirections,
    viewModel: CustomStoreViewModel = hiltViewModel(),
    picker: @Composable (onPicked: (Uri?) -> Unit) -> PicturePicker = { rememberPicturePicker(it) },
    logoSearch: LogoSearch = rememberLogoSearch(),
) {
    val state by viewModel.state.collectAsState()
    val pick = picker(viewModel::onLogoPicked)
    // Use <store> leaves the new store behind: the logo held for it goes at once (#188).
    val useStore = { storeId: String, passedOver: List<String> ->
        viewModel.discard()
        directions.useStore(storeId, passedOver)
    }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.createdStoreId) {
        state.createdStoreId?.let { directions.onCreated(it, state.passedOver) }
    }
    LaunchedEffect(state.saved, state.deletion) {
        if (state.saved || state.deletion == Deletion.DELETED) directions.toBack()
    }
    // Back with changes asks first (#209).
    var leaving by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = state.hasChanges) { leaving = true }
    if (leaving && state.hasChanges) {
        LeaveFormDialog(
            title = stringResource(if (state.editing) R.string.save_changes_question else R.string.discard_store_question),
            saveText = if (state.canSave) stringResource(R.string.save) else null, // "Save" even for Create, as #209 names it
            onSave = {
                leaving = false
                viewModel.save()
            },
            onDiscard = {
                leaving = false
                viewModel.discard() // a new store's logo goes at once (#188)
                directions.toBack()
            },
            onKeepEditing = { leaving = false },
        )
    }

    Box {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (state.editing) R.string.edit_store else R.string.new_store)) },
                    navigationIcon = {
                        IconButton(onClick = { if (state.hasChanges) leaving = true else directions.toBack() }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    actions = {
                        if (state.editing && state.ready) {
                            IconButton(onClick = { confirmingDelete = true }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                    },
                )
            },
            containerColor = Color.Transparent,
        ) { innerPadding ->
            if (state.storeGone) {
                Text(stringResource(R.string.store_gone), modifier = Modifier.padding(innerPadding).padding(Spacing.l))
            }
            if (confirmingDelete && state.ready && state.deletion != Deletion.DELETED) {
                ConfirmDelete(
                    storeName = state.storedName.orEmpty(),
                    cardCount = state.cardCount,
                    failed = state.deletion == Deletion.FAILED,
                    deleting = state.deletion == Deletion.DELETING,
                    onConfirm = viewModel::delete,
                    onDismiss = {
                        confirmingDelete = false
                        viewModel.dismissDeletion()
                    },
                )
            }
            if (!state.ready) return@Scaffold
            Column(
                Modifier.padding(innerPadding).verticalScroll(rememberScrollState()).padding(Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.l),
            ) {
                when (val scan = state.scan) { // the number the new store's card gets (#188)
                    is ScanLine.Scanned -> Text(
                        stringResource(R.string.scanned_number_format, scan.number, barcodeFormatName(scan.format)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    ScanLine.ByHand -> Text(stringResource(R.string.number_entered_by_hand), style = MaterialTheme.typography.bodyMedium)
                    null -> {}
                }
                state.scanSuggestions.forEach { store -> // a catalogue store's rule reads the scan (#188)
                    SuggestedStore(stringResource(R.string.looks_like_store_card, store.name), store.name) {
                        useStore(store.id, state.passedOver - store.id)
                    }
                }
                OutlinedTextField(
                    value = viewModel.name,
                    onValueChange = viewModel::onNameChange,
                    modifier = Modifier.fillMaxWidth().testTag(CUSTOM_STORE_NAME_TAG),
                    label = { Text(stringResource(R.string.store_name)) },
                    singleLine = true,
                )
                state.nameMatches.forEach { store -> // the typed name is a listed store's (#188)
                    SuggestedStore(stringResource(R.string.store_already_listed, store.name), store.name) {
                        useStore(store.id, state.passedOver)
                    }
                }
                Text(stringResource(R.string.store_colour), style = MaterialTheme.typography.titleSmall)
                // The swatches' 48dp touch targets are 4dp apart, so their 40dp circles are 12dp apart (#246).
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    CustomStoreViewModel.COLORS.forEach { swatch ->
                        ColourSwatch(
                            hex = swatch.hex,
                            name = stringResource(swatch.name),
                            selected = swatch.hex == state.color,
                            onClick = { viewModel.onColorChange(swatch.hex) },
                        )
                    }
                }
                val storeId = state.storeId
                if (storeId != null) { // the edit form: its logo screen (#151)
                    Text(stringResource(R.string.logo), style = MaterialTheme.typography.titleSmall)
                    LogoPreview(name = state.name, color = state.color, logo = state.logo, logoTreatment = state.logoTreatment)
                    OutlinedButton(onClick = { directions.toStoreLogo(storeId) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.change_logo), textAlign = TextAlign.Center)
                    }
                } else { // a new store has no id for the logo screen before Create, so the form holds its logo (#188)
                    NewStoreLogoSlot(
                        state = state,
                        onChoose = pick::pick,
                        onSearch = { logoSearch.open(state.name.trim()) },
                        onRemoveBackground = viewModel::openRemoveBackground,
                        onUndoBackground = viewModel::undoRemoveBackground,
                        onRemove = viewModel::removeLogo,
                    )
                }
                if (state.saveFailed) {
                    Text(
                        stringResource(R.string.store_save_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Button(onClick = viewModel::save, enabled = state.canSave, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (state.editing) R.string.save else R.string.create))
                }
            }
        }
        state.cropping?.let { cropping -> // the logo screen's square crop (#151), for the new store's logo (#188)
            PhotoCropScreen(
                photo = cropping,
                description = stringResource(R.string.logo_picture),
                onConfirm = viewModel::confirmLogoCrop,
                onCancel = viewModel::cancelLogoCrop,
                aspectRatio = 1f,
                zoomOutToFit = true,
                useWholeLabel = stringResource(R.string.use_whole_image),
            )
        }
        state.backgroundCut?.let { cut -> // the logo screen's Remove background panel (#252), on the form's colour
            BackgroundRemovalScreen(
                preview = cut,
                brandColor = state.color,
                working = state.logoWorking,
                onTolerance = viewModel::onCutTolerance,
                onCancel = viewModel::cancelRemoveBackground,
                onApply = viewModel::applyRemoveBackground,
            )
        }
    }
}

/**
 * The new store's logo (#188): the tile as typed, with the logo held for it; Choose image (then the square crop), Find a
 * logo online (a search for "<name> logo", so not before a name is typed) and, with a logo, Remove background (#252),
 * Undo remove background after it, and Remove logo. There are no card photos to use yet.
 */
@Composable
private fun NewStoreLogoSlot(
    state: CustomStoreState,
    onChoose: () -> Unit,
    onSearch: () -> Unit,
    onRemoveBackground: () -> Unit,
    onUndoBackground: () -> Unit,
    onRemove: () -> Unit,
) {
    Text(stringResource(R.string.logo), style = MaterialTheme.typography.titleSmall)
    LogoPreview(name = state.name, color = state.color, logo = state.logo, logoTreatment = state.logoTreatment)
    if (state.logoWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.logoFailed) {
        Text(
            stringResource(R.string.logo_failed),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    OutlinedButton(onClick = onChoose, enabled = state.canChangeLogo, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.choose_image), textAlign = TextAlign.Center)
    }
    OutlinedButton(onClick = onSearch, enabled = state.name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.find_logo_online), textAlign = TextAlign.Center)
    }
    if (state.canRemoveBackground) {
        OutlinedButton(onClick = onRemoveBackground, enabled = state.canChangeLogo, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.remove_background), textAlign = TextAlign.Center)
        }
    }
    if (state.canUndoBackground) {
        TextButton(onClick = onUndoBackground, enabled = state.canChangeLogo, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.undo_remove_background), textAlign = TextAlign.Center)
        }
    }
    if (state.logo != null) {
        TextButton(onClick = onRemove, enabled = state.canChangeLogo, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.remove_logo), textAlign = TextAlign.Center)
        }
    }
}

/** A store the new-store form suggests (#188): [text] says why, "Use <store>" opens its card form. */
@Composable
private fun SuggestedStore(text: String, storeName: String, onUse: () -> Unit) {
    Column {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onUse) { Text(stringResource(R.string.use_store, storeName)) }
    }
}

/** Asks before deleting the store, saying how many cards go with it. A failed delete is said here, and "Delete" tries again. */
@Composable
private fun ConfirmDelete(
    storeName: String,
    cardCount: Int,
    failed: Boolean,
    deleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_store_question, storeName)) },
        text = {
            Text(
                when {
                    failed -> stringResource(R.string.delete_store_failed)
                    // Not a plural's "zero": English and Hungarian use "other" for 0.
                    cardCount == 0 -> stringResource(R.string.store_has_no_cards)
                    else -> pluralStringResource(R.plurals.store_cards_deleted_with_it, cardCount, cardCount)
                },
                color = if (failed) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = !deleting) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
