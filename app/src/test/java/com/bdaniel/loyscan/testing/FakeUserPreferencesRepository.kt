package com.bdaniel.loyscan.testing

import com.bdaniel.loyscan.data.repository.UserPreferencesRepository
import com.bdaniel.loyscan.domain.CardSort
import com.bdaniel.loyscan.domain.RelockDelay
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [UserPreferencesRepository]. Set [cardSort], [appLock] or [relockAfter] to drive what observers see. */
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
}
