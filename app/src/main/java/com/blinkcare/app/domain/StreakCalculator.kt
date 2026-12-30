package com.blinkcare.app.domain

import com.blinkcare.app.model.DailyBlinkSummary
import java.time.LocalDate

data class StreakResult(
    val currentStreakDays: Int,
    val bestStreakDays: Int
)

/**
 * Pure date-based streak and 7-day summary calculator.
 * A day counts toward the streak when the user completes at least 1 blink session.
 * If today has 0 sessions so far, the streak continues from yesterday so the user's
 * ongoing streak stays intact throughout the day until they log a session.
 */
object StreakCalculator {

    fun calculateStreaks(
        summariesByDate: Map<String, DailyBlinkSummary>,
        today: LocalDate,
        storedBestStreak: Int = 0
    ): StreakResult {
        val activeDates = summariesByDate
            .filterValues { it.sessions > 0 }
            .keys
            .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
            .toSet()

        if (activeDates.isEmpty()) {
            return StreakResult(currentStreakDays = 0, bestStreakDays = storedBestStreak)
        }

        // Calculate current streak ending today or yesterday
        val startDate = when {
            activeDates.contains(today) -> today
            activeDates.contains(today.minusDays(1)) -> today.minusDays(1)
            else -> null
        }

        var currentStreak = 0
        if (startDate != null) {
            var cursor: LocalDate = startDate
            while (activeDates.contains(cursor)) {
                currentStreak++
                cursor = cursor.minusDays(1)
            }
        }

        // Compute longest consecutive run in stored dates
        val sortedDates = activeDates.sorted()
        var longestRun = 0
        var run = 0
        var prev: LocalDate? = null
        for (date in sortedDates) {
            val previous = prev
            if (previous == null || date == previous.plusDays(1)) {
                run++
            } else {
                run = 1
            }
            if (run > longestRun) longestRun = run
            prev = date
        }

        val bestStreak = maxOf(storedBestStreak, longestRun, currentStreak)
        return StreakResult(
            currentStreakDays = currentStreak,
            bestStreakDays = bestStreak
        )
    }

    fun buildLast7Days(
        summariesByDate: Map<String, DailyBlinkSummary>,
        today: LocalDate
    ): List<DailyBlinkSummary> {
        return (6 downTo 0).map { daysAgo ->
            val dateIso = today.minusDays(daysAgo.toLong()).toString()
            summariesByDate[dateIso] ?: DailyBlinkSummary(dateIso = dateIso)
        }
    }
}
