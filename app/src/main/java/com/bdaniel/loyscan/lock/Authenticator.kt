package com.bdaniel.loyscan.lock

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The phone's own check that the user is its owner (#20): a fingerprint or face, or the screen lock's PIN, pattern or
 * password. The app lock and the Settings switch ask it; tests pass a fake, as the real prompt needs a real phone.
 */
interface Authenticator {

    /** Whether the phone has anything to authenticate with now: a screen lock or an enrolled biometric. */
    fun canAuthenticate(): Boolean

    /**
     * Opens the phone's prompt under [title]; [onResult] gets `true` once the user is recognised, `false` if they cancel
     * or it gives up. A failed attempt (an unknown finger) leaves the prompt open. [onResult] outlives a rotation of the
     * activity, so it must not hold the activity or a composable: pass a ViewModel's method.
     */
    fun authenticate(title: String, onResult: (Boolean) -> Unit)
}

/** What the prompt accepts: a weak-class biometric or the screen lock, the same on every Android LoyScan runs on. */
internal const val ALLOWED_AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/**
 * Whether a `BiometricManager.canAuthenticate` [status] lets the lock ask. Only a success does: any other (nothing set
 * up, no hardware, hardware busy, unknown) means the lock can't work now, and LoyScan opens unlocked rather than
 * shutting the user out of their cards (wiki/decisions/2026-12-04-app-lock.md).
 */
internal fun canAuthenticate(status: Int): Boolean = status == BiometricManager.BIOMETRIC_SUCCESS

/** The prompt under [title]. With the screen lock allowed, it has no Cancel button of its own: Back cancels it. */
internal fun promptInfo(title: String): BiometricPrompt.PromptInfo = BiometricPrompt.PromptInfo.Builder()
    .setTitle(title)
    .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
    .build()

/** The activity's [Authenticator], for a screen that asks it (Settings' app lock switch, #20). */
val LocalAuthenticator = staticCompositionLocalOf<Authenticator> { error("No Authenticator: MainActivity provides it") }
