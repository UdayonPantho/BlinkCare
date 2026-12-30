package com.blinkcare.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blinkcare.app.ui.components.AnimatedEyeCanvas
import kotlinx.coroutines.delay

/**
 * Full-screen prompt that opens automatically when the active screen-time timer finishes:
 * "Time to blink 👀" with Start, Snooze 5 min, and Skip.
 */
@Composable
fun BlinkPromptScreen(
    intervalMinutes: Int,
    onStartBreak: () -> Unit,
    onSnooze5Min: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val eyeOpenness = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1800L)
            eyeOpenness.animateTo(0f, tween(320, easing = FastOutSlowInEasing))
            delay(220L)
            eyeOpenness.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = 26.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(0.55f))

        AnimatedEyeCanvas(
            openness = eyeOpenness.value,
            primaryColor = MaterialTheme.colorScheme.primary,
            scleraColor = MaterialTheme.colorScheme.surface,
            outlineColor = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(210.dp)
        )

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = "Time to blink \uD83D\uDC40",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "You've used your phone for $intervalMinutes minutes.\nTake a quick 60-second BlinkCare break to refresh your eyes.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(22.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "60-Second Break Routine",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "1. Slow blinks (15s) · 5 gentle blinks\n" +
                        "2. Squeeze blinks (15s) · light 2s squeeze\n" +
                        "3. Far focus (20s) · look 20 ft (6 m) away\n" +
                        "4. Eye circles (10s) · once each direction",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.weight(0.85f))

        Button(
            onClick = onStartBreak,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                text = "Start 60s Break",
                style = MaterialTheme.typography.titleMedium
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalButton(
                onClick = onSnooze5Min,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Snooze 5 min")
            }

            TextButton(
                onClick = onSkip,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Skip")
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}
