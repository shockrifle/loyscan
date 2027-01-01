package app.bdaniel.loyscan.di

import android.content.Context
import androidx.room.Room
import app.bdaniel.loyscan.data.backup.RestoredDatabase
import app.bdaniel.loyscan.data.local.db.AppDatabase
import app.bdaniel.loyscan.data.local.db.CardPhotoSweepCallback
import app.bdaniel.loyscan.data.local.db.CatalogueDatabaseCallback
import app.bdaniel.loyscan.data.photos.FileCardPhotos
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    const val DATABASE_NAME = "loyscan.db"

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context, photos: FileCardPhotos): AppDatabase {
        RestoredDatabase.of(context).takeOver() // before anything opens the database (#367)
        return Room.databaseBuilder(
                context,
                AppDatabase::class.java, DATABASE_NAME
        )
                // No destructive fallback: a missing migration must crash, not delete the user's cards (#12).
                .addMigrations(*AppDatabase.MIGRATIONS)
                .addCallback(CatalogueDatabaseCallback.fromAssets(context))
                .addCallback(CardPhotoSweepCallback(photos))
                .build()
    }

    @Provides
    fun provideStoreDao(appDatabase: AppDatabase) = appDatabase.storeDao()

    @Provides
    fun provideLoyaltyCardDao(appDatabase: AppDatabase) = appDatabase.loyaltyCardDao()
}