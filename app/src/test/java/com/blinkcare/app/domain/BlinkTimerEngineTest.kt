package com.blinkcare.app.domain

import com.blinkcare.app.model.MonitorStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlinkTimerEngineTest {

    @Test
    fun triggersReminderAfter15MinutesOfActiveScreenOnUse() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        val targetSec = 15 * 60L

        val mid = engine.tick(nowMs = 10 * 60_000L, targetIntervalSeconds = targetSec)
        assertEquals(600L, mid.deltaScreenSeconds)
        assertFalse(mid.reminderTriggered)
        assertEquals(600L, engine.elapsedScreenSeconds)

        val due = engine.tick(nowMs = 15 * 60_000L, targetIntervalSeconds = targetSec)
        assertEquals(300L, due.deltaScreenSeconds)
        assertTrue(due.reminderTriggered)
        assertEquals(MonitorStatus.REMINDER_DUE, engine.currentStatus(isRunning = true))
    }

    @Test
    fun autoPausesWhenScreenTurnsOffAndResumesAfterShortBreak() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        val targetSec = 15 * 60L

        // 5 minutes of active phone use
        engine.tick(nowMs = 5 * 60_000L, targetIntervalSeconds = targetSec)
        assertEquals(300L, engine.elapsedScreenSeconds)

        // Screen turns off for 30 seconds (< 2 min break threshold)
        engine.onScreenOff(nowMs = 5 * 60_000L)
        assertEquals(MonitorStatus.PAUSED_SCREEN_OFF, engine.currentStatus(isRunning = true))

        val whileOff = engine.tick(nowMs = 5 * 60_000L + 30_000L, targetIntervalSeconds = targetSec)
        assertEquals(0L, whileOff.deltaScreenSeconds)
        assertFalse(whileOff.reminderTriggered)
        assertEquals(300L, engine.elapsedScreenSeconds)

        // Screen turns back on: should NOT reset because break was only 30s
        val wasReset = engine.onScreenOn(
            nowMs = 5 * 60_000L + 30_000L,
            resetOnLongScreenOff = true,
            longScreenOffThresholdMs = 2 * 60_000L
        )
        assertFalse(wasReset)
        assertEquals(300L, engine.elapsedScreenSeconds)

        // Remaining 10 minutes triggers the 15-min reminder
        val due = engine.tick(nowMs = 15 * 60_000L + 30_000L, targetIntervalSeconds = targetSec)
        assertTrue(due.reminderTriggered)
    }

    @Test
    fun resetsTimerAutomaticallyAfterLongScreenOffEyeBreak() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        engine.tick(nowMs = 8 * 60_000L, targetIntervalSeconds = 15 * 60L)
        assertEquals(480L, engine.elapsedScreenSeconds)

        engine.onScreenOff(nowMs = 8 * 60_000L)

        // Screen stays off for 3 minutes (>= 2 minute threshold)
        val wasReset = engine.onScreenOn(
            nowMs = 11 * 60_000L,
            resetOnLongScreenOff = true,
            longScreenOffThresholdMs = 2 * 60_000L
        )
        assertTrue(wasReset)
        assertEquals(0L, engine.elapsedScreenSeconds)
        assertFalse(engine.reminderDue)
    }

    @Test
    fun snoozePostponesReminderForConfiguredDuration() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        engine.tick(nowMs = 15 * 60_000L, targetIntervalSeconds = 15 * 60L)
        assertTrue(engine.reminderDue)

        // Snooze for 5 minutes
        engine.snooze(nowMs = 15 * 60_000L, snoozeDurationSeconds = 300L)
        assertFalse(engine.reminderDue)
        assertEquals(300L, engine.snoozeRemainingSeconds(15 * 60_000L))

        val midSnooze = engine.tick(nowMs = 18 * 60_000L, targetIntervalSeconds = 15 * 60L)
        assertFalse(midSnooze.reminderTriggered)
        assertEquals(120L, engine.snoozeRemainingSeconds(18 * 60_000L))

        val snoozeExpired = engine.tick(nowMs = 20 * 60_000L, targetIntervalSeconds = 15 * 60L)
        assertTrue(snoozeExpired.reminderTriggered)
        assertTrue(engine.reminderDue)
    }

    @Test
    fun manualPauseStopsAccumulatingTime() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        engine.tick(nowMs = 60_000L, targetIntervalSeconds = 15 * 60L)
        engine.setManualPause(true, nowMs = 60_000L)
        assertEquals(MonitorStatus.PAUSED_MANUAL, engine.currentStatus(isRunning = true))

        val res = engine.tick(nowMs = 600_000L, targetIntervalSeconds = 15 * 60L)
        assertEquals(0L, res.deltaScreenSeconds)
        assertEquals(60L, engine.elapsedScreenSeconds)
    }

    @Test
    fun timedDrivingPauseAutoResumesAfterDuration() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        engine.tick(nowMs = 120_000L, targetIntervalSeconds = 15 * 60L)

        // Pause for Driving for 30 minutes (1800s)
        engine.setManualPause(
            paused = true,
            nowMs = 120_000L,
            reason = com.blinkcare.app.model.PauseReason.DRIVING,
            durationSeconds = 1800L
        )
        assertEquals(com.blinkcare.app.model.PauseReason.DRIVING, engine.pauseReason)
        assertEquals(1800L, engine.pauseRemainingSeconds(120_000L))

        // Mid-drive (15 min later): still paused, elapsed unchanged
        val mid = engine.tick(nowMs = 120_000L + 900_000L, targetIntervalSeconds = 15 * 60L)
        assertEquals(0L, mid.deltaScreenSeconds)
        assertTrue(engine.isManuallyPaused)
        assertEquals(120L, engine.elapsedScreenSeconds)

        // After 30 minutes: auto-resumes cleanly
        engine.tick(nowMs = 120_000L + 1_800_000L, targetIntervalSeconds = 15 * 60L)
        assertFalse(engine.isManuallyPaused)
        assertEquals(com.blinkcare.app.model.PauseReason.NONE, engine.pauseReason)
    }

    @Test
    fun skipReminderClearsDueStateAndResetsTimer() {
        val engine = BlinkTimerEngine(initialScreenOn = true, initialNowMs = 0L)
        engine.tick(nowMs = 15 * 60_000L, targetIntervalSeconds = 15 * 60L)
        assertTrue(engine.reminderDue)

        engine.skipReminder(nowMs = 15 * 60_000L)
        assertFalse(engine.reminderDue)
        assertEquals(0L, engine.elapsedScreenSeconds)
    }
}
