package com.blinkcare.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.blinkcare.app.service.BlinkMonitorService
import com.blinkcare.app.service.BlinkNotificationHelper
import com.blinkcare.app.ui.screens.BlinkExerciseScreen
import com.blinkcare.app.ui.screens.BlinkPromptScreen
import com.blinkcare.app.ui.screens.DashboardScreen
import com.blinkcare.app.ui.screens.SettingsScreen
import com.blinkcare.app.ui.screens.StatsScreen
import com.blinkcare.app.ui.theme.BlinkCareTheme

private enum class BlinkTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Visibility),
    STATS("Stats", Icons.Rounded.BarChart),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {

    private var openPromptOverlay by mutableStateOf(false)
    private var openExerciseOverlay by mutableStateOf(false)
    private var selectedTab by mutableStateOf(BlinkTab.HOME)
    private var hasNotificationPermission by mutableStateOf(true)
    private var hasOverlayPermission by mutableStateOf(true)
    private var hasCameraPermission by mutableStateOf(false)
    private var isBatteryUnrestricted by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        val repository = (application as BlinkCareApp).repository
        refreshPermissionsState()

        if (!repository.monitorState.value.isServiceRunning) {
            BlinkMonitorService.start(this)
        } else {
            BlinkMonitorService.sendAction(this, BlinkMonitorService.ACTION_REFRESH_PERMISSIONS)
        }

        handleIntent(intent)

        setContent {
            BlinkCareTheme {
                val settings by repository.settings.collectAsStateWithLifecycle()
                val stats by repository.stats.collectAsStateWithLifecycle()
                val monitorState by repository.monitorState.collectAsStateWithLifecycle()

                var exerciseCompletedInOverlay by remember(openExerciseOverlay) {
                    mutableStateOf(false)
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasNotificationPermission = granted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                }

                val cameraPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasCameraPermission = granted
                    if (granted) {
                        BlinkMonitorService.sendAction(
                            this@MainActivity,
                            BlinkMonitorService.ACTION_REFRESH_PERMISSIONS
                        )
                        BlinkMonitorService.sendAction(
                            this@MainActivity,
                            BlinkMonitorService.ACTION_CHECK_DISTANCE_NOW
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    repository.refreshStatsForToday()
                    if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val launchExercise: () -> Unit = {
                    openPromptOverlay = false
                    if (monitorState.isServiceRunning) {
                        BlinkMonitorService.sendAction(
                            this@MainActivity,
                            BlinkMonitorService.ACTION_EXERCISE_STARTED
                        )
                    } else {
                        BlinkNotificationHelper.cancelReminderNotification(this@MainActivity)
                    }
                    openExerciseOverlay = true
                }

                when {
                    openExerciseOverlay -> {
                        BlinkExerciseScreen(
                            intervalMinutes = settings.intervalMinutes,
                            vibrationEnabled = settings.vibrationEnabled,
                            onCompleted = { blinksDone ->
                                exerciseCompletedInOverlay = true
                                repository.recordBlinkSession(
                                    blinksCompleted = blinksDone,
                                    source = "60s BlinkCare Break"
                                )
                                if (monitorState.isServiceRunning) {
                                    BlinkMonitorService.sendAction(
                                        this@MainActivity,
                                        BlinkMonitorService.ACTION_EXERCISE_FINISHED,
                                        exerciseCompleted = true
                                    )
                                } else {
                                    BlinkMonitorService.start(this@MainActivity)
                                }
                            },
                            onCancel = {
                                if (!exerciseCompletedInOverlay && monitorState.isServiceRunning) {
                                    BlinkMonitorService.sendAction(
                                        this@MainActivity,
                                        BlinkMonitorService.ACTION_EXERCISE_FINISHED,
                                        exerciseCompleted = false
                                    )
                                }
                                openExerciseOverlay = false
                            }
                        )
                    }

                    openPromptOverlay -> {
                        BlinkPromptScreen(
                            intervalMinutes = settings.intervalMinutes,
                            onStartBreak = launchExercise,
                            onSnooze5Min = {
                                openPromptOverlay = false
                                BlinkMonitorService.sendAction(
                                    this@MainActivity,
                                    BlinkMonitorService.ACTION_SNOOZE
                                )
                                moveTaskToBack(true)
                            },
                            onSkip = {
                                openPromptOverlay = false
                                BlinkMonitorService.sendAction(
                                    this@MainActivity,
                                    BlinkMonitorService.ACTION_SKIP
                                )
                                moveTaskToBack(true)
                            }
                        )
                    }

                    else -> {
                        MainScaffold(
                            selectedTab = selectedTab,
                            onSelectTab = { selectedTab = it },
                            content = { innerPadding ->
                                when (selectedTab) {
                                    BlinkTab.HOME -> DashboardScreen(
                                        monitorState = monitorState,
                                        settings = settings,
                                        stats = stats,
                                        needsNotificationPermission = !hasNotificationPermission,
                                        needsOverlayPermission = (settings.autoOpenOnReminder || settings.distanceMonitorEnabled) && !hasOverlayPermission,
                                        needsCameraPermission = settings.distanceMonitorEnabled && !hasCameraPermission,
                                        needsBatteryExemption = !isBatteryUnrestricted,
                                        onRequestNotificationPermission = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        },
                                        onRequestOverlayPermission = { openOverlaySettings() },
                                        onRequestCameraPermission = {
                                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                        onRequestBatteryExemption = { openBatteryExemptionSettings() },
                                        onStartTracking = {
                                            if (!hasNotificationPermission &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                            ) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                            BlinkMonitorService.start(this@MainActivity)
                                        },
                                        onStopTracking = {
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_STOP
                                            )
                                        },
                                        onTogglePause = {
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_TOGGLE_PAUSE
                                            )
                                        },
                                        onPauseForMode = { reason, durationSec ->
                                            BlinkMonitorService.pauseForMode(
                                                this@MainActivity,
                                                reason = reason,
                                                durationSeconds = durationSec
                                            )
                                        },
                                        onResumeTracking = {
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_RESUME
                                            )
                                        },
                                        onResetTimer = {
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_RESET
                                            )
                                        },
                                        onCheckDistanceNow = {
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_CHECK_DISTANCE_NOW
                                            )
                                        },
                                        onStartExercise = launchExercise,
                                        modifier = Modifier.padding(innerPadding)
                                    )

                                    BlinkTab.STATS -> StatsScreen(
                                        stats = stats,
                                        settings = settings,
                                        modifier = Modifier.padding(innerPadding)
                                    )

                                    BlinkTab.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        hasOverlayPermission = hasOverlayPermission,
                                        hasCameraPermission = hasCameraPermission,
                                        onUpdateSettings = { repository.updateSettings(it) },
                                        onRequestOverlayPermission = { openOverlaySettings() },
                                        onRequestCameraPermission = {
                                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                        },
                                        onSendTestReminder = {
                                            if (!hasNotificationPermission &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                            ) {
                                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_TEST_REMINDER
                                            )
                                        },
                                        onTestAutoOpen5s = {
                                            BlinkMonitorService.sendAction(
                                                this@MainActivity,
                                                BlinkMonitorService.ACTION_TEST_AUTO_OPEN_5S
                                            )
                                            Toast.makeText(
                                                this@MainActivity,
                                                "Switch to another app — BlinkCare will open in 5s!",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            moveTaskToBack(true)
                                        },
                                        modifier = Modifier.padding(innerPadding)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionsState()
        val repository = (application as BlinkCareApp).repository
        if (repository.monitorState.value.isServiceRunning) {
            BlinkMonitorService.sendAction(this, BlinkMonitorService.ACTION_REFRESH_PERMISSIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(BlinkNotificationHelper.EXTRA_OPEN_EXERCISE, false)) {
            intent.removeExtra(BlinkNotificationHelper.EXTRA_OPEN_EXERCISE)
            openPromptOverlay = false
            openExerciseOverlay = true
            BlinkMonitorService.sendAction(this, BlinkMonitorService.ACTION_EXERCISE_STARTED)
        } else if (intent.getBooleanExtra(BlinkNotificationHelper.EXTRA_OPEN_PROMPT, false)) {
            intent.removeExtra(BlinkNotificationHelper.EXTRA_OPEN_PROMPT)
            if (!openExerciseOverlay) {
                openPromptOverlay = true
            }
        }
    }

    private fun refreshPermissionsState() {
        hasNotificationPermission = checkNotificationPermission()
        hasOverlayPermission = Settings.canDrawOverlays(this)
        hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val powerManager = getSystemService(PowerManager::class.java)
        isBatteryUnrestricted = powerManager?.isIgnoringBatteryOptimizations(packageName) ?: true
    }

    private fun openBatteryExemptionSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    private fun openOverlaySettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun checkNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}

@Composable
private fun MainScaffold(
    selectedTab: BlinkTab,
    onSelectTab: (BlinkTab) -> Unit,
    content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit
) {
    Scaffold(
        bottomBar = {
            NavigationBar {
                BlinkTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { onSelectTab(tab) },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        },
        content = content
    )
}
