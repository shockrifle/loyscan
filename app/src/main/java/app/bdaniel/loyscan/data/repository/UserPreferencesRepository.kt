package app.bdaniel.loyscan.data.repository

import app.bdaniel.loyscan.domain.CardSort
import app.bdaniel.loyscan.domain.CloudBackup
import app.bdaniel.loyscan.domain.RelockDelay
import kotlinx.coroutines.flow.Flow

/** The user's choices that outlive the process (#7). */
interface UserPreferencesRepository {

    /** How the card list is sorted; [CardSort.NAME] until the user chooses. */
    val cardSort: Flow<CardSort>

    suspend fun setCardSort(sort: CardSort)

    /** Whether LoyScan asks for the phone's lock before showing the app (#20); off until the user turns it on. */
    val appLock: Flow<Boolean>

    suspend fun setAppLock(on: Boolean)

    /** How long LoyScan may be away before the app lock asks again (#20); [RelockDelay.SECONDS_30] until chosen. */
    val relockAfter: Flow<RelockDelay>

    suspend fun setRelockAfter(delay: RelockDelay)

    /** Whether LoyScan's data goes into the backup to the user's Google account (#24); never on until the user turns it on. */
    val cloudBackup: Flow<CloudBackup>

    /** Turning it off when it was never on leaves it [CloudBackup.NEVER_ON]: there is no copy to overwrite. */
    suspend fun setCloudBackup(on: Boolean)
}
