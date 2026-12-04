package com.bdaniel.loyscan.lock

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/**
 * The phone's biometric prompt (#20), AndroidX Biometric's [BiometricPrompt] over [activity]. Built while the activity
 * is created, as the library asks, so a prompt open across a rotation answers the recreated activity's instance; the
 * caller's `onResult` waits in a ViewModel of the activity to outlive it. Only a real phone runs this: tests use a fake
 * [Authenticator], and Kover leaves this class out (wiki/decisions/2026-12-04-app-lock.md). What it asks for and how it
 * reads the phone's answer are [promptInfo] and [canAuthenticate], tested on their own.
 */
class BiometricAuthenticator(private val activity: FragmentActivity) : Authenticator {

    private val pending = ViewModelProvider(activity)[PendingResult::class.java]

    private val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = pending.deliver(true)

            // Cancelled, timed out or locked out. A failed attempt calls onAuthenticationFailed, and the prompt stays.
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = pending.deliver(false)
        },
    )

    override fun canAuthenticate(): Boolean =
        canAuthenticate(BiometricManager.from(activity).canAuthenticate(ALLOWED_AUTHENTICATORS))

    override fun authenticate(title: String, onResult: (Boolean) -> Unit) {
        pending.onResult = onResult
        prompt.authenticate(promptInfo(title))
    }

    /** The answer the open prompt owes, kept across a rotation; delivered once. */
    class PendingResult : ViewModel() {
        var onResult: ((Boolean) -> Unit)? = null

        fun deliver(recognised: Boolean) {
            val waiting = onResult ?: return
            onResult = null
            waiting(recognised)
        }
    }
}
