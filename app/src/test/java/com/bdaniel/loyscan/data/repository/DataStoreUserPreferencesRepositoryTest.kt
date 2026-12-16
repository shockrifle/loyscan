package com.bdaniel.loyscan.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bdaniel.loyscan.domain.CardSort
import com.bdaniel.loyscan.domain.CloudBackup
import com.bdaniel.loyscan.domain.RelockDelay
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * The real DataStore on a file, as the app has it. Plain JVM: DataStore's preferences store needs no Android.
 * Each test writes a file at most once: on a Windows host, DataStore can't replace an existing file.
 */
class DataStoreUserPreferencesRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file: File by lazy { File(folder.root, "user_preferences.preferences_pb") }
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = runBlocking { scopes.forEach { it.coroutineContext.job.cancelAndJoin() } }

    private fun open(): DataStoreUserPreferencesRepository {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        return DataStoreUserPreferencesRepository(DataStoreUserPreferencesRepository.createDataStore(scope) { file })
    }

    @Test
    fun withNothingStored_cardsAreSortedByName() = runBlocking {
        assertThat(open().cardSort.first()).isEqualTo(CardSort.NAME)
    }

    @Test
    fun aChosenSort_isReadBack() = runBlocking {
        val repository = open()

        repository.setCardSort(CardSort.MOST_USED)

        assertThat(repository.cardSort.first()).isEqualTo(CardSort.MOST_USED)
    }

    @Test
    fun aChosenSort_survivesARestart() = runBlocking {
        open().setCardSort(CardSort.RECENTLY_USED)
        // The process ends: its store closes. A second store on the same file while the first is open would throw.
        scopes.removeFirst().coroutineContext.job.cancelAndJoin()

        assertThat(open().cardSort.first()).isEqualTo(CardSort.RECENTLY_USED)
    }

    @Test
    fun anUnknownStoredSort_fallsBackToName() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        val dataStore = DataStoreUserPreferencesRepository.createDataStore(scope) { file }
        // E.g. a sort a later version added, after a downgrade.
        dataStore.edit { it[stringPreferencesKey("card_sort")] = "BY_COLOUR" }

        assertThat(DataStoreUserPreferencesRepository(dataStore).cardSort.first()).isEqualTo(CardSort.NAME)
    }

    @Test
    fun aCorruptFile_readsAsTheDefaults() = runBlocking {
        // Replacing the corrupt file is a second write of it, so this runs on CI (Linux) and is skipped on Windows.
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        file.writeText("not a preferences file")

        assertThat(open().cardSort.first()).isEqualTo(CardSort.NAME)
    }

    @Test
    fun aReadError_readsAsTheDefaults() = runBlocking {
        val repository = DataStoreUserPreferencesRepository(FailingDataStore(IOException("disk read failed")))

        assertThat(repository.cardSort.first()).isEqualTo(CardSort.NAME)
    }

    @Test
    fun anErrorThatIsNotAReadError_isNotHidden() {
        val repository = DataStoreUserPreferencesRepository(FailingDataStore(IllegalStateException("a bug")))

        assertThrows(IllegalStateException::class.java) { runBlocking { repository.cardSort.first() } }
    }

    @Test
    fun withNothingStored_theAppLockIsOff_andRelocksAfter30Seconds() = runBlocking {
        val repository = open()

        assertThat(repository.appLock.first()).isFalse()
        assertThat(repository.relockAfter.first()).isEqualTo(RelockDelay.SECONDS_30)
    }

    @Test
    fun aTurnedOnAppLock_survivesARestart() = runBlocking {
        open().setAppLock(true)
        scopes.removeFirst().coroutineContext.job.cancelAndJoin()

        assertThat(open().appLock.first()).isTrue()
    }

    @Test
    fun aChosenDelay_survivesARestart() = runBlocking {
        open().setRelockAfter(RelockDelay.MINUTES_5)
        scopes.removeFirst().coroutineContext.job.cancelAndJoin()

        assertThat(open().relockAfter.first()).isEqualTo(RelockDelay.MINUTES_5)
    }

    @Test
    fun anUnknownStoredDelay_fallsBackTo30Seconds() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        val dataStore = DataStoreUserPreferencesRepository.createDataStore(scope) { file }
        dataStore.edit { it[stringPreferencesKey("relock_after")] = "MINUTES_15" }

        assertThat(DataStoreUserPreferencesRepository(dataStore).relockAfter.first()).isEqualTo(RelockDelay.SECONDS_30)
    }

    @Test
    fun aReadError_readsTheAppLockAsOff() = runBlocking {
        val repository = DataStoreUserPreferencesRepository(FailingDataStore(IOException("disk read failed")))

        assertThat(repository.appLock.first()).isFalse()
        assertThat(repository.relockAfter.first()).isEqualTo(RelockDelay.SECONDS_30)
    }

    @Test
    fun withNothingStored_cloudBackupWasNeverOn() = runBlocking {
        assertThat(open().cloudBackup.first()).isEqualTo(CloudBackup.NEVER_ON)
    }

    @Test
    fun aTurnedOnCloudBackup_survivesARestart() = runBlocking {
        open().setCloudBackup(true)
        scopes.removeFirst().coroutineContext.job.cancelAndJoin()

        assertThat(open().cloudBackup.first()).isEqualTo(CloudBackup.ON)
    }

    @Test
    fun aStoredOff_readsAsTurnedOff_notAsNeverOn() = runBlocking { // what turning it off after it was on stores
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }
        val dataStore = DataStoreUserPreferencesRepository.createDataStore(scope) { file }
        dataStore.edit { it[booleanPreferencesKey("cloud_backup")] = false }

        assertThat(DataStoreUserPreferencesRepository(dataStore).cloudBackup.first()).isEqualTo(CloudBackup.TURNED_OFF)
    }

    @Test
    fun turningCloudBackupOff_afterItWasOn_isTurnedOff() = runBlocking {
        // Two writes of one file: runs on CI (Linux), skipped on Windows.
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        val repository = open()
        repository.setCloudBackup(true)

        repository.setCloudBackup(false)

        assertThat(repository.cloudBackup.first()).isEqualTo(CloudBackup.TURNED_OFF)
    }

    @Test
    fun turningCloudBackupOff_whenItWasNeverOn_leavesItNeverOn() = runBlocking {
        val repository = open()

        repository.setCloudBackup(false)

        assertThat(repository.cloudBackup.first()).isEqualTo(CloudBackup.NEVER_ON)
    }

    /** A store whose reads and writes fail with [error], as a disk error makes DataStore's. */
    private class FailingDataStore(private val error: Throwable) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw error }
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = throw error
    }
}
