package app.bdaniel.loyscan.testing

import app.bdaniel.loyscan.data.repository.UserPreferencesRepository
import app.bdaniel.loyscan.domain.CardSort
import app.bdaniel.loyscan.domain.CloudBackup
import app.bdaniel.loyscan.domain.RelockDelay
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [UserPreferencesRepository]. Set [cardSort], [appLock], [relockAfter] or [cloudBackup] to drive what observers see. */
class FakeUserPreferencesRepository(cardSort: CardSort = CardSort.NAME) : UserPreferencesRepository {

    override val cardSort = MutableStateFlow(cardSort)

    /** When set, [setCardSort] throws it instead of saving, as DataStore does on a failed write. */
    var setFailure: Exception? = null

    override suspend fun setCardSort(sort: CardSort) {
        setFailure?.let { throw it }
        cardSort.value = sort
    }

    override val appLock = MutableStateFlow(false)

    override suspend fun setAppLock(on: Boolean) {
        setFailure?.let { throw it }
        appLock.value = on
    }

    override val relockAfter = MutableStateFlow(RelockDelay.SECONDS_30)

    override suspend fun setRelockAfter(delay: RelockDelay) {
        setFailure?.let { throw it }
        relockAfter.value = delay
    }

    override val cloudBackup = MutableStateFlow(CloudBackup.NEVER_ON)

    override suspend fun setCloudBackup(on: Boolean) {
        setFailure?.let { throw it }
        cloudBackup.value = when {
            on -> CloudBackup.ON
            cloudBackup.value == CloudBackup.NEVER_ON -> CloudBackup.NEVER_ON
            else -> CloudBackup.TURNED_OFF
        }
    }
}
