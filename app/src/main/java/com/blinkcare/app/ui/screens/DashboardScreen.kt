package com.blinkcare.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blinkcare.app.model.BlinkSettings
import com.blinkcare.app.model.BlinkStats
import com.blinkcare.app.model.MonitorStatus
import com.blinkcare.app.model.MonitorUiState
import com.blinkcare.app.model.PauseReason
import com.blinkcare.app.ui.theme.AmberWarm
import com.blinkcare.app.ui.theme.CoralGentle

@Composable
fun DashboardScreen(
    monitorState: MonitorUiState,
    settings: BlinkSettings,
    stats: BlinkStats,
    needsNotificationPermission: Boolean,
    needsOverlayPermission: Boolean,
    needsCameraPermission: Boolean,
    needsBatteryExemption: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onStartTracking: () -> Unit,
    onStopTracking: () -> Unit,
    onTogglePause: () -> Unit,
    onPauseForMode: (PauseReason, Long?) -> Unit,
    onResumeTracking: () -> Unit,
    onResetTimer: () -> Unit,
    onCheckDistanceNow: () -> Unit,
    onStartExercise: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val animatedProgress by animateFloatAsState(
        targetValue = monitorState.progressFraction,
        animationSpec = tween(durationMillis = 450),
        label = "timerProgress"
    )
    var pendingPauseReason by remember { mutableStateOf<PauseReason?>(null) }

    // Duration picker dialog for Driving / Gaming / Meeting pause modes
    pendingPauseReason?.let { reason ->
        AlertDialog(
            onDismissRequest = { pendingPauseReason = null },
            title = { Text("Pause for ${reason.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "How long should blink & distance reminders stay paused?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    listOf(
                        "30 minutes" to 30 * 60L,
                        "1 hour" to 60 * 60L,
                        "2 hours" to 120 * 60L,
                        "Until I resume" to null
                    ).forEach { (label, seconds) ->
                        FilledTonalButton(
                            onClick = {
                                onPauseForMode(reason, seconds)
                                pendingPauseReason = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingPauseReason = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "BlinkCare",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Every ${settings.intervalMinutes} min · Keep ${settings.minDistanceInches}+ in away",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusPill(
                status = monitorState.status,
                pauseReason = monitorState.pauseReason
            )
        }

        // Notification permission helper (Android 13+)
        if (needsNotificationPermission) {
            PermissionHelperCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Allow Blink Reminders",
                description = "Required on Android 13+ to show gentle ${settings.intervalMinutes}-min prompts.",
                buttonLabel = "Allow",
                onClick = onRequestNotificationPermission
            )
        }

        // Overlay permission helper
        if (needsOverlayPermission) {
            PermissionHelperCard(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                title = "Allow Floating Prompts",
                description = "Shows the small \"Time to blink \uD83D\uDC40\" prompt and 20-inch distance pill over other apps.",
                buttonLabel = "Enable",
                onClick = onRequestOverlayPermission
            )
        }

        // Camera permission helper for always-on 20-inch distance monitoring
        if (needsCameraPermission) {
            PermissionHelperCard(
                icon = Icons.Rounded.CameraAlt,
                title = "Enable ${settings.minDistanceInches}-Inch Distance Guard",
                description = "Uses momentary on-device front-camera checks (no photos saved) to keep your phone ${settings.minDistanceInches}+ inches away.",
                buttonLabel = "Allow",
                onClick = onRequestCameraPermission
            )
        }

        // Battery optimization exemption helper so Android never stops background monitoring
        if (needsBatteryExemption) {
            PermissionHelperCard(
                icon = Icons.Rounded.BatteryChargingFull,
                title = "Keep Running in Background",
                description = "Prevents Android from stopping the 20-inch distance monitor when using other apps.",
                buttonLabel = "Allow",
                onClick = onRequestBatteryExemption
            )
        }

        // Active Driving / Gaming / Meeting pause banner
        if (monitorState.status == MonitorStatus.PAUSED_MANUAL && monitorState.pauseReason != PauseReason.NONE) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (monitorState.pauseReason == PauseReason.MANUAL) {
                                "Reminders Paused"
                            } else {
                                "Paused for ${monitorState.pauseReason.label}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        val detail = if (monitorState.pauseRemainingSeconds > 0L) {
                            "Auto-resumes in ${formatHoursMinutes(monitorState.pauseRemainingSeconds)}"
                        } else {
                            "Paused until you tap Resume"
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                    Button(
                        onClick = onResumeTracking,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Resume")
                    }
                }
            }
        }

        // Auto-reset notice after screen-off break
        if (monitorState.lastAutoResetNotice) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = "Welcome back! Your timer reset automatically after your screen-off eye break.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    textAlign = TextAlign.Center
                )
            }
        }

        // Main Countdown Ring Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(214.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                    val activeColor = if (monitorState.status == MonitorStatus.REMINDER_DUE) {
                        AmberWarm
                    } else {
                        MaterialTheme.colorScheme.primary
                    }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 14.dp.toPx()
                        val inset = strokeWidth / 2f
                        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                        val topLeft = Offset(inset, inset)

                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )

                        drawArc(
                            color = activeColor,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedProgress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formatMmSs(monitorState.remainingSeconds),
                            style = MaterialTheme.typography.displayMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = when {
                                monitorState.status == MonitorStatus.REMINDER_DUE -> "Time to blink \uD83D\uDC40"
                                monitorState.snoozeRemainingSeconds > 0L -> "Snoozed reminder"
                                monitorState.isServiceRunning ->
                                    "Active ${formatMmSs(monitorState.elapsedScreenSeconds)} / ${formatMmSs(monitorState.targetSeconds)}"
                                else -> "Tap Start to track screen use"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                if (!monitorState.isServiceRunning) {
                    Button(
                        onClick = onStartTracking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Start Screen-Use Tracking",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onTogglePause,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            val isPaused = monitorState.status == MonitorStatus.PAUSED_MANUAL
                            Icon(
                                imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isPaused) "Resume" else "Pause")
                        }

                        OutlinedButton(
                            onClick = onResetTimer,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reset")
                        }

                        OutlinedButton(
                            onClick = onStopTracking,
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop tracking",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Counts active screen time only · auto-resets after ${settings.longScreenOffResetMinutes}m screen off.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Live 20-Inch Viewing Distance Monitor Card
        val dist = monitorState.distanceState
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (dist.isTooClose) {
                    CoralGentle.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (dist.isTooClose) CoralGentle.copy(alpha = 0.25f)
                                else MaterialTheme.colorScheme.primaryContainer
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Straighten,
                            contentDescription = null,
                            tint = if (dist.isTooClose) CoralGentle else MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        val headline = when {
                            !settings.distanceMonitorEnabled -> "Distance Guard Off"
                            needsCameraPermission -> "Camera Permission Needed"
                            dist.isSnoozed -> "Distance Alerts Snoozed"
                            dist.isTooClose && dist.currentDistanceInches != null ->
                                "Too Close · ${dist.currentDistanceInches.toInt()}\" (< ${settings.minDistanceInches}\")"
                            dist.currentDistanceInches != null ->
                                "Safe Distance · ${dist.currentDistanceInches.toInt()}\" \u2713"
                            dist.isCameraBusy -> "Camera Busy"
                            dist.isNoFaceDetected -> "Looking for Face..."
                            else -> "Monitoring ${settings.minDistanceInches}\"+ Distance"
                        }
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (dist.isTooClose) CoralGentle else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = when {
                                dist.isTooClose ->
                                    "Move phone back to ${settings.minDistanceInches}+ in (~50 cm) · reminds every 12s"
                                !dist.statusDetail.isNullOrBlank() -> dist.statusDetail
                                else ->
                                    "Checks every ${settings.distanceCheckIntervalSeconds}s on-device · Goal: ≥ ${settings.minDistanceInches} in"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (settings.distanceMonitorEnabled && !needsCameraPermission) {
                        IconButton(onClick = onCheckDistanceNow) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Check distance now",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Live visual distance gauge (0" -> 30")
                dist.currentDistanceInches?.let { inches ->
                    val ratio = (inches / 30f).coerceIn(0.05f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = if (dist.isTooClose) CoralGentle else MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Too close",
                                style = MaterialTheme.typography.labelMedium,
                                color = CoralGentle
                            )
                            Text(
                                text = "Target: ${settings.minDistanceInches}\"+",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "30\"",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Quick Pause Modes (Driving, Gaming, Meeting)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Quick Pause Modes",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Triple(PauseReason.DRIVING, "Driving", Icons.Rounded.DirectionsCar),
                        Triple(PauseReason.GAMING, "Gaming", Icons.Rounded.SportsEsports),
                        Triple(PauseReason.MEETING, "Meeting", Icons.Rounded.Groups)
                    ).forEach { (reason, label, icon) ->
                        val selected = monitorState.status == MonitorStatus.PAUSED_MANUAL &&
                            monitorState.pauseReason == reason
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (selected) {
                                    onResumeTracking()
                                } else {
                                    pendingPauseReason = reason
                                }
                            },
                            modifier = Modifier.weight(1f),
                            leadingIcon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }
            }
        }

        // 60-Second Guided BlinkCare Break CTA Card
        Card(
            onClick = onStartExercise,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RemoveRedEye,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (monitorState.status == MonitorStatus.REMINDER_DUE) {
                            "Time to blink \uD83D\uDC40 · Start 60s Break"
                        } else {
                            "60-Second BlinkCare Break"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "1. Slow blinks (15s) · 2. Squeeze (15s) · 3. Far focus (20s) · 4. Eye circles (10s)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.84f)
                    )
                }
            }
        }

        // Today's Glance Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricMiniCard(
                title = "Today",
                value = "${stats.todaySessions}/${settings.dailyGoalSessions}",
                subtitle = "breaks",
                icon = Icons.Rounded.Visibility,
                progress = (stats.todaySessions.toFloat() / settings.dailyGoalSessions.coerceAtLeast(1))
                    .coerceIn(0f, 1f),
                modifier = Modifier.weight(1f)
            )
            MetricMiniCard(
                title = "Streak",
                value = "${stats.currentStreakDays}d",
                subtitle = "best ${stats.bestStreakDays}d",
                icon = Icons.Rounded.LocalFireDepartment,
                iconTint = AmberWarm,
                modifier = Modifier.weight(1f)
            )
            MetricMiniCard(
                title = "Screen",
                value = formatHoursMinutes(stats.todayScreenOnSeconds),
                subtitle = "active today",
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun PermissionHelperCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(buttonLabel)
            }
        }
    }
}

