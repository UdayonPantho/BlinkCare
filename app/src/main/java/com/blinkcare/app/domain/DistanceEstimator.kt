package com.blinkcare.app.domain

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class DistanceSampleDecision(
    val smoothedInches: Float,
    val isTooClose: Boolean,
    val shouldAlertNow: Boolean
)

/**
 * Pure pinhole-camera viewing distance estimator using average human inter-pupillary
 * distance (IPD = 63 mm) or fallback face bounding-box width (145 mm).
 *
 * Supports factory-calibrated Camera2 LENS_INTRINSIC_CALIBRATION when available,
 * and correctly uses the sensor's uncropped long edge when falling back to physical size.
 */
object DistanceEstimator {
    const val AVERAGE_IPD_MM = 63.0f
    const val AVERAGE_FACE_WIDTH_MM = 145.0f
    private const val MM_PER_INCH = 25.4f
    private const val MIN_VALID_INCHES = 3.0f
    private const val MAX_VALID_INCHES = 60.0f

    fun estimateFromEyesInches(
        leftEyeX: Float,
        leftEyeY: Float,
        rightEyeX: Float,
        rightEyeY: Float,
        focalLengthPx: Float,
        calibrationOffsetInches: Int = 0
    ): Float? {
        val eyeDistancePx = hypot(
            (rightEyeX - leftEyeX).toDouble(),
            (rightEyeY - leftEyeY).toDouble()
        ).toFloat()
        if (eyeDistancePx < 8f || focalLengthPx <= 0f) return null

        val distanceMm = (AVERAGE_IPD_MM * focalLengthPx) / eyeDistancePx
        val inches = (distanceMm / MM_PER_INCH) + calibrationOffsetInches
        return inches.coerceIn(MIN_VALID_INCHES, MAX_VALID_INCHES)
    }

    fun estimateFromFaceWidthInches(
        faceWidthPx: Float,
        focalLengthPx: Float,
        calibrationOffsetInches: Int = 0
    ): Float? {
        if (faceWidthPx < 20f || focalLengthPx <= 0f) return null
        val distanceMm = (AVERAGE_FACE_WIDTH_MM * focalLengthPx) / faceWidthPx
        val inches = (distanceMm / MM_PER_INCH) + calibrationOffsetInches
        return inches.coerceIn(MIN_VALID_INCHES, MAX_VALID_INCHES)
    }

    /**
     * Convenience overload computing focalLengthPx from lens & sensor specs.
     */
    fun estimateFromEyesInches(
        leftEyeX: Float,
        leftEyeY: Float,
        rightEyeX: Float,
        rightEyeY: Float,
        focalLengthMm: Float,
        sensorWidthMm: Float,
        sensorHeightMm: Float,
        imageWidthPx: Int,
        imageHeightPx: Int,
        calibrationOffsetInches: Int = 0
    ): Float? {
        val focalLengthPx = computeFocalLengthPixels(
            focalLengthMm = focalLengthMm,
            sensorWidthMm = sensorWidthMm,
            sensorHeightMm = sensorHeightMm,
            imageWidthPx = imageWidthPx,
            imageHeightPx = imageHeightPx,
            intrinsicFx = null,
            activeArrayWidthPx = null
        ) ?: return null

        return estimateFromEyesInches(
            leftEyeX = leftEyeX,
            leftEyeY = leftEyeY,
            rightEyeX = rightEyeX,
            rightEyeY = rightEyeY,
            focalLengthPx = focalLengthPx,
            calibrationOffsetInches = calibrationOffsetInches
        )
    }

