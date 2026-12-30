package com.blinkcare.app.domain

import com.blinkcare.app.model.MonitorStatus
import com.blinkcare.app.model.PauseReason

data class TimerTickResult(
    val deltaScreenSeconds: Long,
    val reminderTriggered: Boolean
)

/**
 * Pure, deterministic state machine that tracks active mobile screen-on duration,
 * timed pause modes (Driving, Gaming, Meeting), snooze, skip, and screen-off resets.
 */
class BlinkTimerEngine(
    initialScreenOn: Boolean = true,
    initialNowMs: Long = 0L
) {
    var isScreenOn: Boolean = initialScreenOn
        private set

    var isManuallyPaused: Boolean = false
        private set

    var pauseReason: PauseReason = PauseReason.NONE
        private set

    var isExerciseActive: Boolean = false
        private set

    var reminderDue: Boolean = false
        private set

    var elapsedScreenMillis: Long = 0L
        private set

    private var lastTickMs: Long = initialNowMs
    private var screenOffSinceMs: Long? = if (initialScreenOn) null else initialNowMs
    private var snoozeUntilMs: Long? = null
    private var pauseUntilMs: Long? = null

    val elapsedScreenSeconds: Long
        get() = elapsedScreenMillis / 1000L

    fun onScreenOff(nowMs: Long): Long {
        val delta = accumulateElapsed(nowMs)
        isScreenOn = false
        if (screenOffSinceMs == null) {
            screenOffSinceMs = nowMs
        }
        lastTickMs = nowMs
        return delta
    }

    /**
     * Marks the screen as turned on.
     * Returns true if the screen was off long enough to count as a natural eye break
     * and reset the timer.
     */
    fun onScreenOn(
        nowMs: Long,
        resetOnLongScreenOff: Boolean,
        longScreenOffThresholdMs: Long
    ): Boolean {
        val offSince = screenOffSinceMs
        val offDuration = if (offSince != null) (nowMs - offSince).coerceAtLeast(0L) else 0L
        isScreenOn = true
        screenOffSinceMs = null
        lastTickMs = nowMs
        expirePauseIfElapsed(nowMs)

        if (resetOnLongScreenOff && offDuration >= longScreenOffThresholdMs && elapsedScreenMillis > 0L) {
            elapsedScreenMillis = 0L
            reminderDue = false
            snoozeUntilMs = null
            return true
        }
        return false
    }

    fun setManualPause(
        paused: Boolean,
        nowMs: Long,
        reason: PauseReason = PauseReason.MANUAL,
        durationSeconds: Long? = null
    ): Long {
        val delta = accumulateElapsed(nowMs)
        if (paused) {
            isManuallyPaused = true
            pauseReason = if (reason == PauseReason.NONE) PauseReason.MANUAL else reason
            pauseUntilMs = durationSeconds?.takeIf { it > 0L }?.let { nowMs + it * 1000L }
            reminderDue = false
            snoozeUntilMs = null
        } else {
            isManuallyPaused = false
            pauseReason = PauseReason.NONE
            pauseUntilMs = null
        }
        lastTickMs = nowMs
        return delta
    }

    fun setExerciseActive(active: Boolean, nowMs: Long): Long {
        val delta = accumulateElapsed(nowMs)
        isExerciseActive = active
        if (active) {
            reminderDue = false
            snoozeUntilMs = null
        }
        lastTickMs = nowMs
        return delta
    }

    fun snooze(nowMs: Long, snoozeDurationSeconds: Long = 300L) {
        reminderDue = false
        snoozeUntilMs = nowMs + snoozeDurationSeconds * 1000L
        lastTickMs = nowMs
    }

    fun skipReminder(nowMs: Long) {
        resetTimer(nowMs)
    }

    fun resetTimer(nowMs: Long) {
        elapsedScreenMillis = 0L
        reminderDue = false
        snoozeUntilMs = null
        lastTickMs = nowMs
    }

    fun snoozeRemainingSeconds(nowMs: Long): Long {
        val until = snoozeUntilMs ?: return 0L
        val remainingMs = (until - nowMs).coerceAtLeast(0L)
        return (remainingMs + 999L) / 1000L
    }

    fun pauseRemainingSeconds(nowMs: Long): Long {
        if (!isManuallyPaused) return 0L
        val until = pauseUntilMs ?: return 0L
        val remainingMs = (until - nowMs).coerceAtLeast(0L)
        return (remainingMs + 999L) / 1000L
    }

    fun currentStatus(isRunning: Boolean): MonitorStatus {
        if (!isRunning) return MonitorStatus.STOPPED
        if (isExerciseActive) return MonitorStatus.EXERCISE_IN_PROGRESS
        if (reminderDue) return MonitorStatus.REMINDER_DUE
        if (isManuallyPaused) return MonitorStatus.PAUSED_MANUAL
        if (!isScreenOn) return MonitorStatus.PAUSED_SCREEN_OFF
        return MonitorStatus.ACTIVE_SCREEN_ON
    }

    fun tick(nowMs: Long, targetIntervalSeconds: Long): TimerTickResult {
        val targetMillis = targetIntervalSeconds.coerceAtLeast(1L) * 1000L
        expirePauseIfElapsed(nowMs)
        val deltaSeconds = accumulateElapsed(nowMs)

        if (!isCountingActive()) {
            return TimerTickResult(deltaScreenSeconds = deltaSeconds, reminderTriggered = false)
        }

        val snoozeUntil = snoozeUntilMs
        if (snoozeUntil != null) {
            if (nowMs >= snoozeUntil) {
                snoozeUntilMs = null
                reminderDue = true
                return TimerTickResult(deltaScreenSeconds = deltaSeconds, reminderTriggered = true)
            }
            return TimerTickResult(deltaScreenSeconds = deltaSeconds, reminderTriggered = false)
        }

        if (!reminderDue && elapsedScreenMillis >= targetMillis) {
            reminderDue = true
            return TimerTickResult(deltaScreenSeconds = deltaSeconds, reminderTriggered = true)
        }

        return TimerTickResult(deltaScreenSeconds = deltaSeconds, reminderTriggered = false)
    }

    private fun expirePauseIfElapsed(nowMs: Long) {
        val until = pauseUntilMs ?: return
        if (isManuallyPaused && nowMs >= until) {
            isManuallyPaused = false
            pauseReason = PauseReason.NONE
            pauseUntilMs = null
            lastTickMs = nowMs
        }
    }

    private fun isCountingActive(): Boolean {
        return isScreenOn && !isManuallyPaused && !isExerciseActive
    }

    private fun accumulateElapsed(nowMs: Long): Long {
        val previousWholeSeconds = elapsedScreenMillis / 1000L
        if (isCountingActive() && !reminderDue) {
            val deltaMs = (nowMs - lastTickMs).coerceAtLeast(0L)
            if (snoozeUntilMs == null) {
                elapsedScreenMillis += deltaMs
            }
        }
        lastTickMs = nowMs
        val newWholeSeconds = elapsedScreenMillis / 1000L
        return (newWholeSeconds - previousWholeSeconds).coerceAtLeast(0L)
    }
}
