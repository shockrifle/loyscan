package com.bdaniel.loyscan.data.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import com.bdaniel.loyscan.data.repository.DataStoreUserPreferencesRepository
import com.bdaniel.loyscan.di.CardPhotosModule
import com.bdaniel.loyscan.di.DatabaseModule
import com.bdaniel.loyscan.di.PreferencesModule
import com.bdaniel.loyscan.domain.CloudBackup
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Decides what Android's backup takes (#24). A transfer to a new phone gets everything, as the rules files say. The
 * user's Google account gets the files [CloudBackupFiles] chooses, only while the user has the backup turned on; after
 * they turn it off, the next backup is one small file, which takes the place of the copy already there.
 *
 * The rules files let the cloud have the database and the files, since a restore checks them: this agent is what keeps
 * the cards from going there unasked. Android runs it without the app's `Application`, so nothing is injected.
 */
class LoyScanBackupAgent : BackupAgent() {

    override fun onFullBackup(data: FullBackupDataOutput) {
        if (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER != 0) {
            super.onFullBackup(data)
            return
        }
        val preferences = PreferencesModule.userPreferencesFile(this)
        when (runBlocking { DataStoreUserPreferencesRepository.readCloudBackup(preferences) }) {
            CloudBackup.NEVER_ON -> Unit
            CloudBackup.ON -> {
                val photos = File(filesDir, CardPhotosModule.PHOTO_DIRECTORY)
                CloudBackupFiles(getDatabasePath(DatabaseModule.DATABASE_NAME), preferences, photos).plan(data.quota)
                    .files.forEach { fullBackupFile(it, data) }
            }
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

    // Key/value backup, which Android doesn't use here: the manifest says fullBackupOnly.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}
