package com.blinkcare.app.data

import android.content.Context
import android.content.SharedPreferences
import com.blinkcare.app.domain.StreakCalculator
import com.blinkcare.app.model.BlinkSessionRecord
import com.blinkcare.app.model.BlinkSettings
import com.blinkcare.app.model.BlinkStats
import com.blinkcare.app.model.DailyBlinkSummary
import com.blinkcare.app.model.MonitorUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class BlinkRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<BlinkSettings> = _settings.asStateFlow()

    private val _stats = MutableStateFlow(loadStats())
    val stats: StateFlow<BlinkStats> = _stats.asStateFlow()

    private val _monitorState = MutableStateFlow(
        MonitorUiState(targetSeconds = _settings.value.intervalSeconds)
    )
    val monitorState: StateFlow<MonitorUiState> = _monitorState.asStateFlow()

    fun isMonitoringPreferred(): Boolean = prefs.getBoolean(KEY_MONITORING_PREFERRED, true)

    fun setMonitoringPreferred(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONITORING_PREFERRED, enabled).apply()
    }

    fun updateSettings(transform: (BlinkSettings) -> BlinkSettings) {
        synchronized(lock) {
            val updated = transform(_settings.value)
            val normalized = updated.copy(
                intervalMinutes = updated.intervalMinutes.coerceIn(1, 60),
                blinksPerSession = updated.blinksPerSession.coerceIn(3, 30),
                dailyGoalSessions = updated.dailyGoalSessions.coerceIn(1, 24),
                longScreenOffResetMinutes = updated.longScreenOffResetMinutes.coerceIn(1, 15),
                minDistanceInches = updated.minDistanceInches.coerceIn(14, 28),
                distanceCheckIntervalSeconds = updated.distanceCheckIntervalSeconds.coerceIn(2, 10),
                distanceCalibrationOffsetInches = updated.distanceCalibrationOffsetInches.coerceIn(-4, 4)
            )
            saveSettings(normalized)
            _settings.value = normalized
            _monitorState.value = _monitorState.value.copy(
                targetSeconds = normalized.intervalSeconds,
                distanceState = _monitorState.value.distanceState.copy(
                    minTargetInches = normalized.minDistanceInches
                )
            )
        }
    }

    fun updateMonitorState(transform: (MonitorUiState) -> MonitorUiState) {
        synchronized(lock) {
            _monitorState.value = transform(_monitorState.value)
        }
    }

    fun addActiveScreenSeconds(deltaSeconds: Long) {
        if (deltaSeconds <= 0L) return
        synchronized(lock) {
            val todayIso = LocalDate.now().toString()
            val summaries = loadDailySummaries().toMutableMap()
            val current = summaries[todayIso] ?: DailyBlinkSummary(dateIso = todayIso)
            summaries[todayIso] = current.copy(
                screenOnSeconds = current.screenOnSeconds + deltaSeconds
            )
            saveDailySummaries(summaries)
            refreshStatsLocked(summaries)
        }
    }

    fun recordBlinkSession(blinksCompleted: Int, source: String) {
        synchronized(lock) {
            val nowMs = System.currentTimeMillis()
            val todayIso = LocalDate.now().toString()
            val summaries = loadDailySummaries().toMutableMap()
            val current = summaries[todayIso] ?: DailyBlinkSummary(dateIso = todayIso)
            summaries[todayIso] = current.copy(
                sessions = current.sessions + 1,
                totalBlinks = current.totalBlinks + blinksCompleted.coerceAtLeast(1)
            )
            saveDailySummaries(summaries)

            val sessions = loadRecentSessions().toMutableList()
            sessions.add(
                0,
                BlinkSessionRecord(
                    timestampMillis = nowMs,
                    blinksCompleted = blinksCompleted.coerceAtLeast(1),
                    source = source
                )
            )
            saveRecentSessions(sessions.take(MAX_RECENT_SESSIONS))
            refreshStatsLocked(summaries)
        }
    }

    fun refreshStatsForToday() {
        synchronized(lock) {
            refreshStatsLocked(loadDailySummaries())
        }
    }

    private fun refreshStatsLocked(summaries: Map<String, DailyBlinkSummary>) {
        val today = LocalDate.now()
        val todayIso = today.toString()
        val todaySummary = summaries[todayIso] ?: DailyBlinkSummary(dateIso = todayIso)
        val storedBest = prefs.getInt(KEY_BEST_STREAK, 0)
        val streakResult = StreakCalculator.calculateStreaks(
            summariesByDate = summaries,
            today = today,
            storedBestStreak = storedBest
        )
        if (streakResult.bestStreakDays > storedBest) {
            prefs.edit().putInt(KEY_BEST_STREAK, streakResult.bestStreakDays).apply()
        }

        _stats.value = BlinkStats(
            todaySessions = todaySummary.sessions,
            todayBlinks = todaySummary.totalBlinks,
            todayScreenOnSeconds = todaySummary.screenOnSeconds,
            currentStreakDays = streakResult.currentStreakDays,
            bestStreakDays = streakResult.bestStreakDays,
            last7Days = StreakCalculator.buildLast7Days(summaries, today),
            recentSessions = loadRecentSessions()
        )
    }

    private fun loadSettings(): BlinkSettings {
        return BlinkSettings(
            intervalMinutes = prefs.getInt(KEY_INTERVAL_MINUTES, 15).coerceIn(1, 60),
            blinksPerSession = prefs.getInt(KEY_BLINKS_PER_SESSION, 9).coerceIn(3, 30),
            dailyGoalSessions = prefs.getInt(KEY_DAILY_GOAL, 8).coerceIn(1, 24),
            soundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, true),
            vibrationEnabled = prefs.getBoolean(KEY_VIBRATION_ENABLED, true),
            resetOnLongScreenOff = prefs.getBoolean(KEY_RESET_LONG_OFF, true),
            longScreenOffResetMinutes = prefs.getInt(KEY_LONG_OFF_MINUTES, 3).coerceIn(1, 15),
            autoStartOnBoot = prefs.getBoolean(KEY_AUTO_START_BOOT, true),
            autoOpenOnReminder = prefs.getBoolean(KEY_AUTO_OPEN_REMINDER, true),
            distanceMonitorEnabled = prefs.getBoolean(KEY_DISTANCE_MONITOR_ENABLED, true),
            minDistanceInches = prefs.getInt(KEY_MIN_DISTANCE_INCHES, 20).coerceIn(14, 28),
            distanceCheckIntervalSeconds = prefs.getInt(KEY_DISTANCE_CHECK_INTERVAL_SEC, 3).coerceIn(2, 10),
            distanceCalibrationOffsetInches = prefs.getInt(KEY_DISTANCE_CALIBRATION_OFFSET, 0).coerceIn(-4, 4)
        )
    }

    private fun saveSettings(s: BlinkSettings) {
        prefs.edit()
            .putInt(KEY_INTERVAL_MINUTES, s.intervalMinutes)
            .putInt(KEY_BLINKS_PER_SESSION, s.blinksPerSession)
            .putInt(KEY_DAILY_GOAL, s.dailyGoalSessions)
            .putBoolean(KEY_SOUND_ENABLED, s.soundEnabled)
            .putBoolean(KEY_VIBRATION_ENABLED, s.vibrationEnabled)
            .putBoolean(KEY_RESET_LONG_OFF, s.resetOnLongScreenOff)
            .putInt(KEY_LONG_OFF_MINUTES, s.longScreenOffResetMinutes)
            .putBoolean(KEY_AUTO_START_BOOT, s.autoStartOnBoot)
            .putBoolean(KEY_AUTO_OPEN_REMINDER, s.autoOpenOnReminder)
            .putBoolean(KEY_DISTANCE_MONITOR_ENABLED, s.distanceMonitorEnabled)
            .putInt(KEY_MIN_DISTANCE_INCHES, s.minDistanceInches)
            .putInt(KEY_DISTANCE_CHECK_INTERVAL_SEC, s.distanceCheckIntervalSeconds)
            .putInt(KEY_DISTANCE_CALIBRATION_OFFSET, s.distanceCalibrationOffsetInches)
            .apply()
    }

    private fun loadStats(): BlinkStats {
        val summaries = loadDailySummaries()
        val today = LocalDate.now()
        val todaySummary = summaries[today.toString()] ?: DailyBlinkSummary(dateIso = today.toString())
        val storedBest = prefs.getInt(KEY_BEST_STREAK, 0)
        val streakResult = StreakCalculator.calculateStreaks(summaries, today, storedBest)
        return BlinkStats(
            todaySessions = todaySummary.sessions,
            todayBlinks = todaySummary.totalBlinks,
            todayScreenOnSeconds = todaySummary.screenOnSeconds,
            currentStreakDays = streakResult.currentStreakDays,
            bestStreakDays = streakResult.bestStreakDays,
            last7Days = StreakCalculator.buildLast7Days(summaries, today),
            recentSessions = loadRecentSessions()
        )
    }

    private fun loadDailySummaries(): Map<String, DailyBlinkSummary> {
        val raw = prefs.getString(KEY_DAILY_SUMMARIES, null) ?: return emptyMap()
        val result = mutableMapOf<String, DailyBlinkSummary>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val date = obj.getString("d")
                result[date] = DailyBlinkSummary(
                    dateIso = date,
                    sessions = obj.optInt("s", 0),
                    totalBlinks = obj.optInt("b", 0),
                    screenOnSeconds = obj.optLong("t", 0L)
                )
            }
        }
        return result
    }

    private fun saveDailySummaries(summaries: Map<String, DailyBlinkSummary>) {
        // Keep last 60 days to avoid unbounded preference growth
        val trimmed = summaries.entries
            .sortedByDescending { it.key }
            .take(60)
        val arr = JSONArray()
        for ((_, item) in trimmed) {
            val obj = JSONObject()
                .put("d", item.dateIso)
                .put("s", item.sessions)
                .put("b", item.totalBlinks)
                .put("t", item.screenOnSeconds)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_DAILY_SUMMARIES, arr.toString()).apply()
    }

    private fun loadRecentSessions(): List<BlinkSessionRecord> {
        val raw = prefs.getString(KEY_RECENT_SESSIONS, null) ?: return emptyList()
        val list = mutableListOf<BlinkSessionRecord>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    BlinkSessionRecord(
                        timestampMillis = obj.getLong("ts"),
                        blinksCompleted = obj.optInt("b", 10),
                        source = obj.optString("src", "Guided")
                    )
                )
            }
        }
        return list
    }

    private fun saveRecentSessions(records: List<BlinkSessionRecord>) {
        val arr = JSONArray()
        for (rec in records) {
            val obj = JSONObject()
                .put("ts", rec.timestampMillis)
                .put("b", rec.blinksCompleted)
                .put("src", rec.source)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_RECENT_SESSIONS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "blink_care_prefs"
        private const val MAX_RECENT_SESSIONS = 30

        private const val KEY_INTERVAL_MINUTES = "interval_minutes"
        private const val KEY_BLINKS_PER_SESSION = "blinks_per_session"
        private const val KEY_DAILY_GOAL = "daily_goal"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_VIBRATION_ENABLED = "vibration_enabled"
        private const val KEY_RESET_LONG_OFF = "reset_long_off"
        private const val KEY_LONG_OFF_MINUTES = "long_off_minutes"
        private const val KEY_AUTO_START_BOOT = "auto_start_boot"
        private const val KEY_AUTO_OPEN_REMINDER = "auto_open_reminder"
        private const val KEY_DISTANCE_MONITOR_ENABLED = "distance_monitor_enabled"
        private const val KEY_MIN_DISTANCE_INCHES = "min_distance_inches"
        private const val KEY_DISTANCE_CHECK_INTERVAL_SEC = "distance_check_interval_sec"
        private const val KEY_DISTANCE_CALIBRATION_OFFSET = "distance_calibration_offset"
        private const val KEY_MONITORING_PREFERRED = "monitoring_preferred"
        private const val KEY_BEST_STREAK = "best_streak"
        private const val KEY_DAILY_SUMMARIES = "daily_summaries"
        private const val KEY_RECENT_SESSIONS = "recent_sessions"
    }
}
