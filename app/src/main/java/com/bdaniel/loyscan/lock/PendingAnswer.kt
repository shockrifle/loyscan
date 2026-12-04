package com.bdaniel.loyscan.lock

import androidx.lifecycle.ViewModel

/**
 * The answer the open prompt owes its caller (#20), a ViewModel of the activity so it outlives a rotation while the
 * prompt is open: the recreated activity's [BiometricAuthenticator] delivers to the caller the old one was given.
 * Delivered once; an answer nobody waits for goes nowhere.
 */
class PendingAnswer : ViewModel() {

    var onResult: ((Boolean) -> Unit)? = null

    fun deliver(recognised: Boolean) {
        val waiting = onResult ?: return
        onResult = null
        waiting(recognised)
    }
}
