package com.blinkcare.app.service

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.blinkcare.app.BlinkCareApp
import com.blinkcare.app.data.BlinkRepository
import com.blinkcare.app.domain.BlinkBreakPlan
import com.blinkcare.app.domain.BlinkTimerEngine
import com.blinkcare.app.model.DistanceUiState
import com.blinkcare.app.model.MonitorStatus
import com.blinkcare.app.model.MonitorUiState
import com.blinkcare.app.model.PauseReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class BlinkMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var repository: BlinkRepository
    private lateinit var timerEngine: BlinkTimerEngine
    private lateinit var overlayManager: BlinkOverlayManager
    private lateinit var distanceController: DistanceMonitorController

    private var tickerJob: Job? = null
    private var isForegroundStarted = false
    private var activeForegroundTypes = 0
    private var screenReceiverRegistered = false
    private var lastNotificationUpdateSec = -1L
    private var lastAutoResetNotice = false
    private var secondsSinceDistanceCheck = 0
    private var wasDistanceTooClose = false
    private var latestDistanceState = DistanceUiState()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val nowMs = SystemClock.elapsedRealtime()
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    val delta = timerEngine.onScreenOff(nowMs)
                    if (delta > 0L) repository.addActiveScreenSeconds(delta)
                    stopTicker()
                    distanceController.stop()
                    overlayManager.dismissAll()
                    BlinkNotificationHelper.cancelDistanceNotification(this@BlinkMonitorService)
                    wasDistanceTooClose = false
                    publishStateAndNotification(forceNotification = true)
                }

                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val settings = repository.settings.value
                    val wasReset = timerEngine.onScreenOn(
                        nowMs = nowMs,
                        resetOnLongScreenOff = settings.resetOnLongScreenOff,
                        longScreenOffThresholdMs = settings.longScreenOffResetMillis
                    )
                    if (wasReset) {
                        lastAutoResetNotice = true
                        overlayManager.dismissBlinkPrompt()
                        BlinkNotificationHelper.cancelReminderNotification(this@BlinkMonitorService)
                    }
                    syncDistanceMonitorState()
                    secondsSinceDistanceCheck = (settings.distanceCheckIntervalSeconds - 1).coerceAtLeast(0)
                    startTickerIfNeeded()
                    publishStateAndNotification(forceNotification = true)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = (application as BlinkCareApp).repository
        BlinkNotificationHelper.ensureChannels(this)
        overlayManager = BlinkOverlayManager(this)
        distanceController = DistanceMonitorController(this) { state ->
            serviceScope.launch {
                handleDistanceUpdate(state)
            }
        }

        val powerManager = getSystemService(PowerManager::class.java)
        val screenCurrentlyOn = powerManager?.isInteractive ?: true
        timerEngine = BlinkTimerEngine(
            initialScreenOn = screenCurrentlyOn,
            initialNowMs = SystemClock.elapsedRealtime()
        )

        registerScreenReceiver()
        observeSettingsChanges()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        val nowMs = SystemClock.elapsedRealtime()

        if (action == ACTION_STOP) {
            stopMonitoringService()
            return START_NOT_STICKY
        }

        ensureForegroundStarted(allowCameraTypeUpgrade = action == ACTION_START || action == ACTION_REFRESH_PERMISSIONS)
        repository.setMonitoringPreferred(true)

        when (action) {
            ACTION_START, ACTION_REFRESH_PERMISSIONS -> {
                lastAutoResetNotice = false
                if (action == ACTION_START && timerEngine.isManuallyPaused) {
                    timerEngine.setManualPause(false, nowMs)
                }
                syncDistanceMonitorState()
                startTickerIfNeeded()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_TOGGLE_PAUSE -> {
                val willPause = !timerEngine.isManuallyPaused
                val delta = timerEngine.setManualPause(willPause, nowMs, PauseReason.MANUAL, null)
                if (delta > 0L) repository.addActiveScreenSeconds(delta)
                if (willPause) {
                    overlayManager.dismissAll()
                    BlinkNotificationHelper.cancelReminderNotification(this)
                    BlinkNotificationHelper.cancelDistanceNotification(this)
                    distanceController.stop()
                    stopTicker()
                } else {
                    syncDistanceMonitorState()
                    startTickerIfNeeded()
                }
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_PAUSE_MODE -> {
                val reasonName = intent?.getStringExtra(EXTRA_PAUSE_REASON) ?: PauseReason.MANUAL.name
                val reason = runCatching { PauseReason.valueOf(reasonName) }.getOrDefault(PauseReason.MANUAL)
                val durationSec = intent?.getLongExtra(EXTRA_PAUSE_DURATION_SEC, -1L)
                    ?.takeIf { it > 0L }
                val delta = timerEngine.setManualPause(true, nowMs, reason, durationSec)
                if (delta > 0L) repository.addActiveScreenSeconds(delta)
                overlayManager.dismissAll()
                BlinkNotificationHelper.cancelReminderNotification(this)
                BlinkNotificationHelper.cancelDistanceNotification(this)
                distanceController.stop()
                // Keep ticker running if timed pause has an auto-resume deadline; stop if indefinite
                if (durationSec != null) {
                    startTickerIfNeeded(forceForTimedPause = true)
                } else {
                    stopTicker()
                }
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_RESUME -> {
                timerEngine.setManualPause(false, nowMs)
                syncDistanceMonitorState()
                startTickerIfNeeded()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_RESET, ACTION_SKIP -> {
                lastAutoResetNotice = false
                timerEngine.skipReminder(nowMs)
                overlayManager.dismissBlinkPrompt()
                BlinkNotificationHelper.cancelReminderNotification(this)
                syncDistanceMonitorState()
                startTickerIfNeeded()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_SNOOZE -> {
                timerEngine.snooze(nowMs, snoozeDurationSeconds = SNOOZE_DURATION_SECONDS)
                overlayManager.dismissBlinkPrompt()
                BlinkNotificationHelper.cancelReminderNotification(this)
                startTickerIfNeeded()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_SNOOZE_DISTANCE -> {
                distanceController.snoozeAlerts(durationSeconds = 600L)
                overlayManager.dismissDistanceWarning()
                BlinkNotificationHelper.cancelDistanceNotification(this)
                wasDistanceTooClose = false
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_CHECK_DISTANCE_NOW -> {
                syncDistanceMonitorState()
                val settings = repository.settings.value
                distanceController.sampleOnce(
                    minTargetInches = settings.minDistanceInches,
                    calibrationOffsetInches = settings.distanceCalibrationOffsetInches
                )
            }

            ACTION_QUICK_BLINK_DONE -> {
                repository.recordBlinkSession(
                    blinksCompleted = BlinkBreakPlan.TOTAL_BLINKS_LOGGED,
                    source = "Quick Check-in"
                )
                lastAutoResetNotice = false
                timerEngine.resetTimer(nowMs)
                overlayManager.dismissBlinkPrompt()
                BlinkNotificationHelper.cancelReminderNotification(this)
                startTickerIfNeeded()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_EXERCISE_STARTED -> {
                val delta = timerEngine.setExerciseActive(true, nowMs)
                if (delta > 0L) repository.addActiveScreenSeconds(delta)
                overlayManager.dismissAll()
                BlinkNotificationHelper.cancelReminderNotification(this)
                BlinkNotificationHelper.cancelDistanceNotification(this)
                distanceController.stop()
                stopTicker()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_EXERCISE_FINISHED -> {
                val completed = intent?.getBooleanExtra(EXTRA_EXERCISE_COMPLETED, false) == true
                timerEngine.setExerciseActive(false, nowMs)
                if (completed) {
                    lastAutoResetNotice = false
                    timerEngine.resetTimer(nowMs)
                    overlayManager.dismissBlinkPrompt()
                    BlinkNotificationHelper.cancelReminderNotification(this)
                }
                syncDistanceMonitorState()
                startTickerIfNeeded()
                publishStateAndNotification(forceNotification = true)
            }

            ACTION_TEST_REMINDER -> {
                triggerBlinkPromptNow()
            }

            ACTION_TEST_AUTO_OPEN_5S -> {
                serviceScope.launch {
                    delay(5000L)
                    if (timerEngine.isScreenOn) {
                        triggerBlinkPromptNow()
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopTicker()
        distanceController.release()
        overlayManager.dismissAll()
        unregisterScreenReceiver()
        serviceScope.cancel()
        repository.updateMonitorState {
            MonitorUiState(
                status = MonitorStatus.STOPPED,
                elapsedScreenSeconds = 0L,
                targetSeconds = repository.settings.value.intervalSeconds,
                isServiceRunning = false
            )
        }
        super.onDestroy()
    }

    private fun stopMonitoringService() {
        repository.setMonitoringPreferred(false)
        stopTicker()
        distanceController.stop()
        overlayManager.dismissAll()
        BlinkNotificationHelper.cancelReminderNotification(this)
        BlinkNotificationHelper.cancelDistanceNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun ensureForegroundStarted(allowCameraTypeUpgrade: Boolean) {
        val settings = repository.settings.value
        val nowMs = SystemClock.elapsedRealtime()
        val notification = BlinkNotificationHelper.buildMonitorNotification(
            context = this,
            status = timerEngine.currentStatus(isRunning = true),
            elapsedSeconds = timerEngine.elapsedScreenSeconds,
            targetSeconds = settings.intervalSeconds,
            snoozeRemainingSeconds = timerEngine.snoozeRemainingSeconds(nowMs),
            pauseReason = timerEngine.pauseReason,
            pauseRemainingSeconds = timerEngine.pauseRemainingSeconds(nowMs),
            distanceState = latestDistanceState
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val wantCameraType = settings.distanceMonitorEnabled && distanceController.hasCameraPermission()
            val desiredTypes = if (wantCameraType) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }

            if (!isForegroundStarted || allowCameraTypeUpgrade || desiredTypes != activeForegroundTypes) {
                runCatching {
                    startForeground(
                        BlinkNotificationHelper.NOTIFICATION_ID_MONITOR,
                        notification,
                        desiredTypes
                    )
                    activeForegroundTypes = desiredTypes
                }.onFailure {
                    startForeground(
                        BlinkNotificationHelper.NOTIFICATION_ID_MONITOR,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                    activeForegroundTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                isForegroundStarted = true
            }
        } else if (!isForegroundStarted) {
            startForeground(BlinkNotificationHelper.NOTIFICATION_ID_MONITOR, notification)
            isForegroundStarted = true
        }
    }

    private fun observeSettingsChanges() {
        serviceScope.launch {
            repository.settings.collect { settings ->
                if (isForegroundStarted) {
                    distanceController.updateSettings(
                        minTargetInches = settings.minDistanceInches,
                        calibrationOffsetInches = settings.distanceCalibrationOffsetInches
                    )
                    syncDistanceMonitorState()
                    publishStateAndNotification(forceNotification = true)
                }
            }
        }
    }

    private fun syncDistanceMonitorState() {
        val settings = repository.settings.value
        val shouldMonitor = isForegroundStarted &&
            settings.distanceMonitorEnabled &&
            distanceController.hasCameraPermission() &&
            timerEngine.isScreenOn &&
            !timerEngine.isManuallyPaused &&
            !timerEngine.isExerciseActive

        if (shouldMonitor) {
            distanceController.start(
                minTargetInches = settings.minDistanceInches,
                calibrationOffsetInches = settings.distanceCalibrationOffsetInches
            )
        } else {
            distanceController.stop()
            overlayManager.dismissDistanceWarning()
            BlinkNotificationHelper.cancelDistanceNotification(this)
            wasDistanceTooClose = false
        }
    }

    private fun handleDistanceUpdate(state: DistanceUiState) {
        latestDistanceState = state
        val settings = repository.settings.value

        if (state.isTooClose && state.currentDistanceInches != null && !timerEngine.isManuallyPaused && !timerEngine.isExerciseActive) {
            val shouldNudge = state.shouldNudgeNow || !wasDistanceTooClose
            if (overlayManager.canShowOverlay()) {
                overlayManager.showOrUpdateDistanceWarning(
                    currentInches = state.currentDistanceInches,
                    minTargetInches = settings.minDistanceInches,
                    onSnooze10Min = {
                        sendAction(this, ACTION_SNOOZE_DISTANCE)
                    }
                )
                if (shouldNudge) {
                    BlinkNotificationHelper.triggerGentleAlert(
                        context = this,
                        soundEnabled = settings.soundEnabled,
                        vibrationEnabled = settings.vibrationEnabled
                    )
                }
            } else {
                BlinkNotificationHelper.showDistanceWarningNotification(
                    context = this,
                    currentInches = state.currentDistanceInches,
                    minTargetInches = settings.minDistanceInches,
                    nudgeNow = shouldNudge,
                    soundEnabled = settings.soundEnabled,
                    vibrationEnabled = settings.vibrationEnabled
                )
            }
            wasDistanceTooClose = true
        } else if (wasDistanceTooClose) {
            overlayManager.dismissDistanceWarning()
            BlinkNotificationHelper.cancelDistanceNotification(this)
            wasDistanceTooClose = false
        }

        publishStateAndNotification(forceNotification = false)
    }

    private fun triggerBlinkPromptNow() {
        val settings = repository.settings.value

        BlinkNotificationHelper.showBlinkReminderNotification(
            context = this,
            intervalMinutes = settings.intervalMinutes,
            soundEnabled = settings.soundEnabled,
            vibrationEnabled = settings.vibrationEnabled,
            autoOpenApp = settings.autoOpenOnReminder
        )

        if (settings.autoOpenOnReminder) {
            // Automatically open BlinkCare over any active app into the "Time to blink 👀" screen
            val launchedApp = if (overlayManager.canShowOverlay() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                BlinkNotificationHelper.openBlinkPromptActivity(this)
            } else {
                false
            }

            // Also show the floating prompt overlay as an immediate fallback if needed
            if (!launchedApp && overlayManager.canShowOverlay()) {
                overlayManager.showBlinkPrompt(
                    intervalMinutes = settings.intervalMinutes,
                    onStart = {
                        BlinkNotificationHelper.cancelReminderNotification(this)
                        BlinkNotificationHelper.openExerciseActivity(this)
                    },
                    onSnooze = {
                        sendAction(this, ACTION_SNOOZE)
                    },
                    onSkip = {
                        sendAction(this, ACTION_SKIP)
                    }
                )
            }
        }
    }

    private fun startTickerIfNeeded(forceForTimedPause: Boolean = false) {
        if (tickerJob?.isActive == true) return
        val hasTimedPause = timerEngine.isManuallyPaused &&
            timerEngine.pauseRemainingSeconds(SystemClock.elapsedRealtime()) > 0L

        if (!timerEngine.isScreenOn || timerEngine.isExerciseActive) return
        if (timerEngine.isManuallyPaused && !hasTimedPause && !forceForTimedPause) return

        tickerJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                val nowMs = SystemClock.elapsedRealtime()
                val settings = repository.settings.value
                val wasPausedBeforeTick = timerEngine.isManuallyPaused
                val result = timerEngine.tick(nowMs, settings.intervalSeconds)

                if (wasPausedBeforeTick && !timerEngine.isManuallyPaused) {
                    syncDistanceMonitorState()
                    publishStateAndNotification(forceNotification = true)
                }

                if (result.deltaScreenSeconds > 0L) {
                    repository.addActiveScreenSeconds(result.deltaScreenSeconds)
                    if (lastAutoResetNotice && timerEngine.elapsedScreenSeconds >= 5L) {
                        lastAutoResetNotice = false
                    }
                }

                if (settings.distanceMonitorEnabled &&
                    distanceController.hasCameraPermission() &&
                    timerEngine.isScreenOn &&
                    !timerEngine.isManuallyPaused &&
                    !timerEngine.isExerciseActive
                ) {
                    secondsSinceDistanceCheck++
                    if (secondsSinceDistanceCheck >= settings.distanceCheckIntervalSeconds) {
                        secondsSinceDistanceCheck = 0
                        distanceController.sampleOnce(
                            minTargetInches = settings.minDistanceInches,
                            calibrationOffsetInches = settings.distanceCalibrationOffsetInches
                        )
                    }
                }

                if (result.reminderTriggered) {
                    triggerBlinkPromptNow()
                    publishStateAndNotification(forceNotification = true)
                } else {
                    val currentElapsed = timerEngine.elapsedScreenSeconds
                    val shouldRefreshNotif =
                        lastNotificationUpdateSec < 0L ||
                            kotlin.math.abs(currentElapsed - lastNotificationUpdateSec) >= 15L ||
                            timerEngine.snoozeRemainingSeconds(nowMs) > 0L ||
                            timerEngine.pauseRemainingSeconds(nowMs) > 0L
                    publishStateAndNotification(forceNotification = shouldRefreshNotif)
                }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun publishStateAndNotification(forceNotification: Boolean) {
        val nowMs = SystemClock.elapsedRealtime()
        val settings = repository.settings.value
        val status = timerEngine.currentStatus(isRunning = isForegroundStarted)
        val elapsed = timerEngine.elapsedScreenSeconds
        val target = settings.intervalSeconds
        val snoozeRemaining = timerEngine.snoozeRemainingSeconds(nowMs)
        val pauseRemaining = timerEngine.pauseRemainingSeconds(nowMs)

        repository.updateMonitorState {
            MonitorUiState(
                status = status,
                elapsedScreenSeconds = elapsed,
                targetSeconds = target,
                isServiceRunning = isForegroundStarted,
                snoozeRemainingSeconds = snoozeRemaining,
                pauseReason = timerEngine.pauseReason,
                pauseRemainingSeconds = pauseRemaining,
                lastAutoResetNotice = lastAutoResetNotice,
                distanceState = latestDistanceState.copy(minTargetInches = settings.minDistanceInches)
            )
        }

        if (forceNotification && isForegroundStarted) {
            lastNotificationUpdateSec = elapsed
            val notification = BlinkNotificationHelper.buildMonitorNotification(
                context = this,
                status = status,
                elapsedSeconds = elapsed,
                targetSeconds = target,
                snoozeRemainingSeconds = snoozeRemaining,
                pauseReason = timerEngine.pauseReason,
                pauseRemainingSeconds = pauseRemaining,
                distanceState = latestDistanceState
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(BlinkNotificationHelper.NOTIFICATION_ID_MONITOR, notification)
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    companion object {
        const val ACTION_START = "com.blinkcare.app.action.START"
        const val ACTION_REFRESH_PERMISSIONS = "com.blinkcare.app.action.REFRESH_PERMISSIONS"
        const val ACTION_STOP = "com.blinkcare.app.action.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.blinkcare.app.action.TOGGLE_PAUSE"
        const val ACTION_PAUSE_MODE = "com.blinkcare.app.action.PAUSE_MODE"
        const val ACTION_RESUME = "com.blinkcare.app.action.RESUME"
        const val ACTION_RESET = "com.blinkcare.app.action.RESET"
        const val ACTION_SKIP = "com.blinkcare.app.action.SKIP"
        const val ACTION_SNOOZE = "com.blinkcare.app.action.SNOOZE"
        const val ACTION_SNOOZE_DISTANCE = "com.blinkcare.app.action.SNOOZE_DISTANCE"
        const val ACTION_CHECK_DISTANCE_NOW = "com.blinkcare.app.action.CHECK_DISTANCE_NOW"
        const val ACTION_QUICK_BLINK_DONE = "com.blinkcare.app.action.QUICK_BLINK_DONE"
        const val ACTION_EXERCISE_STARTED = "com.blinkcare.app.action.EXERCISE_STARTED"
        const val ACTION_EXERCISE_FINISHED = "com.blinkcare.app.action.EXERCISE_FINISHED"
        const val ACTION_TEST_REMINDER = "com.blinkcare.app.action.TEST_REMINDER"
        const val ACTION_TEST_AUTO_OPEN_5S = "com.blinkcare.app.action.TEST_AUTO_OPEN_5S"

        const val EXTRA_EXERCISE_COMPLETED = "extra_exercise_completed"
        const val EXTRA_PAUSE_REASON = "extra_pause_reason"
        const val EXTRA_PAUSE_DURATION_SEC = "extra_pause_duration_sec"
        private const val SNOOZE_DURATION_SECONDS = 300L

        fun start(context: Context) {
            val intent = Intent(context, BlinkMonitorService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pauseForMode(context: Context, reason: PauseReason, durationSeconds: Long? = null) {
            val intent = Intent(context, BlinkMonitorService::class.java).apply {
                action = ACTION_PAUSE_MODE
                putExtra(EXTRA_PAUSE_REASON, reason.name)
                if (durationSeconds != null) {
                    putExtra(EXTRA_PAUSE_DURATION_SEC, durationSeconds)
                }
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun sendAction(context: Context, action: String, exerciseCompleted: Boolean? = null) {
            val intent = Intent(context, BlinkMonitorService::class.java).apply {
                this.action = action
                if (exerciseCompleted != null) {
                    putExtra(EXTRA_EXERCISE_COMPLETED, exerciseCompleted)
                }
            }
            if (action == ACTION_STOP) {
                context.startService(intent)
            } else {
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
