package com.blinkcare.app.domain

import com.blinkcare.app.model.DailyBlinkSummary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StreakCalculatorTest {

    @Test
    fun preservesYesterdayStreakBeforeFirstSessionToday() {
        val today = LocalDate.of(2026, 12, 29)
        val summaries = mapOf(
            "2026-12-26" to DailyBlinkSummary("2026-12-26", sessions = 4),
            "2026-12-27" to DailyBlinkSummary("2026-12-27", sessions = 6),
            "2026-12-28" to DailyBlinkSummary("2026-12-28", sessions = 5)
        )

        val result = StreakCalculator.calculateStreaks(summaries, today, storedBestStreak = 2)
        assertEquals(3, result.currentStreakDays)
        assertEquals(3, result.bestStreakDays)
    }

    @Test
    fun resetsCurrentStreakWhenGapExceedsOneDayWhileKeepingBestStreak() {
        val today = LocalDate.of(2026, 12, 29)
        val summaries = mapOf(
            "2026-12-20" to DailyBlinkSummary("2026-12-20", sessions = 3),
            "2026-12-21" to DailyBlinkSummary("2026-12-21", sessions = 4),
            "2026-12-22" to DailyBlinkSummary("2026-12-22", sessions = 5),
            "2026-12-23" to DailyBlinkSummary("2026-12-23", sessions = 2)
        )

        val result = StreakCalculator.calculateStreaks(summaries, today, storedBestStreak = 2)
        assertEquals(0, result.currentStreakDays)
        assertEquals(4, result.bestStreakDays)
    }

    @Test
    fun buildsOrderedLast7DaysEndingToday() {
        val today = LocalDate.of(2026, 12, 29)
        val summaries = mapOf(
            "2026-12-29" to DailyBlinkSummary("2026-12-29", sessions = 3, totalBlinks = 30)
        )

        val last7 = StreakCalculator.buildLast7Days(summaries, today)
        assertEquals(7, last7.size)
        assertEquals("2026-12-23", last7.first().dateIso)
        assertEquals("2026-12-29", last7.last().dateIso)
        assertEquals(3, last7.last().sessions)
        assertEquals(0, last7.first().sessions)
    }
}
