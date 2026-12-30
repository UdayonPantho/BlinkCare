package com.blinkcare.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.blinkcare.app.model.BlinkSettings
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: BlinkSettings,
    hasOverlayPermission: Boolean,
    hasCameraPermission: Boolean,
    onUpdateSettings: ((BlinkSettings) -> BlinkSettings) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onSendTestReminder: () -> Unit,
    onTestAutoOpen5s: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Reminder & Distance Settings",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Reminder Interval Card
        SettingsCard(title = "Reminder Interval") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Remind me after active phone use of",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${settings.intervalMinutes} min",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Slider(
                value = settings.intervalMinutes.toFloat(),
                onValueChange = { value ->
                    val mins = value.roundToInt().coerceIn(1, 60)
                    onUpdateSettings { it.copy(intervalMinutes = mins) }
                },
                valueRange = 1f..60f
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(10, 15, 20, 30, 45, 60).forEach { preset ->
                    FilterChip(
                        selected = settings.intervalMinutes == preset,
                        onClick = { onUpdateSettings { it.copy(intervalMinutes = preset) } },
                        label = { Text("${preset}m") }
                    )
                }
            }
        }

        // 20-Inch Viewing Distance Guard Card
        SettingsCard(title = "20-Inch Viewing Distance Monitor") {
            ToggleSettingRow(
                title = "Always monitor eye-to-screen distance",
                subtitle = "Checks periodically while screen is on and alerts if phone is closer than ${settings.minDistanceInches} inches",
                checked = settings.distanceMonitorEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(distanceMonitorEnabled = enabled) }
                    if (enabled && !hasCameraPermission) {
                        onRequestCameraPermission()
                    }
                }
            )

            if (settings.distanceMonitorEnabled && !hasCameraPermission) {
                FilledTonalButton(
                    onClick = onRequestCameraPermission,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Allow Camera for Distance Monitoring")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Minimum safe viewing distance",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${settings.minDistanceInches} in",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Slider(
                value = settings.minDistanceInches.toFloat(),
                onValueChange = { value ->
                    val inches = value.roundToInt().coerceIn(14, 28)
                    onUpdateSettings { it.copy(minDistanceInches = inches) }
                },
                valueRange = 14f..28f
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(16, 18, 20, 22, 24).forEach { inches ->
                    FilterChip(
                        selected = settings.minDistanceInches == inches,
                        onClick = { onUpdateSettings { it.copy(minDistanceInches = inches) } },
                        label = { Text("${inches}\"") }
                    )
                }
            }

            Text(
                text = "Check frequency",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 3, 5).forEach { sec ->
                    FilterChip(
                        selected = settings.distanceCheckIntervalSeconds == sec,
                        onClick = {
                            onUpdateSettings { it.copy(distanceCheckIntervalSeconds = sec) }
                        },
                        label = { Text("Every ${sec}s") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Distance calibration offset",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val offsetText = when {
                    settings.distanceCalibrationOffsetInches > 0 -> "+${settings.distanceCalibrationOffsetInches}\""
                    else -> "${settings.distanceCalibrationOffsetInches}\""
                }
                Text(
                    text = offsetText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = settings.distanceCalibrationOffsetInches.toFloat(),
                onValueChange = { value ->
                    val offset = value.roundToInt().coerceIn(-4, 4)
                    onUpdateSettings { it.copy(distanceCalibrationOffsetInches = offset) }
                },
                valueRange = -4f..4f,
                steps = 7
            )

            Text(
                text = "Privacy: runs 100% on-device using momentary frames; no photos or video are ever stored.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Daily Goal Card
        SettingsCard(title = "Daily Blink Goal") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Daily 60s BlinkCare breaks goal",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${settings.dailyGoalSessions} / day",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = settings.dailyGoalSessions.toFloat(),
                onValueChange = { value ->
                    val goal = value.roundToInt().coerceIn(2, 20)
                    onUpdateSettings { it.copy(dailyGoalSessions = goal) }
                },
                valueRange = 2f..20f
            )
        }

        // Gentle Alerts & Auto-Open Card
        SettingsCard(title = "Auto-Open & Gentle Alerts") {
            ToggleSettingRow(
                title = "Open BlinkCare automatically when time is up",
                subtitle = "Automatically opens the \"Time to blink \uD83D\uDC40\" prompt over other apps with Start, Snooze 5 min, and Skip",
                checked = settings.autoOpenOnReminder,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(autoOpenOnReminder = enabled) }
                }
            )
            if (settings.autoOpenOnReminder && !hasOverlayPermission) {
                FilledTonalButton(
                    onClick = onRequestOverlayPermission,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Allow Display Over Other Apps")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ToggleSettingRow(
                title = "Gentle notification chime",
                subtitle = "Plays a soft sound for blink breaks and too-close distance alerts",
                checked = settings.soundEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(soundEnabled = enabled) }
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ToggleSettingRow(
                title = "Double-blink vibration",
                subtitle = "Soft haptic pulses for prompts, distance alerts & guided blinks",
                checked = settings.vibrationEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(vibrationEnabled = enabled) }
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
            FilledTonalButton(
                onClick = onTestAutoOpen5s,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.padding(4.dp))
                Text("Test Auto-Open in 5s (Minimizes App)")
            }
            FilledTonalButton(
                onClick = onSendTestReminder,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Preview \"Time to blink \uD83D\uDC40\" Now")
            }
        }

        // Smart Screen-Off Behavior Card
        SettingsCard(title = "Smart Screen-On Tracking") {
            ToggleSettingRow(
                title = "Reset timer after screen-off eye break",
                subtitle = "If your phone stays off for ${settings.longScreenOffResetMinutes}+ min, start a fresh ${settings.intervalMinutes}-min cycle",
                checked = settings.resetOnLongScreenOff,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(resetOnLongScreenOff = enabled) }
                }
            )

            if (settings.resetOnLongScreenOff) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 5, 10).forEach { mins ->
                        FilterChip(
                            selected = settings.longScreenOffResetMinutes == mins,
                            onClick = {
                                onUpdateSettings { it.copy(longScreenOffResetMinutes = mins) }
                            },
                            label = { Text("${mins}m off") }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ToggleSettingRow(
                title = "Auto-resume after phone restart",
                subtitle = "Restart screen-use & distance tracking automatically on boot",
                checked = settings.autoStartOnBoot,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(autoStartOnBoot = enabled) }
                }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
