package com.blinkcare.app.model

enum class PauseReason(val label: String) {
    NONE(""),
    MANUAL("Paused"),
    DRIVING("Driving"),
    GAMING("Gaming"),
    MEETING("Meeting")
}

data class BlinkSettings(
    val intervalMinutes: Int = 15,
    val blinksPerSession: Int = 9,
    val dailyGoalSessions: Int = 8,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val resetOnLongScreenOff: Boolean = true,
    val longScreenOffResetMinutes: Int = 3,
    val autoStartOnBoot: Boolean = true,
    val autoOpenOnReminder: Boolean = true,
    val distanceMonitorEnabled: Boolean = true,
    val minDistanceInches: Int = 20,
    val distanceCheckIntervalSeconds: Int = 3,
    val distanceCalibrationOffsetInches: Int = 0
) {
    val intervalSeconds: Long
        get() = intervalMinutes.coerceIn(1, 60) * 60L

    val longScreenOffResetMillis: Long
        get() = longScreenOffResetMinutes.coerceAtLeast(1) * 60_000L
}

data class BlinkSessionRecord(
    val timestampMillis: Long,
    val blinksCompleted: Int,
    val source: String
)

data class DailyBlinkSummary(
    val dateIso: String,
    val sessions: Int = 0,
    val totalBlinks: Int = 0,
    val screenOnSeconds: Long = 0L
)

data class BlinkStats(
    val todaySessions: Int = 0,
    val todayBlinks: Int = 0,
    val todayScreenOnSeconds: Long = 0L,
    val currentStreakDays: Int = 0,
    val bestStreakDays: Int = 0,
    val last7Days: List<DailyBlinkSummary> = emptyList(),
    val recentSessions: List<BlinkSessionRecord> = emptyList()
)

data class DistanceUiState(
    val isMonitoringActive: Boolean = false,
    val currentDistanceInches: Float? = null,
    val minTargetInches: Int = 20,
    val isTooClose: Boolean = false,
    val shouldNudgeNow: Boolean = false,
    val isCameraBusy: Boolean = false,
    val isNoFaceDetected: Boolean = false,
    val isSnoozed: Boolean = false,
    val statusDetail: String? = null,
    val lastUpdatedMillis: Long = 0L
)

enum class MonitorStatus {
    STOPPED,
    ACTIVE_SCREEN_ON,
    PAUSED_SCREEN_OFF,
    PAUSED_MANUAL,
    EXERCISE_IN_PROGRESS,
    REMINDER_DUE
}

data class MonitorUiState(
    val status: MonitorStatus = MonitorStatus.STOPPED,
    val elapsedScreenSeconds: Long = 0L,
    val targetSeconds: Long = 15 * 60L,
    val isServiceRunning: Boolean = false,
    val snoozeRemainingSeconds: Long = 0L,
    val pauseReason: PauseReason = PauseReason.NONE,
    val pauseRemainingSeconds: Long = 0L,
    val lastAutoResetNotice: Boolean = false,
    val distanceState: DistanceUiState = DistanceUiState()
) {
    val remainingSeconds: Long
        get() = if (snoozeRemainingSeconds > 0L) {
            snoozeRemainingSeconds
        } else {
            (targetSeconds - elapsedScreenSeconds).coerceAtLeast(0L)
        }

    val progressFraction: Float
        get() = if (targetSeconds <= 0L) {
            0f
        } else {
            (elapsedScreenSeconds.toFloat() / targetSeconds.toFloat()).coerceIn(0f, 1f)
        }
}
