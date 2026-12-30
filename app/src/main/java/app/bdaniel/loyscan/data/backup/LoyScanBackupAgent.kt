package app.bdaniel.loyscan.data.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import app.bdaniel.loyscan.data.repository.DataStoreUserPreferencesRepository
import app.bdaniel.loyscan.di.CloudBackupModule
import app.bdaniel.loyscan.di.DatabaseModule
import app.bdaniel.loyscan.di.PreferencesModule
import app.bdaniel.loyscan.domain.CloudBackup
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Decides what Android's backup takes (#24). A transfer to a new phone gets everything, as the rules files say. The
 * user's Google account gets the files [CloudBackupFiles] chooses, only while the user has the backup turned on; after
 * they turn it off, the next backup is one small file, which takes the place of the copy already there.
 *
 * The rules files let the cloud have the database and the files, since a restore checks them: this agent is what keeps
 * the cards from going there unasked. It injects nothing, because it can't count on the app's `Application`: Android is
 * documented to leave it out of a backup up to Android 15, and the manifest asks Android 16+ for the same (#319).
 */
class LoyScanBackupAgent : BackupAgent() {

    override fun onFullBackup(data: FullBackupDataOutput) {
        if (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0) {
            super.onFullBackup(data)
            return
        }
        val settings = PreferencesModule.userPreferencesFile(this)
        when (runBlocking { DataStoreUserPreferencesRepository.readCloudBackup(settings) }) {
            CloudBackup.NEVER_ON -> Unit
            CloudBackup.ON -> CloudBackupModule.cloudBackupFiles(this).plan(data.quota).files.forEach { fullBackupFile(it, data) }
            CloudBackup.TURNED_OFF -> replaceTheCopy(data)
        }
    }

    /** Android keeps only the last backup, but skips an empty one: something has to go for the cards there to be gone. */
    private fun replaceTheCopy(data: FullBackupDataOutput) {
        val file = File(filesDir, "google_backup_off.txt")
        try {
            file.writeText("Google backup is turned off in LoyScan, so this backup holds no cards.\n")
            fullBackupFile(file, data)
        } finally {
            file.delete()
        }
    }

    private var oldDatabaseDeleted = false

    /**
     * Restores a file, the database's into an empty folder. Android doesn't clear an app with an agent of its own first, so
     * a database already there would leave its write-ahead file beside the restored one, which SQLite applies to it: the
     * cards could be gone (#319). A process that still has the old database open keeps the deleted files until it ends.
     */
    override fun onRestoreFile(data: ParcelFileDescriptor, size: Long, destination: File, type: Int, mode: Long, mtime: Long) {
        if (!oldDatabaseDeleted && destination.name.startsWith(DatabaseModule.DATABASE_NAME)) {
            deleteDatabase(DatabaseModule.DATABASE_NAME)
            oldDatabaseDeleted = true // once: the restored files come one by one, in any order
        }
        super.onRestoreFile(data, size, destination, type, mode, mtime)
    }

    // Key/value backup, which Android doesn't use here: the manifest says fullBackupOnly.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}
