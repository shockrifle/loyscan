package com.bdaniel.loyscan.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * When a card was last used, by calendar day in the phone's zone (#292). Budapest is UTC+1 in winter and UTC+2 in summer,
 * so an instant late in the evening in UTC can be the next day there. Every expected value is worked out by hand.
 */
class LastUseTest {

    private val budapest = ZoneId.of("Europe/Budapest")

    private fun lastUseAt(at: String, now: String) = lastUse(Instant.parse(at), Instant.parse(now), budapest)

    @Test
    fun theSameLocalDay_isToday_evenWhenItIsTheDayBeforeInUtc() {
        // 23:30Z on Dec 1 is 00:30 on Dec 2 in Budapest; now is 12:00 on Dec 2 there.
        assertThat(lastUseAt("2026-12-01T23:30:00Z", now = "2026-12-02T11:00:00Z")).isEqualTo(LastUse.Today)
    }

    @Test
    fun aMinuteBeforeLocalMidnight_isYesterday() {
        // 22:59Z on Dec 1 is 23:59 on Dec 1 in Budapest.
        assertThat(lastUseAt("2026-12-01T22:59:00Z", now = "2026-12-02T11:00:00Z")).isEqualTo(LastUse.Yesterday)
    }

    @Test
    fun localMidnightOfTheDayBefore_isYesterday_andAMinuteEarlier_is2DaysAgo() {
        // 23:00Z on Nov 30 is 00:00 on Dec 1 in Budapest; 22:59Z is 23:59 on Nov 30.
        assertThat(lastUseAt("2026-11-30T23:00:00Z", now = "2026-12-02T11:00:00Z")).isEqualTo(LastUse.Yesterday)
        assertThat(lastUseAt("2026-11-30T22:59:00Z", now = "2026-12-02T11:00:00Z")).isEqualTo(LastUse.DaysAgo(2))
    }

    @Test
    fun sixCalendarDaysBefore_isDaysAgo_andSeven_isTheDate() {
        // Now is 00:01 on Dec 8 in Budapest (23:01Z on Dec 7): 00:00 on Dec 2 is 6 days before, 23:59 on Dec 1 is 7,
        // though only 6 days and 2 minutes have passed.
        assertThat(lastUseAt("2026-12-01T23:00:00Z", now = "2026-12-07T23:01:00Z")).isEqualTo(LastUse.DaysAgo(6))
        assertThat(lastUseAt("2026-12-01T22:59:00Z", now = "2026-12-07T23:01:00Z"))
            .isEqualTo(LastUse.On(LocalDate.of(2026, 12, 1)))
    }

    @Test
    fun inSummerTime_theLocalDayIsUtcPlus2() {
        // 22:30Z on Jul 14 is 00:30 on Jul 15 in Budapest (UTC+2); 21:59Z is 23:59 on Jul 14. Now is 12:00 on Jul 15.
        assertThat(lastUseAt("2026-07-14T22:30:00Z", now = "2026-07-15T10:00:00Z")).isEqualTo(LastUse.Today)
        assertThat(lastUseAt("2026-07-14T21:59:00Z", now = "2026-07-15T10:00:00Z")).isEqualTo(LastUse.Yesterday)
    }

    @Test
    fun aUseAfterNow_isToday() { // a clock set back, or an archive from a phone ahead of this one
        assertThat(lastUseAt("2026-12-05T11:00:00Z", now = "2026-12-02T11:00:00Z")).isEqualTo(LastUse.Today)
    }
}
