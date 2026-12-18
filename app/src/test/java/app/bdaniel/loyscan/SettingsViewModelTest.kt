package app.bdaniel.loyscan

import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bdaniel.loyscan.data.backup.ImportResult
import app.bdaniel.loyscan.domain.CloudBackup
import app.bdaniel.loyscan.domain.RelockDelay
import app.bdaniel.loyscan.testing.FakeBackup
import app.bdaniel.loyscan.testing.FakeCloudBackupSpace
import app.bdaniel.loyscan.testing.FakeDocuments
import app.bdaniel.loyscan.testing.FakeUserPreferencesRepository
import app.bdaniel.loyscan.testing.MainDispatcherRule
import app.bdaniel.loyscan.testing.keep
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Backup and restore on the Settings screen (#19): the picked document, the backup, and what the screen is told. */
@RunWith(AndroidJUnit4::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val backup = FakeBackup()
    private val documents = FakeDocuments()
    private val clock = Clock.fixed(Instant.parse("2026-12-03T22:30:00Z"), ZoneOffset.UTC)
    private val preferences = FakeUserPreferencesRepository()
    private val space = FakeCloudBackupSpace()
    private val viewModel by lazy { SettingsViewModel(backup, documents, clock, preferences, space) }

    @Test
    fun theExportFile_isNamedForToday() {
        assertThat(viewModel.exportFileName).isEqualTo("loyscan-backup-2026-12-03.zip")
    }

    @Test
    fun theExportFile_isNamedForTheDayWhereThePhoneIs() { // 23:30 UTC is already the next day in Budapest
        val lateEvening = Clock.fixed(Instant.parse("2026-12-03T23:30:00Z"), java.time.ZoneId.of("Europe/Budapest"))
        val inBudapest = SettingsViewModel(backup, documents, lateEvening, preferences, space)

        assertThat(inBudapest.exportFileName).isEqualTo("loyscan-backup-2026-12-04.zip")
    }

    @Test
    fun export_writesTheArchiveToThePickedDocument_andSaysSo() = runTest {
        viewModel.export(DOCUMENT)

        assertThat(viewModel.state.first { it != BackupState.Exporting }).isEqualTo(BackupState.Exported)
        assertThat(documents.contents[DOCUMENT]).isEqualTo("ARCHIVE".toByteArray())
    }

    @Test
    fun import_readsThePickedDocument_andReportsAddedAndAlreadyHere() = runTest {
        documents.contents[DOCUMENT] = "SOME ARCHIVE".toByteArray()
        backup.importResult = ImportResult.Imported(added = 2, alreadyHere = 1)

        viewModel.import(DOCUMENT)

        assertThat(viewModel.state.first { it != BackupState.Importing }).isEqualTo(BackupState.Imported(added = 2, alreadyHere = 1))
        assertThat(backup.imported.single()).isEqualTo("SOME ARCHIVE".toByteArray())
    }

    @Test
    fun aNewerArchive_orAFileThatIsntOne_isSaidSo() = runTest {
        documents.contents[DOCUMENT] = byteArrayOf(1)
        backup.importResult = ImportResult.NewerVersion
        viewModel.import(DOCUMENT)
        assertThat(viewModel.state.first { it != BackupState.Importing }).isEqualTo(BackupState.NewerVersion)

        backup.importResult = ImportResult.NotAnArchive
        viewModel.import(DOCUMENT)
        assertThat(viewModel.state.first { it != BackupState.Importing && it != BackupState.NewerVersion }).isEqualTo(BackupState.NotAnArchive)
    }

    @Test
    fun aCancelledPicker_changesNothing() = runTest {
        viewModel.export(null)
        viewModel.import(null)

        assertThat(viewModel.state.value).isEqualTo(BackupState.Idle)
        assertThat(backup.exports).isEqualTo(0)
    }

    @Test
    fun aDocumentThatCantBeWritten_isAnExportFailure() = runTest {
        documents.failure = IOException("provider refused")

        viewModel.export(DOCUMENT)

        assertThat(viewModel.state.first { it != BackupState.Exporting }).isEqualTo(BackupState.ExportFailed)
    }

    @Test
    fun aDocumentThatCantBeRead_isAnImportFailure() = runTest {
        documents.failure = IOException("provider refused")

        viewModel.import(DOCUMENT)

        assertThat(viewModel.state.first { it != BackupState.Importing }).isEqualTo(BackupState.ImportFailed)
    }

    @Test
    fun aBackupThatThrowsSomethingElse_isAFailure_notACrash() = runTest { // plan critic: not only an IOException
        documents.contents[DOCUMENT] = byteArrayOf(1)
        backup.failure = SQLiteException("disk I/O error")

        viewModel.import(DOCUMENT)
        assertThat(viewModel.state.first { it != BackupState.Importing }).isEqualTo(BackupState.ImportFailed)

        viewModel.export(DOCUMENT)
        assertThat(viewModel.state.first { it != BackupState.Exporting && it != BackupState.ImportFailed }).isEqualTo(BackupState.ExportFailed)
    }

    @Test
    fun anotherActionWhileOneRuns_isIgnored() = runTest {
        val gate = CompletableDeferred<Unit>()
        backup.gate = gate
        documents.contents[DOCUMENT] = byteArrayOf(1)
        viewModel.export(DOCUMENT)
        viewModel.state.first { it == BackupState.Exporting }

        viewModel.export(DOCUMENT)
        viewModel.import(DOCUMENT)
        gate.complete(Unit)

        assertThat(viewModel.state.first { it != BackupState.Exporting }).isEqualTo(BackupState.Exported)
        assertThat(backup.exports).isEqualTo(1)
        assertThat(backup.imported).isEmpty()
    }

    @Test
    fun anExportStillRunningWhenSettingsCloses_finishesTheDocument() = runTest { // never a half-written backup
        val gate = CompletableDeferred<Unit>()
        backup.gate = gate
        val closed = CompletableDeferred<Unit>().also { documents.closed[DOCUMENT] = it }
        val store = ViewModelStore()
        val viewModel = store.keep { SettingsViewModel(backup, documents, clock, preferences, space) }
        viewModel.export(DOCUMENT)
        viewModel.state.first { it == BackupState.Exporting }

        store.clear()
        gate.complete(Unit)

        closed.await()
        assertThat(documents.contents[DOCUMENT]).isEqualTo("ARCHIVE".toByteArray())
    }

    @Test
    fun googleBackup_isOffUntilTurnedOn() {
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = false, photosLeftOut = false))
    }

    @Test
    fun turningGoogleBackupOnAndOff_isStored() {
        viewModel.setCloudBackup(true)
        assertThat(preferences.cloudBackup.value).isEqualTo(CloudBackup.ON)
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = true, photosLeftOut = false))

        viewModel.setCloudBackup(false)
        assertThat(preferences.cloudBackup.value).isEqualTo(CloudBackup.TURNED_OFF)
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = false, photosLeftOut = false))
    }

    @Test
    fun aGoogleBackupSettingThatFailsToSave_staysAsItWas() {
        preferences.setFailure = IOException("disk full")

        viewModel.setCloudBackup(true)

        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = false, photosLeftOut = false))
    }

    @Test
    fun photosThatDontFit_areSaid_onlyWhileGoogleBackupIsOn() {
        space.leftOut = 3
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = false, photosLeftOut = false))

        viewModel.setCloudBackup(true)

        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = true, photosLeftOut = true))
    }

    @Test
    fun anImportThatFillsTheBackup_isSaidAtOnce() = runTest {
        preferences.cloudBackup.value = CloudBackup.ON
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = true, photosLeftOut = false))
        documents.contents[DOCUMENT] = byteArrayOf(1)
        backup.importResult = ImportResult.Imported(added = 30, alreadyHere = 0)
        space.leftOut = 5

        viewModel.import(DOCUMENT)

        assertThat(viewModel.cloudBackup.first { it?.photosLeftOut == true }?.on).isTrue()
    }

    @Test
    fun whileThePhotosAreCountedAgain_theLastAnswerStays() = runTest { // else the note would blink off after an import
        preferences.cloudBackup.value = CloudBackup.ON
        space.leftOut = 1
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = true, photosLeftOut = true))
        documents.contents[DOCUMENT] = byteArrayOf(1)
        backup.importResult = ImportResult.Imported(added = 1, alreadyHere = 0)
        val gate = CompletableDeferred<Unit>().also { space.gate = it }

        viewModel.import(DOCUMENT)
        viewModel.state.first { it is BackupState.Imported }
        assertThat(viewModel.cloudBackup.value).isEqualTo(CloudBackupSetting(on = true, photosLeftOut = true))

        space.leftOut = 0
        gate.complete(Unit)
        assertThat(viewModel.cloudBackup.first { it?.photosLeftOut == false }?.on).isTrue()
    }

    @Test
    fun theAppLockSetting_isTheStoredOne() {
        preferences.appLock.value = true
        preferences.relockAfter.value = RelockDelay.MINUTE_1

        assertThat(viewModel.appLock.value).isEqualTo(AppLockSetting(on = true, relockAfter = RelockDelay.MINUTE_1))
    }

    @Test
    fun turningTheAppLockOnAndOff_isStored() {
        viewModel.setAppLock(true)
        assertThat(preferences.appLock.value).isTrue()

        viewModel.setAppLock(false)
        assertThat(preferences.appLock.value).isFalse()
    }

    @Test
    fun aChosenRelockTime_isStored() {
        viewModel.setRelockAfter(RelockDelay.IMMEDIATELY)

        assertThat(preferences.relockAfter.value).isEqualTo(RelockDelay.IMMEDIATELY)
        assertThat(viewModel.appLock.value?.relockAfter).isEqualTo(RelockDelay.IMMEDIATELY)
    }

    @Test
    fun anAppLockSettingThatFailsToSave_staysAsItWas() {
        preferences.setFailure = IOException("disk full")

        viewModel.setAppLock(true)
        viewModel.setRelockAfter(RelockDelay.MINUTES_5)

        assertThat(viewModel.appLock.value).isEqualTo(AppLockSetting(on = false, relockAfter = RelockDelay.SECONDS_30))
    }

    private companion object {
        val DOCUMENT: Uri = Uri.parse("content://documents.test/document/1")
    }
}
