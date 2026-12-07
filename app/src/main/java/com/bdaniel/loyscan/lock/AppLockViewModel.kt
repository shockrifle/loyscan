package com.bdaniel.loyscan.lock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bdaniel.loyscan.data.repository.UserPreferencesRepository
import com.bdaniel.loyscan.domain.RelockDelay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Duration
import javax.inject.Inject

/** Whether the app shows: [UNDECIDED] until the app lock's setting has been read, so a cold start shows neither. */
enum class LockState { UNDECIDED, LOCKED, UNLOCKED }

/**
 * The app lock (#20), one per activity: it outlives a rotation, and a new activity (a cold start, a share's own task)
 * starts locked. The activity reports its start and stop; the lock decides from the setting, whether the phone can
 * authenticate, and the time away on the phone's [ElapsedTime]. Rules: wiki/decisions/2026-12-04-app-lock.md.
 */
@HiltViewModel
class AppLockViewModel @Inject constructor(
    preferences: UserPreferencesRepository,
    private val time: ElapsedTime,
) : ViewModel() {

    private val _state = MutableStateFlow(LockState.UNDECIDED)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private val _hidesWindow = MutableStateFlow(false)

    /**
     * Whether the window hides LoyScan in recents and blocks screenshots (`FLAG_SECURE`): while the lock is on and the
     * phone can authenticate, whether locked or not, since recents takes its picture of the unlocked app.
     */
    val hidesWindow: StateFlow<Boolean> = _hidesWindow.asStateFlow()

    private var settings: Settings? = null
    private var canAuthenticate: Boolean? = null
    private var stoppedAt: Duration? = null
    private var promptDue = false
    private var ownTrip = false
    private var stoppedOnTrip = false

    init {
        viewModelScope.launch {
            combine(preferences.appLock, preferences.relockAfter, ::Settings).collect {
                settings = it
                decideHidesWindow()
                decideColdStart()
            }
        }
    }

    /** The activity started: a fresh start, a return from the background, or a rotation's new activity. */
    fun onStarted(canAuthenticate: Boolean) {
        this.canAuthenticate = canAuthenticate
        decideHidesWindow()
        val away = stoppedAt?.let { time.now() - it }
        val trip = stoppedOnTrip
        stoppedAt = null
        stoppedOnTrip = false
        if (_state.value == LockState.UNDECIDED) return decideColdStart()
        val settings = settings ?: return
        val allowed = settings.relockAfter.duration.let { if (trip) maxOf(it, OWN_TRIP_ALLOWANCE) else it }
        // A clock that went back (it shouldn't, being the boot clock) counts as long enough away.
        if (away != null && (away.isNegative || away >= allowed)) lockIf(settings.on)
    }

    /**
     * The activity stopped. A rotation's stop isn't time away: the same lock goes on in the new activity. A trip LoyScan
     * started itself (the camera app, a picker, the browser) may last [OWN_TRIP_ALLOWANCE], or the chosen time if that
     * is longer, so a card form isn't locked while its photo is taken, but a browser left open doesn't keep LoyScan
     * unlocked for hours.
     */
    fun onStopped(changingConfigurations: Boolean) {
        if (changingConfigurations) return
        stoppedAt = time.now()
        stoppedOnTrip = ownTrip
    }

    /** LoyScan is starting another app's screen for the user (#20): the stop that follows isn't time away. */
    fun onOwnTripStarting() {
        ownTrip = true
    }

    /** The trip didn't start (no app for it), so no stop follows: the next one is time away again. */
    fun onOwnTripFailed() {
        ownTrip = false
    }

    /** The activity is in front again: a trip is over, or (a picker over LoyScan only pauses it) never stopped it. */
    fun onResumed() {
        ownTrip = false
    }

    /** Whether the lock screen should open the prompt by itself: once for each time it locks, not after a cancel. */
    fun takePrompt(): Boolean = promptDue.also { promptDue = false }

    /** The prompt's answer: unlocks when the user was recognised; a cancel leaves the lock screen. */
    fun onAuthenticated(recognised: Boolean) {
        if (recognised) _state.value = LockState.UNLOCKED
    }

    private fun decideHidesWindow() {
        _hidesWindow.value = settings?.on == true && canAuthenticate == true
    }

    private fun decideColdStart() {
        if (_state.value != LockState.UNDECIDED) return
        val settings = settings ?: return
        if (canAuthenticate == null) return
        _state.value = LockState.UNLOCKED
        lockIf(settings.on)
    }

    /** Locks when the lock is [on] and the phone can authenticate; a phone that can't opens unlocked. */
    private fun lockIf(on: Boolean) {
        if (!on || canAuthenticate != true || _state.value == LockState.LOCKED) return
        _state.value = LockState.LOCKED
        promptDue = true
    }

    private companion object {
        /** How long a trip LoyScan started itself may last before the return locks, whatever the chosen time. */
        val OWN_TRIP_ALLOWANCE: Duration = Duration.ofMinutes(5)
    }

    private data class Settings(val on: Boolean, val relockAfter: RelockDelay)
}
