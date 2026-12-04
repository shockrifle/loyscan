package com.bdaniel.loyscan.lock

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the app lock asks the phone for (#20): the status codes and authenticator bits are written out by hand from
 * `androidx.biometric.BiometricManager`'s documented constants, not read from it.
 */
@RunWith(AndroidJUnit4::class)
class AuthenticatorTest {

    @Test
    fun onlyASuccessfulStatus_meansThePhoneCanAuthenticate() {
        assertThat(canAuthenticate(0)).isTrue() // BIOMETRIC_SUCCESS
    }

    @Test
    fun everyOtherStatus_meansItCannot_soTheLockOpensUnlocked() {
        // NONE_ENROLLED, NO_HARDWARE, HW_UNAVAILABLE, SECURITY_UPDATE_REQUIRED, STATUS_UNKNOWN, UNSUPPORTED
        listOf(11, 12, 1, 15, -1, -2).forEach { status ->
            assertWithMessage("status $status").that(canAuthenticate(status)).isFalse()
        }
    }

    @Test
    fun thePrompt_acceptsAWeakBiometricOrTheScreenLock_underTheGivenTitle() {
        val info = promptInfo("Unlock LoyScan")

        // BIOMETRIC_WEAK (0x00FF) | DEVICE_CREDENTIAL (0x8000)
        assertThat(info.allowedAuthenticators).isEqualTo(0x80FF)
        assertThat(info.title.toString()).isEqualTo("Unlock LoyScan")
    }
}
