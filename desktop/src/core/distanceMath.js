const AVERAGE_IPD_MM = 63.0;
const AVERAGE_FACE_WIDTH_MM = 145.0;
const MM_PER_INCH = 25.4;
const MIN_VALID_INCHES = 4.0;
const MAX_VALID_INCHES = 60.0;

/**
 * Computes effective webcam focal length in pixels from horizontal FOV (default 62 deg).
 * If user ran 1-click "Calibrate at 20 inches", customFocalLengthPx overrides the estimate directly.
 */
function computeFocalLengthPx(imageWidthPx, horizontalFovDeg = 62, customFocalLengthPx = null) {
  if (customFocalLengthPx && customFocalLengthPx > 50) {
    return customFocalLengthPx;
  }
  if (!imageWidthPx || imageWidthPx <= 0) return null;
  const clampedFov = Math.min(100, Math.max(35, horizontalFovDeg || 62));
  const halfFovRad = ((clampedFov / 2) * Math.PI) / 180;
  return (imageWidthPx / 2) / Math.tan(halfFovRad);
}

/**
 * Estimates eye-to-screen distance in inches from left/right iris pixel positions.
 */
function estimateFromEyesInches({
  leftEyeX,
  leftEyeY,
  rightEyeX,
  rightEyeY,
  imageWidthPx,
  horizontalFovDeg = 62,
  customFocalLengthPx = null,
  calibrationOffsetInches = 0
}) {
  const eyeDistancePx = Math.hypot(rightEyeX - leftEyeX, rightEyeY - leftEyeY);
  if (eyeDistancePx < 8) return null;
  const focalPx = computeFocalLengthPx(imageWidthPx, horizontalFovDeg, customFocalLengthPx);
  if (!focalPx) return null;

  const distanceMm = (AVERAGE_IPD_MM * focalPx) / eyeDistancePx;
  const inches = distanceMm / MM_PER_INCH + (calibrationOffsetInches || 0);
  return Math.min(MAX_VALID_INCHES, Math.max(MIN_VALID_INCHES, inches));
}

/**
 * Calibrates exact focalLengthPx when the user sits at a known reference distance (default 20 inches).
 */
function calibrateFocalLengthFromEyes({ leftEyeX, leftEyeY, rightEyeX, rightEyeY, knownDistanceInches = 20 }) {
  const eyeDistancePx = Math.hypot(rightEyeX - leftEyeX, rightEyeY - leftEyeY);
  if (eyeDistancePx < 8 || knownDistanceInches < 8) return null;
  const knownDistanceMm = knownDistanceInches * MM_PER_INCH;
  return (knownDistanceMm * eyeDistancePx) / AVERAGE_IPD_MM;
}

/**
 * Fallback face bounding-box width estimate when iris landmarks aren't available.
 */
function estimateFromFaceWidthInches({
  faceWidthPx,
  imageWidthPx,
  horizontalFovDeg = 62,
  customFocalLengthPx = null,
  calibrationOffsetInches = 0
}) {
  if (faceWidthPx < 20) return null;
  const focalPx = computeFocalLengthPx(imageWidthPx, horizontalFovDeg, customFocalLengthPx);
  if (!focalPx) return null;

  const distanceMm = (AVERAGE_FACE_WIDTH_MM * focalPx) / faceWidthPx;
  const inches = distanceMm / MM_PER_INCH + (calibrationOffsetInches || 0);
  return Math.min(MAX_VALID_INCHES, Math.max(MIN_VALID_INCHES, inches));
}

/**
 * Responsive viewing-distance alert tracker with 2-sample smoothing,
 * immediate close alert, 12-second recurring nudges, and fast clear hysteresis.
 */
class DistanceAlertTracker {
  constructor({
    requiredConsecutiveCloseReadings = 2,
    immediateAlertMarginInches = 2.5,
    clearHysteresisInches = 0.5,
    reRemindIntervalMs = 12000
  } = {}) {
    this.requiredConsecutiveCloseReadings = requiredConsecutiveCloseReadings;
    this.immediateAlertMarginInches = immediateAlertMarginInches;
    this.clearHysteresisInches = clearHysteresisInches;
    this.reRemindIntervalMs = reRemindIntervalMs;

    this.recentSamples = [];
    this.consecutiveCloseCount = 0;
    this.alertActive = false;
    this.lastAlertTriggerMs = -Infinity;
    this.snoozeUntilMs = 0;
  }

  snooze(nowMs, durationSeconds = 600) {
    this.snoozeUntilMs = nowMs + durationSeconds * 1000;
    this.alertActive = false;
    this.consecutiveCloseCount = 0;
    this.lastAlertTriggerMs = -Infinity;
  }

  isSnoozed(nowMs) {
    return nowMs < this.snoozeUntilMs;
  }

  reset() {
    this.recentSamples = [];
    this.consecutiveCloseCount = 0;
    this.alertActive = false;
    this.lastAlertTriggerMs = -Infinity;
  }

  recordSample(rawInches, minTargetInches, nowMs) {
    if (this.recentSamples.length >= 2) {
      this.recentSamples.shift();
    }
    this.recentSamples.push(rawInches);
    const smoothed =
      this.recentSamples.reduce((sum, v) => sum + v, 0) / this.recentSamples.length;

    if (nowMs < this.snoozeUntilMs) {
      this.alertActive = false;
      this.consecutiveCloseCount = 0;
      return { smoothedInches: smoothed, isTooClose: false, shouldAlertNow: false };
    }

    let shouldAlertNow = false;
    if (!this.alertActive) {
      if (smoothed < minTargetInches) {
        this.consecutiveCloseCount++;
        const clearlyTooClose = smoothed <= minTargetInches - this.immediateAlertMarginInches;
        if (clearlyTooClose || this.consecutiveCloseCount >= this.requiredConsecutiveCloseReadings) {
          this.alertActive = true;
          this.lastAlertTriggerMs = nowMs;
          shouldAlertNow = true;
        }
      } else {
        this.consecutiveCloseCount = 0;
      }
    } else if (smoothed >= minTargetInches + this.clearHysteresisInches) {
      this.alertActive = false;
      this.consecutiveCloseCount = 0;
      this.lastAlertTriggerMs = -Infinity;
    } else if (nowMs - this.lastAlertTriggerMs >= this.reRemindIntervalMs) {
      this.lastAlertTriggerMs = nowMs;
      shouldAlertNow = true;
    }

    return {
      smoothedInches: smoothed,
      isTooClose: this.alertActive,
      shouldAlertNow
    };
  }
}

module.exports = {
  AVERAGE_IPD_MM,
  AVERAGE_FACE_WIDTH_MM,
  computeFocalLengthPx,
  estimateFromEyesInches,
  calibrateFocalLengthFromEyes,
  estimateFromFaceWidthInches,
  DistanceAlertTracker
};
