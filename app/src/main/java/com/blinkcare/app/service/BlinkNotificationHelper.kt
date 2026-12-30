package com.blinkcare.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.blinkcare.app.MainActivity
import com.blinkcare.app.R
import com.blinkcare.app.model.DistanceUiState
import com.blinkcare.app.model.MonitorStatus
import com.blinkcare.app.model.PauseReason

object BlinkNotificationHelper {

    const val CHANNEL_MONITOR = "blink_care_monitor"
    const val CHANNEL_REMINDER = "blink_care_reminder"
    const val CHANNEL_DISTANCE = "blink_care_distance"

    const val NOTIFICATION_ID_MONITOR = 1001
    const val NOTIFICATION_ID_REMINDER = 1002
    const val NOTIFICATION_ID_DISTANCE = 1003

    const val EXTRA_OPEN_EXERCISE = "extra_open_exercise"
    const val EXTRA_OPEN_PROMPT = "extra_open_prompt"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val monitorChannel = NotificationChannel(
            CHANNEL_MONITOR,
            "Screen-Use & Distance Tracker",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent ongoing indicator showing active screen time and 20-inch distance status."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val reminderChannel = NotificationChannel(
            CHANNEL_REMINDER,
            "Blink Reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Gentle eye-care alerts reminding you to take a 60-second BlinkCare break."
            enableVibration(false)
            setSound(null, null)
            setShowBadge(true)
        }

        val distanceChannel = NotificationChannel(
            CHANNEL_DISTANCE,
            "Viewing Distance Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when your phone is held closer than 20 inches."
            enableVibration(false)
            setSound(null, null)
            setShowBadge(false)
        }

