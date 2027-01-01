package app.bdaniel.loyscan.data.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import app.bdaniel.loyscan.data.local.db.CardPhotoSweepCallback
import app.bdaniel.loyscan.data.repository.DataStoreUserPreferencesRepository
import app.bdaniel.loyscan.di.CardPhotosModule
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
 * documented to leave it out of a backup up to Android 15, and from 16 on that is up to the backup service (#367).
 */
class LoyScanBackupAgent : BackupAgent() {

    private val restoredDatabase by lazy { RestoredDatabase.of(this) }

    override fun onFullBackup(data: FullBackupDataOutput) {
        // LoyScan may not have been opened since a restore: its cards are the ones to back up (#367).
        restoredDatabase.takeOver()
        restoredDatabase.deleteUnfinished()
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

    /**
     * Restores a file. The database's go beside the one in use, which LoyScan opens instead from its next start on
     * ([RestoredDatabase]): a widget can have LoyScan running, and its database open, during a restore (#367). A picture
     * counts as new, or the sweep of a database that doesn't name it yet would delete it ([CardPhotoSweepCallback]);
     * Android itself dates every restored file to January 1970, since it takes [mtime]'s seconds for milliseconds.
     */
    override fun onRestoreFile(data: ParcelFileDescriptor, size: Long, destination: File, type: Int, mode: Long, mtime: Long) {
        val isDatabase = destination.name.startsWith(DatabaseModule.DATABASE_NAME)
        val isPicture = destination.parentFile?.name == CardPhotosModule.PHOTO_DIRECTORY
        super.onRestoreFile(
            data, size, if (isDatabase) restoredDatabase.fileFor(destination.name, size) else destination,
            type, mode, if (isPicture) System.currentTimeMillis() else mtime,
        )
    }

    /** Called once everything has arrived, and not for a restore that broke off. Android ends the process after it. */
    override fun onRestoreFinished() {
        restoredDatabase.finish()
        super.onRestoreFinished()
    }

    // Key/value backup, which Android doesn't use here: the manifest says fullBackupOnly.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}