@Composable
private fun StatusPill(status: MonitorStatus, pauseReason: PauseReason) {
    val (label, containerColor, contentColor) = when (status) {
        MonitorStatus.ACTIVE_SCREEN_ON -> Triple(
            "Tracking",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        MonitorStatus.REMINDER_DUE -> Triple(
            "Blink Due",
            AmberWarm.copy(alpha = 0.22f),
            AmberWarm
        )
        MonitorStatus.PAUSED_MANUAL -> Triple(
            if (pauseReason != PauseReason.NONE && pauseReason != PauseReason.MANUAL) pauseReason.label else "Paused",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        MonitorStatus.PAUSED_SCREEN_OFF -> Triple(
            "Screen Off",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        MonitorStatus.EXERCISE_IN_PROGRESS -> Triple(
            "On Break",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        MonitorStatus.STOPPED -> Triple(
            "Off",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(contentColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}

@Composable
private fun MetricMiniCard(
    title: String,
    value: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    iconTint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
    progress: Float? = null
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (progress != null) {
                Spacer(modifier = Modifier.height(2.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

fun formatMmSs(totalSeconds: Long): String {
    val clamped = totalSeconds.coerceAtLeast(0L)
    val mins = clamped / 60L
    val secs = clamped % 60L
    return String.format("%02d:%02d", mins, secs)
}

fun formatHoursMinutes(totalSeconds: Long): String {
    val clamped = totalSeconds.coerceAtLeast(0L)
    val hours = clamped / 3600L
    val mins = (clamped % 3600L) / 60L
    return when {
        hours > 0L -> "${hours}h ${mins}m"
        mins > 0L -> "${mins}m"
        else -> "${clamped}s"
    }
}