        manager.createNotificationChannel(monitorChannel)
        manager.createNotificationChannel(reminderChannel)
        manager.createNotificationChannel(distanceChannel)
    }

    fun buildMonitorNotification(
        context: Context,
        status: MonitorStatus,
        elapsedSeconds: Long,
        targetSeconds: Long,
        snoozeRemainingSeconds: Long,
        pauseReason: PauseReason,
        pauseRemainingSeconds: Long,
        distanceState: DistanceUiState
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openExerciseIntent = PendingIntent.getActivity(
            context,
            11,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_EXERCISE, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val togglePauseIntent = PendingIntent.getService(
            context,
            12,
            Intent(context, BlinkMonitorService::class.java).apply {
                action = BlinkMonitorService.ACTION_TOGGLE_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resetIntent = PendingIntent.getService(
            context,
            13,
            Intent(context, BlinkMonitorService::class.java).apply {
                action = BlinkMonitorService.ACTION_RESET
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val remaining = (targetSeconds - elapsedSeconds).coerceAtLeast(0L)
        val title = when (status) {
            MonitorStatus.ACTIVE_SCREEN_ON -> {
                if (snoozeRemainingSeconds > 0L) {
                    "Snoozed · Time to blink in ${formatCompact(snoozeRemainingSeconds)}"
                } else {
                    "Next blink break in ${formatCompact(remaining)}"
                }
            }
            MonitorStatus.PAUSED_SCREEN_OFF -> "Paused (screen off)"
            MonitorStatus.PAUSED_MANUAL -> {
                val modeLabel = if (pauseReason != PauseReason.NONE && pauseReason != PauseReason.MANUAL) {
                    "Paused · ${pauseReason.label}"
                } else {
                    "Reminders paused"
                }
                if (pauseRemainingSeconds > 0L) {
                    "$modeLabel (${formatCompact(pauseRemainingSeconds)} left)"
                } else {
                    modeLabel
                }
            }
            MonitorStatus.EXERCISE_IN_PROGRESS -> "BlinkCare 60s break in progress"
            MonitorStatus.REMINDER_DUE -> "Time to blink \uD83D\uDC40"
            MonitorStatus.STOPPED -> "BlinkCare stopped"
        }

        val distanceSuffix = when {
            !distanceState.isMonitoringActive -> ""
            distanceState.isTooClose && distanceState.currentDistanceInches != null ->
                " · Too close (${distanceState.currentDistanceInches.toInt()} in)"
            distanceState.currentDistanceInches != null ->
                " · ${distanceState.currentDistanceInches.toInt()} in"
            else -> " · 20 in guard on"
        }

        val text = "Screen: ${formatCompact(elapsedSeconds)} / ${formatCompact(targetSeconds)}$distanceSuffix"
        val pauseLabel = if (status == MonitorStatus.PAUSED_MANUAL) "Resume" else "Pause"

        val maxProgress = targetSeconds.coerceAtLeast(1L).toInt()
        val currentProgress = elapsedSeconds.coerceIn(0L, targetSeconds).toInt()

        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_eye_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setProgress(maxProgress, currentProgress, false)
            .addAction(0, "Start Break", openExerciseIntent)
            .addAction(0, pauseLabel, togglePauseIntent)
            .addAction(0, "Reset", resetIntent)
            .build()
    }

    fun showBlinkReminderNotification(
        context: Context,
        intervalMinutes: Int,
        soundEnabled: Boolean,
        vibrationEnabled: Boolean,
        autoOpenApp: Boolean = true
    ) {
        ensureChannels(context)

        val promptIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(EXTRA_OPEN_PROMPT, true)
        }

        val exerciseIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(EXTRA_OPEN_EXERCISE, true)
        }

        val openPromptPendingIntent = PendingIntent.getActivity(
            context,
            19,
            promptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val startBreakIntent = PendingIntent.getActivity(
            context,
            20,
            exerciseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = PendingIntent.getService(
            context,
            22,
            Intent(context, BlinkMonitorService::class.java).apply {
                action = BlinkMonitorService.ACTION_SNOOZE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val skipIntent = PendingIntent.getService(
            context,
            23,
            Intent(context, BlinkMonitorService::class.java).apply {
                action = BlinkMonitorService.ACTION_SKIP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_eye_notification)
            .setContentTitle("Time to blink \uD83D\uDC40")
            .setContentText("$intervalMinutes min of screen time · Take a 60s BlinkCare break.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "You've been looking at your phone for $intervalMinutes minutes. " +
                        "Start your 60-second BlinkCare break: Slow blinks, Squeeze blinks, Far focus (20 ft), and Eye circles."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openPromptPendingIntent)
            .addAction(0, "Start", startBreakIntent)
            .addAction(0, "Snooze 5 min", snoozeIntent)
            .addAction(0, "Skip", skipIntent)

        if (autoOpenApp) {
            builder.setFullScreenIntent(openPromptPendingIntent, true)
        }

        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID_REMINDER, builder.build())

        triggerGentleAlert(
            context = context,
            soundEnabled = soundEnabled,
            vibrationEnabled = vibrationEnabled
        )
    }

    fun showDistanceWarningNotification(
        context: Context,
        currentInches: Float,
        minTargetInches: Int,
        nudgeNow: Boolean,
        soundEnabled: Boolean,
        vibrationEnabled: Boolean
    ) {
        ensureChannels(context)

        val openAppIntent = PendingIntent.getActivity(
            context,
            30,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeDistanceIntent = PendingIntent.getService(
            context,
            31,
            Intent(context, BlinkMonitorService::class.java).apply {
                action = BlinkMonitorService.ACTION_SNOOZE_DISTANCE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rounded = currentInches.toInt().coerceAtLeast(1)
        val notification = NotificationCompat.Builder(context, CHANNEL_DISTANCE)
            .setSmallIcon(R.drawable.ic_eye_notification)
            .setContentTitle("\u26A0\uFE0F Hold your phone farther (${rounded}\")")
            .setContentText("Move back to at least $minTargetInches inches (~50 cm) from your eyes.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(!nudgeNow)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Snooze 10m", snoozeDistanceIntent)
            .build()

        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID_DISTANCE, notification)

        if (nudgeNow) {
            triggerGentleAlert(
                context = context,
                soundEnabled = soundEnabled,
                vibrationEnabled = vibrationEnabled
            )
        }
    }

    fun cancelReminderNotification(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.cancel(NOTIFICATION_ID_REMINDER)
    }

    fun cancelDistanceNotification(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.cancel(NOTIFICATION_ID_DISTANCE)
    }

    fun openBlinkPromptActivity(context: Context): Boolean {
        return runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                putExtra(EXTRA_OPEN_PROMPT, true)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openExerciseActivity(context: Context): Boolean {
        return runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                putExtra(EXTRA_OPEN_EXERCISE, true)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun triggerGentleAlert(
        context: Context,
        soundEnabled: Boolean,
        vibrationEnabled: Boolean
    ) {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL

        if (vibrationEnabled && ringerMode != AudioManager.RINGER_MODE_SILENT) {
            triggerGentleDoubleBlinkVibration(context)
        }

        if (soundEnabled && ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            playGentleNotificationChime(context)
        }
    }

    fun triggerSoftBlinkTick(context: Context) {
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(25L, 65))
        }
    }

    private fun triggerGentleDoubleBlinkVibration(context: Context) {
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        val timings = longArrayOf(0L, 90L, 140L, 110L)
        val amplitudes = intArrayOf(0, 95, 0, 125)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            vibrator.vibrate(effect)
        }
    }

    private fun playGentleNotificationChime(context: Context) {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
            val ringtone = RingtoneManager.getRingtone(context, uri) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ringtone.volume = 0.65f
            }
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            ringtone.play()
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(VibratorManager::class.java)
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    fun formatCompact(totalSeconds: Long): String {
        val clamped = totalSeconds.coerceAtLeast(0L)
        val mins = clamped / 60L
        val secs = clamped % 60L
        return if (mins > 0L) {
            String.format("%dm %02ds", mins, secs)
        } else {
            "${secs}s"
        }
    }
}
