package com.bdaniel.loyscan.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** When a card was last used, as its card screen says it (#292). */
sealed interface LastUse {
    data object Today : LastUse
    data object Yesterday : LastUse
    /** 2 to [LAST_DAYS_AGO] calendar days before today. */
    data class DaysAgo(val days: Int) : LastUse
    /** Longer ago: the day itself. */
    data class On(val date: LocalDate) : LastUse
}

/** The most days before today said as "N days ago"; earlier uses show their date. */
const val LAST_DAYS_AGO = 6

/**
 * When [at] was, seen [now], by calendar day in [zone] (the phone's): a use at 23:59 was yesterday a minute later. A use
 * after [now] (a clock set back, an archive from a phone ahead of this one) reads as today.
 */
fun lastUse(at: Instant, now: Instant, zone: ZoneId): LastUse {
    val day = at.atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(day, now.atZone(zone).toLocalDate())
    return when {
        days <= 0 -> LastUse.Today
        days == 1L -> LastUse.Yesterday
        days <= LAST_DAYS_AGO -> LastUse.DaysAgo(days.toInt())
        else -> LastUse.On(day)
    }
}
