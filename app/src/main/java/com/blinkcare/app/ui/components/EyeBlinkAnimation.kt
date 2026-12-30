package com.blinkcare.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath

/**
 * Draws a soothing, fluidly animated stylized eye supporting all 4 stages of the
 * 60-second BlinkCare break:
 * - Slow blinks (`openness` 1f -> 0f -> 1f)
 * - Squeeze blinks (`squeezeAmount` 0f..1f adds subtle gentle tension arcs)
 * - Far focus (`showHorizonRings` + `horizonPulse` renders expanding 20 ft focal rings)
 * - Eye circles (`gazeOffsetX`, `gazeOffsetY` smoothly orbits the iris and a guide dot)
 */
@Composable
fun AnimatedEyeCanvas(
    openness: Float,
    primaryColor: Color,
    scleraColor: Color,
    outlineColor: Color,
    modifier: Modifier = Modifier,
    squeezeAmount: Float = 0f,
    gazeOffsetX: Float = 0f,
    gazeOffsetY: Float = 0f,
    showOrbitGuide: Boolean = false,
    showHorizonRings: Boolean = false,
    horizonPulse: Float = 0f
) {
    val clampedOpenness = openness.coerceIn(0f, 1f)
    val clampedSqueeze = squeezeAmount.coerceIn(0f, 1f)

    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val eyeHalfWidth = size.width * 0.38f
        val maxHalfHeight = size.height * 0.25f

        // Ambient breathing halo or 20 ft Far Focus expanding rings
        if (showHorizonRings) {
            val baseRadius = size.minDimension * 0.26f
            for (ring in 0..2) {
                val progress = (horizonPulse + ring * 0.33f) % 1f
                val radius = baseRadius + progress * (size.minDimension * 0.22f)
                val alpha = (1f - progress) * 0.32f
                drawCircle(
                    color = primaryColor.copy(alpha = alpha),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = size.minDimension * 0.012f)
                )
            }
        } else {
            val haloRadius = size.minDimension * (0.42f + (1f - clampedOpenness) * 0.04f)
            drawCircle(
                color = primaryColor.copy(alpha = 0.09f + (1f - clampedOpenness) * 0.06f),
                radius = haloRadius,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.14f),
                radius = haloRadius * 0.78f,
                center = Offset(cx, cy)
            )
        }

        // Optional Eye Circles orbital track & moving target dot
        if (showOrbitGuide) {
            val orbitRadius = size.minDimension * 0.43f
            drawCircle(
                color = primaryColor.copy(alpha = 0.22f),
                radius = orbitRadius,
                center = Offset(cx, cy),
                style = Stroke(width = size.minDimension * 0.014f)
            )
            val dotCenter = Offset(
                cx + gazeOffsetX.coerceIn(-1f, 1f) * orbitRadius,
                cy + gazeOffsetY.coerceIn(-1f, 1f) * orbitRadius
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.25f),
                radius = size.minDimension * 0.055f,
                center = dotCenter
            )
            drawCircle(
                color = primaryColor,
                radius = size.minDimension * 0.032f,
                center = dotCenter
            )
        }

        val leftX = cx - eyeHalfWidth
        val rightX = cx + eyeHalfWidth

        val closedSmileDrop = maxHalfHeight * (0.34f + clampedSqueeze * 0.18f)
        val upperControlY = cy - maxHalfHeight * 1.45f * clampedOpenness +
            (1f - clampedOpenness) * closedSmileDrop
        val lowerControlY = cy + maxHalfHeight * 1.45f * clampedOpenness +
            (1f - clampedOpenness) * closedSmileDrop

        val eyeShape = Path().apply {
            moveTo(leftX, cy)
            quadraticTo(cx, upperControlY, rightX, cy)
            quadraticTo(cx, lowerControlY, leftX, cy)
            close()
        }

        if (clampedOpenness > 0.04f) {
            drawPath(path = eyeShape, color = scleraColor)

            clipPath(eyeShape) {
                val irisRadius = maxHalfHeight * 0.70f
                val maxShiftX = eyeHalfWidth * 0.34f
                val maxShiftY = maxHalfHeight * 0.32f
                val irisCenter = Offset(
                    cx + gazeOffsetX.coerceIn(-1f, 1f) * maxShiftX,
                    cy + gazeOffsetY.coerceIn(-1f, 1f) * maxShiftY
                )

                drawCircle(
                    color = primaryColor,
                    radius = irisRadius,
                    center = irisCenter
                )
                drawCircle(
                    color = primaryColor.copy(alpha = 0.55f),
                    radius = irisRadius * 0.76f,
                    center = irisCenter
                )
                drawCircle(
                    color = Color(0xFF0A1F1E),
                    radius = irisRadius * 0.42f,
                    center = irisCenter
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.90f),
                    radius = irisRadius * 0.18f,
                    center = Offset(
                        irisCenter.x + irisRadius * 0.28f,
                        irisCenter.y - irisRadius * 0.26f
                    )
                )
            }
        }

        // Upper lid stroke (slightly bolder during gentle squeeze)
        val upperLidPath = Path().apply {
            moveTo(leftX, cy)
            quadraticTo(cx, upperControlY, rightX, cy)
        }
        drawPath(
            path = upperLidPath,
            color = outlineColor,
            style = Stroke(
                width = size.minDimension * (0.026f + clampedSqueeze * 0.012f),
                cap = StrokeCap.Round
            )
        )

        // Lower lid stroke
        val lowerLidPath = Path().apply {
            moveTo(leftX, cy)
            quadraticTo(cx, lowerControlY, rightX, cy)
        }
        drawPath(
            path = lowerLidPath,
            color = outlineColor.copy(alpha = 0.45f + 0.55f * clampedOpenness),
            style = Stroke(width = size.minDimension * 0.018f, cap = StrokeCap.Round)
        )

        // Gentle squeeze expression arcs near outer corners during Stage 2 Squeeze Blinks
        if (clampedSqueeze > 0.05f) {
            val squeezeAlpha = clampedSqueeze * 0.65f
            val cornerOffset = size.minDimension * 0.055f
            val lineLen = size.minDimension * 0.05f
            for (side in listOf(-1f, 1f)) {
                val baseX = if (side < 0f) leftX - cornerOffset * 0.4f else rightX + cornerOffset * 0.4f
                drawLine(
                    color = primaryColor.copy(alpha = squeezeAlpha),
                    start = Offset(baseX, cy - lineLen * 0.55f),
                    end = Offset(baseX + side * lineLen, cy - lineLen * 1.05f),
                    strokeWidth = size.minDimension * 0.016f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = primaryColor.copy(alpha = squeezeAlpha),
                    start = Offset(baseX, cy + lineLen * 0.55f),
                    end = Offset(baseX + side * lineLen, cy + lineLen * 1.05f),
                    strokeWidth = size.minDimension * 0.016f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
