package com.bdaniel.loyscan

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bdaniel.loyscan.data.backup.Backup
import com.bdaniel.loyscan.data.backup.ImportResult
import com.bdaniel.loyscan.data.device.Documents
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** Where backup and restore are on the Settings screen (#19): what runs, or how the last one ended. */
sealed interface BackupState {
    data object Idle : BackupState
    data object Exporting : BackupState
    data object Importing : BackupState
    data object Exported : BackupState
    data class Imported(val added: Int, val alreadyHere: Int) : BackupState
    data object NewerVersion : BackupState
    data object NotAnArchive : BackupState
    data object ExportFailed : BackupState
    data object ImportFailed : BackupState
}

/**
 * Backup and restore on the Settings screen (#19): writes the [Backup] archive to the document the user picked, or
 * imports one, and says how it went. One at a time.
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val backup: Backup,
    private val documents: Documents,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    /** The name the save picker suggests: today's date where the phone is, e.g. `loyscan-backup-2026-12-03.zip`. */
    val exportFileName: String
        get() = "loyscan-backup-${LocalDate.now(clock)}.zip"

    private val running get() = _state.value == BackupState.Exporting || _state.value == BackupState.Importing

    /**
     * Writes the archive to [document]; `null` (the picker cancelled) does nothing. Once started it runs to the end,
     * even if Settings closes, so the document is never left half-written.
     */
    fun export(document: Uri?) {
        if (document == null || running) return
        _state.value = BackupState.Exporting
        viewModelScope.launch {
            _state.value = try {
                withContext(Dispatchers.IO + NonCancellable) { documents.openOutput(document).use { backup.export(it) } }
                BackupState.Exported
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Couldn't export the cards")
                BackupState.ExportFailed
            }
        }
    }

    /** Imports the archive in [document]; `null` does nothing. Leaving Settings cancels it, which imports nothing. */
    fun import(document: Uri?) {
        if (document == null || running) return
        _state.value = BackupState.Importing
        viewModelScope.launch {
            _state.value = try {
                when (val result = withContext(Dispatchers.IO) { documents.openInput(document).use { backup.import(it) } }) {
                    is ImportResult.Imported -> BackupState.Imported(result.added, result.alreadyHere)
                    ImportResult.NewerVersion -> BackupState.NewerVersion
                    ImportResult.NotAnArchive -> BackupState.NotAnArchive
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Couldn't import the cards")
                BackupState.ImportFailed
            }
        }
    }
}