    /**
     * Computes effective focal length in captured image pixels.
     * Prefers factory LENS_INTRINSIC_CALIBRATION scaled to capture width when provided;
     * otherwise scales focalLengthMm against the sensor's uncropped long edge so 16:9
     * vertical center-crops never distort distance readings.
     */
    fun computeFocalLengthPixels(
        focalLengthMm: Float,
        sensorWidthMm: Float,
        sensorHeightMm: Float,
        imageWidthPx: Int,
        imageHeightPx: Int,
        intrinsicFx: Float? = null,
        activeArrayWidthPx: Int? = null
    ): Float? {
        if (imageWidthPx <= 0 || imageHeightPx <= 0) return null
        val imageLongPx = max(imageWidthPx, imageHeightPx).toFloat()

        if (intrinsicFx != null && intrinsicFx > 0f && activeArrayWidthPx != null && activeArrayWidthPx > 0) {
            return intrinsicFx * (imageLongPx / activeArrayWidthPx.toFloat())
        }

        if (focalLengthMm <= 0f || sensorWidthMm <= 0f || sensorHeightMm <= 0f) return null
        val sensorLongMm = max(sensorWidthMm, sensorHeightMm)
        return (focalLengthMm / sensorLongMm) * imageLongPx
    }
}

/**
 * Responsive viewing-distance alert tracker:
 * - Uses 2-sample smoothing so distance responds rapidly (~3s) without jumpy noise.
 * - Alerts immediately if clearly too close (< target - 2.5 in) or on the 2nd consecutive
 *   close sample near the boundary (< target).
 * - Re-triggers a reminder nudge every [reRemindIntervalMs] (default 12s) while the user
 *   remains too close, and resets immediately once the user moves back to safe distance so
 *   every new close event alerts right away.
 */
class DistanceAlertTracker(
    private val requiredConsecutiveCloseReadings: Int = 2,
    private val immediateAlertMarginInches: Float = 2.5f,
    private val clearHysteresisInches: Float = 0.5f,
    private val reRemindIntervalMs: Long = 12_000L
) {
    private val recentSamples = ArrayDeque<Float>(2)
    private var consecutiveCloseCount = 0
    private var alertActive = false
    private var lastAlertTriggerMs: Long = Long.MIN_VALUE
    private var snoozeUntilMs: Long = 0L

    val isAlertActive: Boolean
        get() = alertActive

    fun snooze(nowMs: Long, durationSeconds: Long = 600L) {
        snoozeUntilMs = nowMs + durationSeconds * 1000L
        alertActive = false
        consecutiveCloseCount = 0
        lastAlertTriggerMs = Long.MIN_VALUE
    }

    fun isSnoozed(nowMs: Long): Boolean = nowMs < snoozeUntilMs

    fun reset() {
        recentSamples.clear()
        consecutiveCloseCount = 0
        alertActive = false
        lastAlertTriggerMs = Long.MIN_VALUE
    }

    fun recordSample(
        rawInches: Float,
        minTargetInches: Int,
        nowMs: Long
    ): DistanceSampleDecision {
        if (recentSamples.size >= 2) {
            recentSamples.removeFirst()
        }
        recentSamples.addLast(rawInches)
        val smoothed = recentSamples.average().toFloat()

        if (nowMs < snoozeUntilMs) {
            alertActive = false
            consecutiveCloseCount = 0
            return DistanceSampleDecision(smoothed, isTooClose = false, shouldAlertNow = false)
        }

        val threshold = minTargetInches.toFloat()
        var shouldAlertNow = false

        if (!alertActive) {
            if (smoothed < threshold) {
                consecutiveCloseCount++
                val clearlyTooClose = smoothed <= (threshold - immediateAlertMarginInches)
                if (clearlyTooClose || consecutiveCloseCount >= requiredConsecutiveCloseReadings) {
                    alertActive = true
                    lastAlertTriggerMs = nowMs
                    shouldAlertNow = true
                }
            } else {
                consecutiveCloseCount = 0
            }
        } else {
            if (smoothed >= threshold + clearHysteresisInches) {
                alertActive = false
                consecutiveCloseCount = 0
                lastAlertTriggerMs = Long.MIN_VALUE
            } else if (lastAlertTriggerMs == Long.MIN_VALUE || (nowMs - lastAlertTriggerMs) >= reRemindIntervalMs) {
                // User is still holding phone too close — nudge them again!
                lastAlertTriggerMs = nowMs
                shouldAlertNow = true
            }
        }

        return DistanceSampleDecision(
            smoothedInches = smoothed,
            isTooClose = alertActive,
            shouldAlertNow = shouldAlertNow
        )
    }
}
