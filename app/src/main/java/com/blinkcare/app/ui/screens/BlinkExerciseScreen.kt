package com.blinkcare.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blinkcare.app.domain.BlinkBreakPlan
import com.blinkcare.app.domain.BreakStageType
import com.blinkcare.app.service.BlinkNotificationHelper
import com.blinkcare.app.ui.components.AnimatedEyeCanvas
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full 60-second, 4-stage BlinkCare Break:
 * 1. Slow blinks (15s) — 5 reps: close gently, pause 2s, open.
 * 2. Squeeze blinks (15s) — 4 reps: close, lightly squeeze 2s, relax & open.
 * 3. Far focus (20s) — look ~20 ft (6 m) away and blink naturally.
 * 4. Eye circles (10s) — keep head still, circle eyes once clockwise & once counter-clockwise.
 */
@Composable
fun BlinkExerciseScreen(
    intervalMinutes: Int,
    vibrationEnabled: Boolean,
    onCompleted: (blinksCompleted: Int) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val stages = BlinkBreakPlan.stages

    var stageIndex by remember { mutableIntStateOf(0) }
    var stageElapsedSeconds by remember { mutableIntStateOf(0) }
    var currentRep by remember { mutableIntStateOf(1) }
    var phaseCue by remember { mutableStateOf("Get comfortable & relax your shoulders...") }
    var isPaused by remember { mutableStateOf(false) }
    var isDone by remember { mutableStateOf(false) }
    var completionRecorded by remember { mutableStateOf(false) }

    val eyeOpenness = remember { Animatable(1f) }
    val squeezeAmount = remember { Animatable(0f) }
    val orbitAngle = remember { Animatable(0f) }
    val horizonPulse = remember { Animatable(0f) }
    var gazeX by remember { mutableFloatStateOf(0f) }
    var gazeY by remember { mutableFloatStateOf(0f) }

    val activeStage = stages[stageIndex.coerceIn(0, stages.lastIndex)]
    val totalSecondsPrior = stages.take(stageIndex).sumOf { it.durationSeconds }
    val totalElapsedSeconds = (totalSecondsPrior + stageElapsedSeconds)
        .coerceIn(0, BlinkBreakPlan.TOTAL_DURATION_SECONDS)
    val totalRemainingSeconds = (BlinkBreakPlan.TOTAL_DURATION_SECONDS - totalElapsedSeconds).coerceAtLeast(0)

    // Stage countdown ticker (1s resolution, pauses cleanly when paused)
    LaunchedEffect(stageIndex, isPaused, isDone) {
        if (isPaused || isDone) return@LaunchedEffect
        val targetDuration = stages[stageIndex].durationSeconds
        while (stageElapsedSeconds < targetDuration && !isPaused && !isDone) {
            delay(1000L)
            if (!isPaused && !isDone) {
                stageElapsedSeconds++
            }
        }
        if (!isPaused && !isDone && stageElapsedSeconds >= targetDuration) {
            if (stageIndex < stages.lastIndex) {
                stageIndex++
                stageElapsedSeconds = 0
                currentRep = 1
            } else {
                isDone = true
                if (!completionRecorded) {
                    completionRecorded = true
                    onCompleted(BlinkBreakPlan.TOTAL_BLINKS_LOGGED)
                }
            }
        }
    }

    // Stage-specific smooth visual animation & verbal cues
    LaunchedEffect(stageIndex, isPaused, isDone) {
        if (isPaused || isDone) return@LaunchedEffect

        // Reset animation properties on stage entry
        squeezeAmount.snapTo(0f)
        gazeX = 0f
        gazeY = 0f

        when (stages[stageIndex].type) {
            BreakStageType.SLOW_BLINKS -> {
                // 5 reps × 3.0s = 15s (close 0.45s -> pause closed 2.0s -> open 0.55s)
                for (rep in currentRep..5) {
                    if (isPaused || isDone) break
                    currentRep = rep
                    phaseCue = "Close your eyes gently..."
                    eyeOpenness.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
                    if (isPaused) break

                    phaseCue = "Pause closed · 2 seconds"
                    if (vibrationEnabled) BlinkNotificationHelper.triggerSoftBlinkTick(context)
                    delay(1000L)
                    if (isPaused) break
                    phaseCue = "Pause closed · 1 second"
                    delay(1000L)
                    if (isPaused) break

                    phaseCue = "Open slowly & relax"
                    eyeOpenness.animateTo(1f, tween(550, easing = FastOutSlowInEasing))
                }
            }

            BreakStageType.SQUEEZE_BLINKS -> {
                // 4 reps × 3.75s = 15s (close 0.45s -> light squeeze 2.0s -> relax & open 1.3s)
                for (rep in currentRep..4) {
                    if (isPaused || isDone) break
                    currentRep = rep
                    phaseCue = "Close your eyelids..."
                    eyeOpenness.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
                    if (isPaused) break

                    phaseCue = "Lightly squeeze lids · 2s (gentle!)"
                    if (vibrationEnabled) BlinkNotificationHelper.triggerSoftBlinkTick(context)
                    squeezeAmount.animateTo(1f, tween(350))
                    delay(1650L)
                    if (isPaused) break

                    phaseCue = "Relax & open softly"
                    squeezeAmount.animateTo(0f, tween(300))
                    eyeOpenness.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
                    delay(400L)
                }
            }

            BreakStageType.FAR_FOCUS -> {
                eyeOpenness.animateTo(1f, tween(350))
                phaseCue = "Look ~20 feet (6 m) away & blink naturally"
                if (vibrationEnabled) BlinkNotificationHelper.triggerSoftBlinkTick(context)
                while (!isPaused && !isDone && stageIndex == 2) {
                    horizonPulse.snapTo(0f)
                    horizonPulse.animateTo(1f, tween(2500, easing = LinearEasing))
                    // Subtle natural blink cue every other cycle
                    eyeOpenness.animateTo(0.15f, tween(180))
                    eyeOpenness.animateTo(1f, tween(220))
                }
            }

            BreakStageType.EYE_CIRCLES -> {
                eyeOpenness.animateTo(1f, tween(300))
                // First 5s: smooth clockwise circle
                if (stageElapsedSeconds < 5) {
                    currentRep = 1
                    phaseCue = "Keep head still · Circle eyes clockwise"
                    if (vibrationEnabled) BlinkNotificationHelper.triggerSoftBlinkTick(context)
                    orbitAngle.snapTo(-PI.toFloat() / 2f)
                    orbitAngle.animateTo(
                        targetValue = (-PI.toFloat() / 2f) + (2f * PI.toFloat()),
                        animationSpec = tween(durationMillis = 4800, easing = LinearEasing)
                    ) {
                        gazeX = cos(value.toDouble()).toFloat()
                        gazeY = sin(value.toDouble()).toFloat()
                    }
                }
                if (!isPaused && !isDone && stageIndex == 3) {
                    // Next 5s: smooth counter-clockwise circle
                    currentRep = 2
                    phaseCue = "Keep head still · Circle counter-clockwise"
                    if (vibrationEnabled) BlinkNotificationHelper.triggerSoftBlinkTick(context)
                    orbitAngle.snapTo(-PI.toFloat() / 2f)
                    orbitAngle.animateTo(
                        targetValue = (-PI.toFloat() / 2f) - (2f * PI.toFloat()),
                        animationSpec = tween(durationMillis = 4800, easing = LinearEasing)
                    ) {
                        gazeX = cos(value.toDouble()).toFloat()
                        gazeY = sin(value.toDouble()).toFloat()
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "60-Second BlinkCare Break",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!isDone) {
                    Text(
                        text = "${totalRemainingSeconds}s remaining",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close break"
                )
            }
        }

        if (!isDone) {
            Spacer(modifier = Modifier.height(10.dp))

            // 4-stage stepper pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                stages.forEachIndexed { idx, spec ->
                    val isCurrent = idx == stageIndex
                    val isComplete = idx < stageIndex
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            isCurrent -> MaterialTheme.colorScheme.primary
                            isComplete -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${spec.stepNumber}. ${spec.shortLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    isCurrent -> MaterialTheme.colorScheme.onPrimary
                                    isComplete -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                text = "${spec.durationSeconds}s",
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    isCurrent -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                    isComplete -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.45f))

            // Animated Eye Visual tailored to each stage
            AnimatedEyeCanvas(
                openness = eyeOpenness.value,
                squeezeAmount = squeezeAmount.value,
                gazeOffsetX = gazeX,
                gazeOffsetY = gazeY,
                showOrbitGuide = activeStage.type == BreakStageType.EYE_CIRCLES,
                showHorizonRings = activeStage.type == BreakStageType.FAR_FOCUS,
                horizonPulse = horizonPulse.value,
                primaryColor = MaterialTheme.colorScheme.primary,
                scleraColor = MaterialTheme.colorScheme.surface,
                outlineColor = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(240.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            val stageLeft = (activeStage.durationSeconds - stageElapsedSeconds).coerceAtLeast(0)
            val repBadge = when (activeStage.type) {
                BreakStageType.SLOW_BLINKS -> "Rep $currentRep of 5 · ${stageLeft}s"
                BreakStageType.SQUEEZE_BLINKS -> "Rep $currentRep of 4 · ${stageLeft}s"
                BreakStageType.FAR_FOCUS -> "${stageLeft}s left"
                BreakStageType.EYE_CIRCLES -> if (currentRep == 1) "Clockwise · ${stageLeft}s" else "Counter-clockwise · ${stageLeft}s"
            }

            Text(
                text = "${activeStage.stepNumber}. ${activeStage.title}",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = repBadge,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (isPaused) "Paused · resume whenever ready" else phaseCue,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            LinearProgressIndicator(
                progress = {
                    totalElapsedSeconds.toFloat() / BlinkBreakPlan.TOTAL_DURATION_SECONDS.toFloat()
                },
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
            )

            Spacer(modifier = Modifier.height(18.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                )
            ) {
                Text(
                    text = activeStage.instruction,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(16.dp)
                )
            }

            Spacer(modifier = Modifier.weight(0.75f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { isPaused = !isPaused },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isPaused) "Resume" else "Pause")
                }

                Button(
                    onClick = {
                        if (stageIndex < stages.lastIndex) {
                            stageIndex++
                            stageElapsedSeconds = 0
                            currentRep = 1
                        } else {
                            if (!completionRecorded) {
                                completionRecorded = true
                                onCompleted(BlinkBreakPlan.TOTAL_BLINKS_LOGGED)
                            }
                            isDone = true
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (stageIndex < stages.lastIndex) "Next Step" else "Finish")
                }
            }
        } else {
            Spacer(modifier = Modifier.weight(0.6f))
            Box(
                modifier = Modifier
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "BlinkCare Break Complete!",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Slow blinks, squeeze blinks, 20 ft far focus, and eye circles done.\nYour $intervalMinutes-minute screen timer has been reset.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}
