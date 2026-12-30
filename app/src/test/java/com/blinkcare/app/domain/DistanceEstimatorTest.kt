package com.blinkcare.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DistanceEstimatorTest {

    @Test
    fun estimatesReasonableInchesFromEyeLandmarks() {
        val inches = DistanceEstimator.estimateFromEyesInches(
            leftEyeX = 200f,
            leftEyeY = 240f,
            rightEyeX = 244.65f,
            rightEyeY = 240f,
            focalLengthMm = 2.7f,
            sensorWidthMm = 4.8f,
            sensorHeightMm = 3.6f,
            imageWidthPx = 640,
            imageHeightPx = 480
        )

        assertNotNull(inches)
        assertEquals(20.0f, inches!!, 0.5f)
    }

    @Test
    fun closerFaceProducesSmallerDistanceThanFartherFace() {
        val close = DistanceEstimator.estimateFromEyesInches(
            leftEyeX = 180f,
            leftEyeY = 240f,
            rightEyeX = 260f,
            rightEyeY = 240f,
            focalLengthMm = 2.7f,
            sensorWidthMm = 4.8f,
            sensorHeightMm = 3.6f,
            imageWidthPx = 640,
            imageHeightPx = 480
        )!!

        val far = DistanceEstimator.estimateFromEyesInches(
            leftEyeX = 200f,
            leftEyeY = 240f,
            rightEyeX = 240f,
            rightEyeY = 240f,
            focalLengthMm = 2.7f,
            sensorWidthMm = 4.8f,
            sensorHeightMm = 3.6f,
            imageWidthPx = 640,
            imageHeightPx = 480
        )!!

        assertTrue("Expected close ($close) < 15 in", close < 15f)
        assertTrue("Expected far ($far) > 20 in", far > 20f)
    }

    @Test
    fun alertTrackerTriggersImmediatelyWhenClearlyCloseAndReRemindsEvery12Seconds() {
        val tracker = DistanceAlertTracker(
            requiredConsecutiveCloseReadings = 2,
            immediateAlertMarginInches = 2.5f,
            clearHysteresisInches = 0.5f,
            reRemindIntervalMs = 12_000L
        )

        // Clearly too close (14 in <= 17.5 in) alerts right away
        val d1 = tracker.recordSample(14f, minTargetInches = 20, nowMs = 1_000L)
        assertTrue(d1.isTooClose)
        assertTrue(d1.shouldAlertNow)

        // Still too close 6s later: stays flagged too close, no spam yet
        val d2 = tracker.recordSample(14f, minTargetInches = 20, nowMs = 7_000L)
        assertTrue(d2.isTooClose)
        assertFalse(d2.shouldAlertNow)

        // Still too close 12s after first alert: re-reminds again!
        val d3 = tracker.recordSample(14f, minTargetInches = 20, nowMs = 13_000L)
        assertTrue(d3.isTooClose)
        assertTrue(d3.shouldAlertNow)

        // User moves back to 24 in -> clears quickly
        tracker.recordSample(24f, minTargetInches = 20, nowMs = 16_000L)
        val dCleared = tracker.recordSample(24f, minTargetInches = 20, nowMs = 19_000L)
        assertFalse(dCleared.isTooClose)

        // User leans in close again -> immediately reminds again!
        tracker.recordSample(14f, minTargetInches = 20, nowMs = 22_000L)
        val dAgain = tracker.recordSample(14f, minTargetInches = 20, nowMs = 25_000L)
        assertTrue(dAgain.isTooClose)
        assertTrue(dAgain.shouldAlertNow)
    }

    @Test
    fun intrinsicCalibrationScalesAccuratelyToCaptureResolution() {
        val fx = DistanceEstimator.computeFocalLengthPixels(
            focalLengthMm = 2.7f,
            sensorWidthMm = 4.8f,
            sensorHeightMm = 3.6f,
            imageWidthPx = 640,
            imageHeightPx = 480,
            intrinsicFx = 2880f,
            activeArrayWidthPx = 4032
        )
        assertNotNull(fx)
        assertEquals(2880f * (640f / 4032f), fx!!, 0.5f)
    }

    @Test
    fun blinkBreakPlanTotals60SecondsAcross4Stages() {
        assertEquals(4, BlinkBreakPlan.stages.size)
        assertEquals(60, BlinkBreakPlan.stages.sumOf { it.durationSeconds })
        assertEquals(15, BlinkBreakPlan.stages[0].durationSeconds)
        assertEquals(15, BlinkBreakPlan.stages[1].durationSeconds)
        assertEquals(20, BlinkBreakPlan.stages[2].durationSeconds)
        assertEquals(10, BlinkBreakPlan.stages[3].durationSeconds)
    }
}
