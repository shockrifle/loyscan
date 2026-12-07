package com.bdaniel.loyscan.lock

import com.bdaniel.loyscan.data.repository.UserPreferencesRepository
import com.bdaniel.loyscan.domain.RelockDelay
import com.bdaniel.loyscan.testing.FakeElapsedTime
import com.bdaniel.loyscan.testing.FakeUserPreferencesRepository
import com.bdaniel.loyscan.testing.MainDispatcherRule
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import org.junit.Rule
import org.junit.Test
import java.time.Duration

/**
 * When the app lock locks (#20): on a fresh start, and on a return after the chosen time away, never on a rotation;
 * and never when the phone can't authenticate. The activity reports its start and stop; time away is [FakeElapsedTime].
 */
class AppLockViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val preferences = FakeUserPreferencesRepository()
    private val time = FakeElapsedTime()

    private fun lockOn(delay: RelockDelay = RelockDelay.SECONDS_30) {
        preferences.appLock.value = true
        preferences.relockAfter.value = delay
    }

    /** A cold start whose prompt the user answers. */
    private fun unlockedAfterAColdStart(): AppLockViewModel = AppLockViewModel(preferences, time).apply {
        onStarted(canAuthenticate = true)
        onAuthenticated(recognised = true)
    }

    @Test
    fun beforeTheSettingIsRead_nothingIsDecided_soNeitherTheAppNorTheLockShows() {
        val read = CompletableDeferred<Unit>()
        val slow = object : UserPreferencesRepository by preferences {
            override val appLock: Flow<Boolean> = flow {
                read.await()
                emitAll(preferences.appLock)
            }
        }
        lockOn()
        val viewModel = AppLockViewModel(slow, time)
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNDECIDED)

        read.complete(Unit)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun withTheLockOff_aFreshStartIsUnlocked() {
        val viewModel = AppLockViewModel(preferences, time)

        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun withTheLockOn_aFreshStartIsLocked_untilTheUserIsRecognised() {
        lockOn()
        val viewModel = AppLockViewModel(preferences, time)

        viewModel.onStarted(canAuthenticate = true)
        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)

        viewModel.onAuthenticated(recognised = false)
        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)

        viewModel.onAuthenticated(recognised = true)
        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun withTheLockOn_butNothingToAuthenticateWith_aFreshStartIsUnlocked() {
        lockOn()
        val viewModel = AppLockViewModel(preferences, time)

        viewModel.onStarted(canAuthenticate = false)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun thePromptOpensByItself_oncePerLock() {
        lockOn()
        val viewModel = AppLockViewModel(preferences, time)
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.takePrompt()).isTrue()
        viewModel.onAuthenticated(recognised = false) // cancelled
        assertThat(viewModel.takePrompt()).isFalse() // the lock screen waits for Unlock

        viewModel.onAuthenticated(recognised = true)
        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofMinutes(1))
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.takePrompt()).isTrue() // a new lock
    }

    @Test
    fun aReturnSoonerThanTheChosenTime_staysUnlocked_andOneAsLongLocks() {
        lockOn(RelockDelay.SECONDS_30)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofSeconds(29))
        viewModel.onStarted(canAuthenticate = true)
        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)

        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofSeconds(30))
        viewModel.onStarted(canAuthenticate = true)
        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun withImmediately_anyReturnLocks() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onStopped(changingConfigurations = false)
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun aRotation_neverLocks_evenWithImmediately() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onStopped(changingConfigurations = true)
        time.advance(Duration.ofMinutes(10))
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun aRotationLongAfterAnEarlyReturn_isNotTimedFromTheEarlierStop() {
        lockOn(RelockDelay.SECONDS_30)
        val viewModel = unlockedAfterAColdStart()
        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofSeconds(10))
        viewModel.onStarted(canAuthenticate = true)

        time.advance(Duration.ofMinutes(5))
        viewModel.onStopped(changingConfigurations = true)
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun aTripLoyScanStartsItself_isNotTimeAway() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onOwnTripStarting() // e.g. the camera app for a card photo
        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofMinutes(5).minusSeconds(1))
        viewModel.onStarted(canAuthenticate = true)
        viewModel.onResumed()

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun aTripLoyScanStartsItself_of5MinutesOrMore_locks() { // the browser left open, and LoyScan reopened hours later
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onOwnTripStarting()
        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofMinutes(5))
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun aTripLoyScanStartsItself_isAllowedTheChosenTime_whenThatIsLonger() {
        lockOn(RelockDelay.MINUTES_5)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onOwnTripStarting()
        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofMinutes(5).minusSeconds(1))
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun theNextStopAfterAnOwnTripReturned_isTimeAwayAgain() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()
        viewModel.onOwnTripStarting()
        viewModel.onStopped(changingConfigurations = false)
        viewModel.onStarted(canAuthenticate = true)
        viewModel.onResumed()

        viewModel.onStopped(changingConfigurations = false) // Home
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun anOwnTripThatOnlyPaused_doesNotExemptTheNextStop() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()
        viewModel.onOwnTripStarting() // a picker over LoyScan: it pauses, never stops
        viewModel.onResumed()

        viewModel.onStopped(changingConfigurations = false) // Home
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun anOwnTripThatFailedToStart_doesNotExemptTheNextStop() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()
        viewModel.onOwnTripStarting() // e.g. no browser for the logo search
        viewModel.onOwnTripFailed()

        viewModel.onStopped(changingConfigurations = false) // Home
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun aClockThatWentBack_locks() {
        lockOn(RelockDelay.MINUTES_5)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofSeconds(-1))
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.LOCKED)
    }

    @Test
    fun aReturnAfterTheLockWasTurnedOff_staysUnlocked() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()
        preferences.appLock.value = false

        viewModel.onStopped(changingConfigurations = false)
        time.advance(Duration.ofMinutes(10))
        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun aReturnWhenThePhoneCanNoLongerAuthenticate_staysUnlocked() {
        lockOn(RelockDelay.IMMEDIATELY)
        val viewModel = unlockedAfterAColdStart()

        viewModel.onStopped(changingConfigurations = false)
        viewModel.onStarted(canAuthenticate = false)

        assertThat(viewModel.state.value).isEqualTo(LockState.UNLOCKED)
    }

    @Test
    fun withTheLockOn_andAPhoneThatCanAuthenticate_theWindowIsHidden() {
        lockOn()
        val viewModel = AppLockViewModel(preferences, time)

        viewModel.onStarted(canAuthenticate = true)

        assertThat(viewModel.hidesWindow.value).isTrue()
    }

    @Test
    fun withTheLockOff_orAPhoneThatCantAuthenticate_theWindowIsNotHidden() {
        val off = AppLockViewModel(preferences, time).apply { onStarted(canAuthenticate = true) }
        assertThat(off.hidesWindow.value).isFalse()

        lockOn()
        val unable = AppLockViewModel(preferences, time).apply { onStarted(canAuthenticate = false) }
        assertThat(unable.hidesWindow.value).isFalse()
    }

    @Test
    fun beforeTheActivityHasStarted_theWindowIsNotHidden() { // whether the phone can authenticate isn't known yet
        lockOn()

        assertThat(AppLockViewModel(preferences, time).hidesWindow.value).isFalse()
    }

    @Test
    fun turningTheLockOnOrOff_hidesOrShowsTheWindowAtOnce() {
        val viewModel = AppLockViewModel(preferences, time).apply { onStarted(canAuthenticate = true) }

        preferences.appLock.value = true
        assertThat(viewModel.hidesWindow.value).isTrue()

        preferences.appLock.value = false
        assertThat(viewModel.hidesWindow.value).isFalse()
    }

    @Test
    fun aPhoneThatLostItsScreenLock_showsTheWindowAtItsNextStart() {
        lockOn()
        val viewModel = unlockedAfterAColdStart()
        viewModel.onStopped(changingConfigurations = false)

        viewModel.onStarted(canAuthenticate = false)

        assertThat(viewModel.hidesWindow.value).isFalse()
    }
}
