package com.bdaniel.loyscan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bdaniel.loyscan.ui.ExportPicker
import com.bdaniel.loyscan.ui.ImportPicker
import com.bdaniel.loyscan.ui.rememberExportPicker
import com.bdaniel.loyscan.ui.rememberImportPicker
import com.bdaniel.loyscan.ui.theme.Spacing
import com.bdaniel.loyscan.ui.theme.icons.Icons

/**
 * The app's settings (#19), opened from My cards' Settings icon: backup and restore of the cards, and the About entry
 * that was a button on My cards (#150). The page scrolls, so a large font on a small phone reaches every row. The system
 * pickers are parameters, so a test passes its own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    directions: SettingsDirections,
    viewModel: SettingsViewModel = hiltViewModel(),
    exportPicker: ExportPicker = rememberExportPicker(viewModel::export),
    importPicker: ImportPicker = rememberImportPicker(viewModel::import),
) {
    val state by viewModel.state.collectAsState()
    val idle = state != BackupState.Exporting && state != BackupState.Importing
    val rowColours = ListItemDefaults.colors(containerColor = Color.Transparent)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = directions.toBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        containerColor = Color.Transparent,
    ) { innerPadding ->
        Column(Modifier.padding(innerPadding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.backup_and_restore),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = Spacing.l, vertical = Spacing.s),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.export_cards)) },
                supportingContent = { Text(stringResource(R.string.export_cards_note)) },
                colors = rowColours,
                modifier = Modifier.clickable(enabled = idle) { exportPicker.pick(viewModel.exportFileName) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.import_cards)) },
                supportingContent = { Text(stringResource(R.string.import_cards_note)) },
                colors = rowColours,
                modifier = Modifier.clickable(enabled = idle) { importPicker.pick() },
            )
            backupMessage(state)?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .padding(horizontal = Spacing.l, vertical = Spacing.s)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.s))
            ListItem(
                headlineContent = { Text(stringResource(R.string.about)) },
                leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
                colors = rowColours,
                modifier = Modifier.clickable(onClick = directions.toAbout),
            )
        }
    }
}

/** What the screen says about the backup that runs, or the last one; nothing before the first. */
@Composable
private fun backupMessage(state: BackupState): String? = when (state) {
    BackupState.Idle -> null
    BackupState.Exporting -> stringResource(R.string.exporting)
    BackupState.Importing -> stringResource(R.string.importing)
    BackupState.Exported -> stringResource(R.string.exported)
    is BackupState.Imported -> stringResource(
        R.string.import_result,
        pluralStringResource(R.plurals.cards_added, state.added, state.added),
        pluralStringResource(R.plurals.cards_already_here, state.alreadyHere, state.alreadyHere),
    )
    BackupState.NewerVersion -> stringResource(R.string.import_newer_version)
    BackupState.NotAnArchive -> stringResource(R.string.import_not_a_backup)
    BackupState.ExportFailed -> stringResource(R.string.export_failed)
    BackupState.ImportFailed -> stringResource(R.string.import_failed)
}
