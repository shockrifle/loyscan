package app.bdaniel.loyscan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.bdaniel.loyscan.domain.RelockDelay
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
import app.bdaniel.loyscan.lock.Authenticator
import app.bdaniel.loyscan.lock.LocalAuthenticator
import app.bdaniel.loyscan.ui.ExportPicker
import app.bdaniel.loyscan.ui.ImportPicker
import app.bdaniel.loyscan.ui.rememberExportPicker
import app.bdaniel.loyscan.ui.rememberImportPicker
import app.bdaniel.loyscan.ui.theme.Spacing
import app.bdaniel.loyscan.ui.theme.icons.Icons

/**
 * The app's settings (#19), opened from My cards' Settings icon: the app lock (#20), backup and restore of the cards,
 * and the About entry that was a button on My cards (#150). The page scrolls, so a large font on a small phone reaches every row. The system
 * pickers are parameters, so a test passes its own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    directions: SettingsDirections,
    viewModel: SettingsViewModel = hiltViewModel(),
    exportPicker: ExportPicker = rememberExportPicker(viewModel::export),
    importPicker: ImportPicker = rememberImportPicker(viewModel::import),
    authenticator: Authenticator = LocalAuthenticator.current,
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
            AppLockRows(viewModel, authenticator, rowColours)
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
            GoogleBackupRow(viewModel, rowColours)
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

/**
 * The app lock (#20): its switch, which asks the phone before it changes, and while it is on the time LoyScan may be
 * away. Whether the phone can authenticate is read again each time Settings comes back, e.g. from setting a screen lock.
 * Nothing shows until the setting has been read.
 */
@Composable
private fun AppLockRows(viewModel: SettingsViewModel, authenticator: Authenticator, rowColours: ListItemColors) {
    val setting by viewModel.appLock.collectAsState()
    var able by remember { mutableStateOf(authenticator.canAuthenticate()) }
    LifecycleResumeEffect(authenticator) {
        able = authenticator.canAuthenticate()
        onPauseOrDispose {}
    }
    var choosingTime by rememberSaveable { mutableStateOf(false) }
    val confirmTitle = stringResource(R.string.app_lock_confirm_title)
    val lock = setting ?: return
    // A lock the phone can't open any more can still be turned off, without asking: there is nothing to ask with.
    val enabled = able || lock.on
    ListItem(
        headlineContent = { Text(stringResource(R.string.app_lock)) },
        supportingContent = {
            Column {
                Text(
                    stringResource(
                        when {
                            able -> R.string.app_lock_note
                            lock.on -> R.string.app_lock_not_working
                            else -> R.string.app_lock_unavailable
                        },
                    ),
                )
                // While the lock works, MainActivity sets FLAG_SECURE: say why recents is blank and screenshots fail.
                if (able && lock.on) Text(stringResource(R.string.app_lock_hides))
            }
        },
        trailingContent = { Switch(checked = lock.on, onCheckedChange = null, enabled = enabled) },
        colors = rowColours,
        modifier = Modifier.toggleable(value = lock.on, enabled = enabled, role = Role.Switch) { on ->
            if (able) {
                authenticator.authenticate(confirmTitle) { recognised -> if (recognised) viewModel.setAppLock(on) }
            } else {
                viewModel.setAppLock(on)
            }
        },
    )
    if (lock.on) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.lock_after)) },
            supportingContent = { Text(relockTimeName(lock.relockAfter)) },
            colors = rowColours,
            modifier = Modifier.clickable { choosingTime = true },
        )
    }
    if (choosingTime && lock.on) {
        RelockTimeDialog(
            chosen = lock.relockAfter,
            onChoose = { delay ->
                viewModel.setRelockAfter(delay)
                choosingTime = false
            },
            onDismiss = { choosingTime = false },
        )
    }
    HorizontalDivider(Modifier.padding(vertical = Spacing.s))
}

@Composable
private fun RelockTimeDialog(chosen: RelockDelay, onChoose: (RelockDelay) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lock_after)) },
        text = {
            Column(Modifier.selectableGroup()) {
                RelockDelay.entries.forEach { delay ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = delay == chosen, role = Role.RadioButton) { onChoose(delay) }
                            .padding(vertical = Spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = delay == chosen, onClick = null)
                        Text(relockTimeName(delay), modifier = Modifier.padding(start = Spacing.l))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun relockTimeName(delay: RelockDelay): String = stringResource(
    when (delay) {
        RelockDelay.IMMEDIATELY -> R.string.relock_immediately
        RelockDelay.SECONDS_30 -> R.string.relock_30_seconds
        RelockDelay.MINUTE_1 -> R.string.relock_1_minute
        RelockDelay.MINUTES_5 -> R.string.relock_5_minutes
    },
)

/**
 * The backup to the user's Google account (#24): its switch, what it keeps and where, and while it is on what it needs
 * from the phone (an app can't see whether the phone's own backup is on) and whether some photos don't fit. Nothing shows
 * until the setting has been read.
 */
@Composable
private fun GoogleBackupRow(viewModel: SettingsViewModel, rowColours: ListItemColors) {
    val backup = viewModel.cloudBackup.collectAsState().value ?: return
    ListItem(
        headlineContent = { Text(stringResource(R.string.google_backup)) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(stringResource(R.string.google_backup_note))
                if (backup.on) Text(stringResource(R.string.google_backup_phone))
                if (backup.photosLeftOut) Text(stringResource(R.string.google_backup_photos_left_out))
            }
        },
        trailingContent = { Switch(checked = backup.on, onCheckedChange = null) },
        colors = rowColours,
        modifier = Modifier.toggleable(value = backup.on, role = Role.Switch, onValueChange = viewModel::setCloudBackup),
    )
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
