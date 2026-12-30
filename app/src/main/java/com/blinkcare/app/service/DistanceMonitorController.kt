package com.blinkcare.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.core.content.ContextCompat
import com.blinkcare.app.domain.DistanceAlertTracker
import com.blinkcare.app.domain.DistanceEstimator
import com.blinkcare.app.model.DistanceUiState
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Reliable, deadlock-free on-device viewing distance monitor.
 *
 * Key stability fixes in v1.3.2:
 * - Tracks active CameraDevice / CameraCaptureSession / ImageReader at instance level so
 *   pausing or screen-off cleanly closes in-flight captures and ALWAYS resets `sampleInProgress`.
 * - Keeps the dedicated camera HandlerThread alive until `release()` so `stop()`/`start()`
 *   transitions on screen-off/screen-on never drop cleanup callbacks or deadlock.
 * - Includes a 5-second stall watchdog inside `sampleOnce()` so a dropped OEM camera callback
 *   can never permanently halt background distance checks.
 * - Automatically recovers after another app (Camera, WhatsApp, Instagram) releases the camera.
 */
class DistanceMonitorController(
    private val context: Context,
    private val onStateUpdated: (DistanceUiState) -> Unit
) : SensorEventListener {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val proximitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private val alertTracker = DistanceAlertTracker(
        requiredConsecutiveCloseReadings = 2,
        immediateAlertMarginInches = 2.5f,
        clearHysteresisInches = 0.5f,
        reRemindIntervalMs = 12_000L
    )

    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.08f)
            .build()
    )

    private val resourceLock = Any()
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private var activeDevice: CameraDevice? = null
    private var activeSession: CameraCaptureSession? = null
    private var activeImageReader: ImageReader? = null
    private var activeTimeoutRunnable: Runnable? = null

    private var frontCameraId: String? = null
    private var focalLengthMm: Float = 2.7f
    private var sensorWidthMm: Float = 4.8f
    private var sensorHeightMm: Float = 3.6f
    private var intrinsicFx: Float? = null
    private var activeArrayWidthPx: Int? = null
    private var sensorOrientation: Int = 270
    private var captureSize: Size = Size(640, 480)

    private val sampleInProgress = AtomicBoolean(false)
    private val sampleStartedAtMs = AtomicLong(0L)
    private val sampleGeneration = AtomicLong(0L)

    @Volatile
    private var isActive = false
    private var proximityNear = false
    private var currentMinTargetInches = 20
    private var currentCalibrationOffsetInches = 0
    private var lastDistanceInches: Float? = null

    init {
        discoverFrontCameraSpecs()
        ensureCameraThread()
    }

    fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun start(minTargetInches: Int, calibrationOffsetInches: Int) {
        currentMinTargetInches = minTargetInches
        currentCalibrationOffsetInches = calibrationOffsetInches
        ensureCameraThread()
        if (isActive) return
        isActive = true
        proximitySensor?.let { sensor ->
            runCatching {
                sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        emitState(isCameraBusy = false, isNoFaceDetected = false, shouldNudgeNow = false)
    }

    fun stop() {
        isActive = false
        proximityNear = false
        runCatching { sensorManager.unregisterListener(this) }
        // Invalidate any in-flight sample and forcibly close camera resources so we NEVER deadlock
        sampleGeneration.incrementAndGet()
        forceCloseActiveCapture()
        alertTracker.reset()
        lastDistanceInches = null
        onStateUpdated(
            DistanceUiState(
                isMonitoringActive = false,
                currentDistanceInches = null,
                minTargetInches = currentMinTargetInches,
                isTooClose = false,
                shouldNudgeNow = false
            )
        )
    }

    fun updateSettings(minTargetInches: Int, calibrationOffsetInches: Int) {
        currentMinTargetInches = minTargetInches
        currentCalibrationOffsetInches = calibrationOffsetInches
        emitState(isCameraBusy = false, isNoFaceDetected = false, shouldNudgeNow = false)
    }

    fun snoozeAlerts(durationSeconds: Long = 600L) {
        alertTracker.snooze(SystemClock.elapsedRealtime(), durationSeconds)
        emitState(isCameraBusy = false, isNoFaceDetected = false, shouldNudgeNow = false)
    }

    fun sampleOnce(minTargetInches: Int, calibrationOffsetInches: Int) {
        currentMinTargetInches = minTargetInches
        currentCalibrationOffsetInches = calibrationOffsetInches
        if (!isActive || !hasCameraPermission()) return

        val nowMs = SystemClock.elapsedRealtime()
        if (proximityNear) {
            val decision = alertTracker.recordSample(4.0f, minTargetInches, nowMs)
            lastDistanceInches = decision.smoothedInches
            emitState(
                isCameraBusy = false,
                isNoFaceDetected = false,
                explicitTooClose = decision.isTooClose,
                shouldNudgeNow = decision.shouldAlertNow,
                statusDetail = "Very close (proximity sensor)"
            )
            return
        }

        // Stall watchdog: if a previous capture somehow hung > 5s, force-reset and recover cleanly
        if (sampleInProgress.get() && (nowMs - sampleStartedAtMs.get()) > STALL_WATCHDOG_MS) {
            sampleGeneration.incrementAndGet()
            forceCloseActiveCapture()
        }

        val camId = frontCameraId ?: discoverFrontCameraSpecs() ?: return
        if (!sampleInProgress.compareAndSet(false, true)) return
        sampleStartedAtMs.set(nowMs)
        val gen = sampleGeneration.incrementAndGet()

        ensureCameraThread()
        val handler = cameraHandler ?: run {
            sampleInProgress.set(false)
            return
        }

        handler.post {
            if (!isActive || sampleGeneration.get() != gen) {
                sampleInProgress.set(false)
                return@post
            }
            captureSingleFrame(camId, handler, gen)
        }
    }

    fun release() {
        stop()
        stopCameraThread()
        runCatching { detector.close() }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!isActive || event?.sensor?.type != Sensor.TYPE_PROXIMITY) return
        val maxRange = event.sensor.maximumRange
        val value = event.values.firstOrNull() ?: return
        proximityNear = value < maxRange && value < 5.0f
        if (proximityNear) {
            val nowMs = SystemClock.elapsedRealtime()
            val decision = alertTracker.recordSample(4.0f, currentMinTargetInches, nowMs)
            lastDistanceInches = decision.smoothedInches
            emitState(
                isCameraBusy = false,
                isNoFaceDetected = false,
                explicitTooClose = decision.isTooClose,
                shouldNudgeNow = decision.shouldAlertNow,
                statusDetail = "Very close (proximity sensor)"
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @SuppressLint("MissingPermission")
    private fun captureSingleFrame(cameraId: String, handler: Handler, gen: Long) {
        val imageReader = ImageReader.newInstance(
            captureSize.width,
            captureSize.height,
            ImageFormat.YUV_420_888,
            2
        )
        synchronized(resourceLock) {
            activeImageReader = imageReader
        }

        val finished = AtomicBoolean(false)
        val analyzing = AtomicBoolean(false)
        val aeReady = AtomicBoolean(false)
        val frameCounter = AtomicInteger(0)
        val captureStartMs = SystemClock.elapsedRealtime()

        fun cleanupIfCurrent() {
            if (!finished.compareAndSet(false, true)) return
            if (sampleGeneration.get() == gen) {
                forceCloseActiveCapture()
            } else {
                runCatching { imageReader.close() }
            }
        }

        val timeoutRunnable = Runnable {
            cleanupIfCurrent()
        }
        synchronized(resourceLock) {
            activeTimeoutRunnable = timeoutRunnable
        }
        handler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS)

        imageReader.setOnImageAvailableListener({ reader ->
            val image = runCatching { reader.acquireLatestImage() }.getOrNull()
                ?: return@setOnImageAvailableListener

            if (!isActive || sampleGeneration.get() != gen || finished.get()) {
                image.close()
                return@setOnImageAvailableListener
            }

            val count = frameCounter.incrementAndGet()
            val elapsedMs = SystemClock.elapsedRealtime() - captureStartMs
            val exposureConverged = aeReady.get() && count >= 3
            val warmEnough = count >= 5 && elapsedMs >= 450L

            if ((!exposureConverged && !warmEnough) || !analyzing.compareAndSet(false, true)) {
                image.close()
                return@setOnImageAvailableListener
            }

            synchronized(resourceLock) {
                runCatching { activeSession?.stopRepeating() }
            }

            val rotationDegrees = computeFrontCameraRotationDegrees()
            val inputImage = try {
                InputImage.fromMediaImage(image, rotationDegrees)
            } catch (_: Throwable) {
                image.close()
                cleanupIfCurrent()
                return@setOnImageAvailableListener
            }

            val imgW = image.width
            val imgH = image.height
            val focalLengthPx = DistanceEstimator.computeFocalLengthPixels(
                focalLengthMm = focalLengthMm,
                sensorWidthMm = sensorWidthMm,
                sensorHeightMm = sensorHeightMm,
                imageWidthPx = imgW,
                imageHeightPx = imgH,
                intrinsicFx = intrinsicFx,
                activeArrayWidthPx = activeArrayWidthPx
            )

            detector.process(inputImage)
                .addOnSuccessListener { faces ->
                    if (!isActive || sampleGeneration.get() != gen) return@addOnSuccessListener
                    val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    if (primaryFace == null || focalLengthPx == null) {
                        emitState(
                            isCameraBusy = false,
                            isNoFaceDetected = true,
                            shouldNudgeNow = false,
                            statusDetail = "No face in front camera view"
                        )
                    } else {
                        val leftEye = primaryFace.getLandmark(FaceLandmark.LEFT_EYE)?.position
                        val rightEye = primaryFace.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                        val estimatedInches = if (leftEye != null && rightEye != null) {
                            DistanceEstimator.estimateFromEyesInches(
                                leftEyeX = leftEye.x,
                                leftEyeY = leftEye.y,
                                rightEyeX = rightEye.x,
                                rightEyeY = rightEye.y,
                                focalLengthPx = focalLengthPx,
                                calibrationOffsetInches = currentCalibrationOffsetInches
                            )
                        } else {
                            DistanceEstimator.estimateFromFaceWidthInches(
                                faceWidthPx = primaryFace.boundingBox.width().toFloat(),
                                focalLengthPx = focalLengthPx,
                                calibrationOffsetInches = currentCalibrationOffsetInches
                            )
                        }

                        if (estimatedInches != null) {
                            val nowMs = SystemClock.elapsedRealtime()
                            val decision = alertTracker.recordSample(
                                rawInches = estimatedInches,
                                minTargetInches = currentMinTargetInches,
                                nowMs = nowMs
                            )
                            lastDistanceInches = decision.smoothedInches
                            emitState(
                                isCameraBusy = false,
                                isNoFaceDetected = false,
                                explicitTooClose = decision.isTooClose,
                                shouldNudgeNow = decision.shouldAlertNow,
                                statusDetail = null
                            )
                        } else {
                            emitState(
                                isCameraBusy = false,
                                isNoFaceDetected = true,
                                shouldNudgeNow = false,
                                statusDetail = "Face too far or unclear"
                            )
                        }
                    }
                }
                .addOnCompleteListener {
                    runCatching { image.close() }
                    cleanupIfCurrent()
                }
        }, handler)

        val captureCallback = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                if (aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                    aeState == CaptureResult.CONTROL_AE_STATE_LOCKED
                ) {
                    aeReady.set(true)
                }
            }
        }

        try {
            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!isActive || sampleGeneration.get() != gen || finished.get()) {
                            runCatching { camera.close() }
                            cleanupIfCurrent()
                            return
                        }
                        synchronized(resourceLock) {
                            activeDevice = camera
                        }
                        try {
                            @Suppress("DEPRECATION")
                            camera.createCaptureSession(
                                listOf(imageReader.surface),
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        if (!isActive || sampleGeneration.get() != gen || finished.get()) {
                                            runCatching { session.close() }
                                            cleanupIfCurrent()
                                            return
                                        }
                                        synchronized(resourceLock) {
                                            activeSession = session
                                        }
                                        runCatching {
                                            val request = camera.createCaptureRequest(
                                                CameraDevice.TEMPLATE_PREVIEW
                                            ).apply {
                                                addTarget(imageReader.surface)
                                                set(
                                                    CaptureRequest.CONTROL_AF_MODE,
                                                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                                )
                                                set(
                                                    CaptureRequest.CONTROL_AE_MODE,
                                                    CaptureRequest.CONTROL_AE_MODE_ON
                                                )
                                            }.build()
                                            session.setRepeatingRequest(request, captureCallback, handler)
                                        }.onFailure {
                                            cleanupIfCurrent()
                                        }
                                    }

                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                        cleanupIfCurrent()
                                    }
                                },
                                handler
                            )
                        } catch (_: Throwable) {
                            cleanupIfCurrent()
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        runCatching { camera.close() }
                        if (isActive && sampleGeneration.get() == gen) {
                            emitState(
                                isCameraBusy = true,
                                isNoFaceDetected = false,
                                shouldNudgeNow = false,
                                statusDetail = "Camera in use by another app · retrying automatically"
                            )
                        }
                        cleanupIfCurrent()
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        runCatching { camera.close() }
                        if (isActive && sampleGeneration.get() == gen) {
                            val reason = when (error) {
                                ERROR_CAMERA_IN_USE, ERROR_MAX_CAMERAS_IN_USE ->
                                    "Camera in use by another app · retrying automatically"
                                ERROR_CAMERA_DISABLED ->
                                    "Open BlinkCare once to refresh background camera access"
                                else ->
                                    "Camera temporarily unavailable · retrying automatically"
                            }
                            emitState(
                                isCameraBusy = true,
                                isNoFaceDetected = false,
                                shouldNudgeNow = false,
                                statusDetail = reason
                            )
                        }
                        cleanupIfCurrent()
                    }
                },
                handler
            )
        } catch (_: Throwable) {
            if (isActive && sampleGeneration.get() == gen) {
                emitState(
                    isCameraBusy = true,
                    isNoFaceDetected = false,
                    shouldNudgeNow = false,
                    statusDetail = "Camera busy · retrying automatically"
                )
            }
            cleanupIfCurrent()
        }
    }

    private fun forceCloseActiveCapture() {
        val timeout: Runnable?
        val session: CameraCaptureSession?
        val device: CameraDevice?
        val reader: ImageReader?
        synchronized(resourceLock) {
            timeout = activeTimeoutRunnable
            activeTimeoutRunnable = null
            session = activeSession
            activeSession = null
            device = activeDevice
            activeDevice = null
            reader = activeImageReader
            activeImageReader = null
        }
        timeout?.let { cameraHandler?.removeCallbacks(it) }
        runCatching { session?.close() }
        runCatching { device?.close() }
        runCatching { reader?.close() }
        sampleInProgress.set(false)
    }

    private fun computeFrontCameraRotationDegrees(): Int {
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        val deviceDegrees = when (display?.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return (sensorOrientation + deviceDegrees) % 360
    }

    private fun discoverFrontCameraSpecs(): String? {
        return runCatching {
            val ids = cameraManager.cameraIdList
            for (id in ids) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontCameraId = id
                    chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.firstOrNull()
                        ?.takeIf { it > 0f }
                        ?.let { focalLengthMm = it }
                    chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.let { size ->
                        if (size.width > 0f && size.height > 0f) {
                            sensorWidthMm = size.width
                            sensorHeightMm = size.height
                        }
                    }
                    chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)?.let { rect ->
                        if (rect.width() > 0) {
                            activeArrayWidthPx = maxOf(rect.width(), rect.height())
                        }
                    }
                    chars.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION)?.let { intrinsics ->
                        if (intrinsics.isNotEmpty() && intrinsics[0] > 0f) {
                            intrinsicFx = intrinsics[0]
                        }
                    }
                    sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270

                    val sensorAspect = maxOf(sensorWidthMm, sensorHeightMm) /
                        minOf(sensorWidthMm, sensorHeightMm).coerceAtLeast(0.1f)
                    val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888)
                    if (!sizes.isNullOrEmpty()) {
                        captureSize = sizes
                            .filter { it.width in 320..1024 && it.height in 240..768 }
                            .minByOrNull { s ->
                                val aspect = maxOf(s.width, s.height).toFloat() / minOf(s.width, s.height).toFloat()
                                val aspectPenalty = abs(aspect - sensorAspect) * 600f
                                aspectPenalty + abs(s.width - 640) + abs(s.height - 480)
                            }
                            ?: sizes.minByOrNull { it.width * it.height }
                            ?: Size(640, 480)
                    }
                    return@runCatching id
                }
            }
            null
        }.getOrNull()
    }

    private fun emitState(
        isCameraBusy: Boolean,
        isNoFaceDetected: Boolean,
        shouldNudgeNow: Boolean,
        explicitTooClose: Boolean? = null,
        statusDetail: String? = null
    ) {
        val nowMs = SystemClock.elapsedRealtime()
        onStateUpdated(
            DistanceUiState(
                isMonitoringActive = isActive && hasCameraPermission(),
                currentDistanceInches = lastDistanceInches,
                minTargetInches = currentMinTargetInches,
                isTooClose = explicitTooClose ?: alertTracker.isAlertActive,
                shouldNudgeNow = shouldNudgeNow,
                isCameraBusy = isCameraBusy,
                isNoFaceDetected = isNoFaceDetected,
                isSnoozed = alertTracker.isSnoozed(nowMs),
                statusDetail = statusDetail,
                lastUpdatedMillis = System.currentTimeMillis()
            )
        )
    }

    private fun ensureCameraThread() {
        if (cameraThread?.isAlive == true && cameraHandler != null) return
        val thread = HandlerThread("BlinkCareDistanceThread").apply { start() }
        cameraThread = thread
        cameraHandler = Handler(thread.looper)
    }

    private fun stopCameraThread() {
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
    }

    companion object {
        private const val CAPTURE_TIMEOUT_MS = 3000L
        private const val STALL_WATCHDOG_MS = 5000L
    }
}
