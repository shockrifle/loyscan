package app.bdaniel.loyscan.di

import android.content.Context
import app.bdaniel.loyscan.data.backup.CloudBackupFiles
import app.bdaniel.loyscan.data.backup.CloudBackupSpace
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The files of the Google backup (#24), for Settings and for the backup agent, which runs without Hilt. */
@Module
@InstallIn(SingletonComponent::class)
object CloudBackupModule {

    @Provides
    fun provideCloudBackupSpace(@ApplicationContext context: Context): CloudBackupSpace = CloudBackupSpace {
        withContext(Dispatchers.IO) { cloudBackupFiles(context).plan().photosLeftOut }
    }

    fun cloudBackupFiles(context: Context) = CloudBackupFiles(
        database = context.getDatabasePath(DatabaseModule.DATABASE_NAME),
        preferences = PreferencesModule.userPreferencesFile(context),
        photoDirectory = File(context.filesDir, CardPhotosModule.PHOTO_DIRECTORY),
    )
}
