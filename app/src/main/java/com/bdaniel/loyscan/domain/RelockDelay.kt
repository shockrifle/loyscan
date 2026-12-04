package com.bdaniel.loyscan.domain

import java.time.Duration

/**
 * How long LoyScan may be away (in the background) before the app lock asks again (#20). [IMMEDIATELY] asks on any
 * return. Stored by name: renaming an entry resets the users who chose it to the default, [SECONDS_30].
 */
enum class RelockDelay(val duration: Duration) {
    IMMEDIATELY(Duration.ZERO),
    SECONDS_30(Duration.ofSeconds(30)),
    MINUTE_1(Duration.ofMinutes(1)),
    MINUTES_5(Duration.ofMinutes(5)),
}
