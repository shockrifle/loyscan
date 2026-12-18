package app.bdaniel.loyscan

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.bdaniel.loyscan.data.backup.Backup
import app.bdaniel.loyscan.data.backup.CloudBackupSpace
import app.bdaniel.loyscan.data.backup.ImportResult
import app.bdaniel.loyscan.data.device.Documents
import app.bdaniel.loyscan.data.repository.UserPreferencesRepository
import app.bdaniel.loyscan.domain.CloudBackup
import app.bdaniel.loyscan.domain.RelockDelay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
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

/** The app lock's setting as Settings shows it (#20). */
data class AppLockSetting(val on: Boolean, val relockAfter: RelockDelay)

/** The Google backup as Settings shows it (#24); [photosLeftOut]: some photos don't fit in it. */
data class CloudBackupSetting(val on: Boolean, val photosLeftOut: Boolean)

/**
 * Backup and restore on the Settings screen (#19): writes the [Backup] archive to the document the user picked, or
 * imports one, and says how it went. One at a time. And the settings of the app lock (#20) and of the Google
 * backup (#24).
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val backup: Backup,
    private val documents: Documents,
    private val clock: Clock,
    private val preferences: UserPreferencesRepository,
    private val cloudBackupSpace: CloudBackupSpace,
) : ViewModel() {

    /** The app lock's setting (#20); `null` until it has been read. */
    val appLock: StateFlow<AppLockSetting?> = combine(preferences.appLock, preferences.relockAfter, ::AppLockSetting)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Turns the app lock on or off. The screen asks the phone first (only a recognised user changes it), except to turn
     * off a lock the phone can no longer open. A setting that can't be saved stays as it was.
     */
    fun setAppLock(on: Boolean) = save("the app lock") { preferences.setAppLock(on) }

    /** How long LoyScan may be away before the app lock asks again. */
    fun setRelockAfter(delay: RelockDelay) = save("the app lock's time") { preferences.setRelockAfter(delay) }

    private fun save(what: String, write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (exception: IOException) {
                Timber.e(exception, "Couldn't save %s", what)
            }
        }
    }

    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    /** The name the save picker suggests: today's date where the phone is, e.g. `loyscan-backup-2026-12-03.zip`. */
    val exportFileName: String
        get() = "loyscan-backup-${LocalDate.now(clock)}.zip"

    /** The last answer to whether photos are left out of the Google backup: it stays shown while they are counted again. */
    private var photosLeftOut = false

    /**
     * The Google backup's setting (#24); `null` until it has been read. Whether the photos fit is worked out while it is
     * on, and again after an import, which can add many.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val cloudBackup: StateFlow<CloudBackupSetting?> =
        combine(preferences.cloudBackup, _state.map { it is BackupState.Imported }.distinctUntilChanged()) { choice, _ ->
            choice == CloudBackup.ON
        }.transformLatest { on ->
            emit(CloudBackupSetting(on, on && photosLeftOut))
            if (on) {
                photosLeftOut = cloudBackupSpace.photosLeftOut() > 0
                emit(CloudBackupSetting(on = true, photosLeftOut))
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Turns the backup to the user's Google account on or off. A setting that can't be saved stays as it was. */
    fun setCloudBackup(on: Boolean) = save("the Google backup") { preferences.setCloudBackup(on) }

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
