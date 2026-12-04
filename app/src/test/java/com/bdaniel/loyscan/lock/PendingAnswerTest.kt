package com.bdaniel.loyscan.lock

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The answer an open prompt owes its caller (#20): delivered once, and nowhere when nobody waits. */
class PendingAnswerTest {

    private val answers = mutableListOf<Boolean>()
    private val pending = PendingAnswer()

    @Test
    fun theAnswer_reachesTheWaitingCaller() {
        pending.onResult = { answers += it }

        pending.deliver(true)

        assertThat(answers).containsExactly(true)
    }

    @Test
    fun aCancel_isDeliveredAsFalse() {
        pending.onResult = { answers += it }

        pending.deliver(false)

        assertThat(answers).containsExactly(false)
    }

    @Test
    fun anAnswer_isDeliveredOnce() {
        pending.onResult = { answers += it }

        pending.deliver(true)
        pending.deliver(true)

        assertThat(answers).containsExactly(true)
    }

    @Test
    fun anAnswerNobodyWaitsFor_goesNowhere_andDoesNotReachALaterCaller() {
        pending.deliver(true)
        pending.onResult = { answers += it }

        assertThat(answers).isEmpty()
    }
}
