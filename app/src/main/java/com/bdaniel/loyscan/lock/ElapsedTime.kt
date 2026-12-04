package com.bdaniel.loyscan.lock

import android.os.SystemClock
import java.time.Duration
import javax.inject.Inject

/**
 * Time since the phone booted, deep sleep included (#20): how the app lock measures time away. Not the wall clock,
 * which the user or the network can set back.
 */
fun interface ElapsedTime {
    fun now(): Duration
}

/** The phone's [SystemClock.elapsedRealtime]. */
class SystemElapsedTime @Inject constructor() : ElapsedTime {
    override fun now(): Duration = Duration.ofMillis(SystemClock.elapsedRealtime())
}
