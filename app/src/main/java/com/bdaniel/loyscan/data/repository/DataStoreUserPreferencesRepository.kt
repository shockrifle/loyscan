package com.bdaniel.loyscan.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bdaniel.loyscan.domain.CardSort
import com.bdaniel.loyscan.domain.CloudBackup
import com.bdaniel.loyscan.domain.RelockDelay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import okio.buffer
import okio.source
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Preferences in one DataStore file ([createDataStore]). A value this version doesn't know, a corrupt file and a read
 * error all read as the defaults. A failed write throws.
 */
@Singleton
class DataStoreUserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : UserPreferencesRepository {

    private val preferences: Flow<Preferences> = dataStore.data
        .catch { exception ->
            // A disk read error: the defaults, rather than failing the screen that reads them. Anything else is a bug.
            if (exception !is IOException) throw exception
            Timber.e(exception, "Couldn't read the user preferences; using the defaults")
            emit(emptyPreferences())
        }

    override val cardSort: Flow<CardSort> = preferences
        .map { preferences -> CardSort.entries.firstOrNull { it.name == preferences[CARD_SORT] } ?: CardSort.NAME }
        .distinctUntilChanged()

    override suspend fun setCardSort(sort: CardSort) {
        dataStore.edit { it[CARD_SORT] = sort.name }
    }

    override val appLock: Flow<Boolean> = preferences.map { it[APP_LOCK] ?: false }.distinctUntilChanged()

    override suspend fun setAppLock(on: Boolean) {
        dataStore.edit { it[APP_LOCK] = on }
    }

    override val relockAfter: Flow<RelockDelay> = preferences
        .map { preferences ->
            RelockDelay.entries.firstOrNull { it.name == preferences[RELOCK_AFTER] } ?: RelockDelay.SECONDS_30
        }
        .distinctUntilChanged()

    override suspend fun setRelockAfter(delay: RelockDelay) {
        dataStore.edit { it[RELOCK_AFTER] = delay.name }
    }

    override val cloudBackup: Flow<CloudBackup> = preferences.map(::cloudBackupIn).distinctUntilChanged()

    override suspend fun setCloudBackup(on: Boolean) {
        dataStore.edit { if (on || it[CLOUD_BACKUP] != null) it[CLOUD_BACKUP] = on }
    }

    companion object {
        // Stored by enum name: renaming a CardSort entry resets the users who chose it to the default.
        private val CARD_SORT = stringPreferencesKey("card_sort")
        private val APP_LOCK = booleanPreferencesKey("app_lock")
        private val RELOCK_AFTER = stringPreferencesKey("relock_after")

        // Absent until it is first turned on: false is "was on, now off" (#24).
        private val CLOUD_BACKUP = booleanPreferencesKey("cloud_backup")

        private fun cloudBackupIn(preferences: Preferences): CloudBackup = when (preferences[CLOUD_BACKUP]) {
            null -> CloudBackup.NEVER_ON
            true -> CloudBackup.ON
            false -> CloudBackup.TURNED_OFF
        }

        /**
         * The backup choice in [file], for the backup agent (#24): read without a DataStore, which would throw if the
         * app had the file open in the same process. No file, or one that can't be read, is [CloudBackup.NEVER_ON], so
         * nothing leaves the phone unasked.
         */
        suspend fun readCloudBackup(file: File): CloudBackup = try {
            if (file.isFile) file.source().buffer().use { cloudBackupIn(PreferencesSerializer.readFrom(it)) } else CloudBackup.NEVER_ON
        } catch (e: IOException) { // a CorruptionException too
            Timber.w(e, "Couldn't read whether to back up to Google; not backing up")
            CloudBackup.NEVER_ON
        }

        /** The store as the app opens it: a corrupt file is replaced with empty preferences rather than failing reads. */
        fun createDataStore(scope: CoroutineScope, produceFile: () -> File): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { exception ->
                    Timber.w(exception, "User preferences were corrupt; starting from the defaults")
                    emptyPreferences()
                },
                scope = scope,
                produceFile = produceFile,
            )
    }
}
