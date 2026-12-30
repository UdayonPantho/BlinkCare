/**
 * Privacy-first on-device webcam viewing distance monitor using bundled MediaPipe
 * FaceLandmarker WASM loaded over BlinkCare's custom secure protocol (`blinkcare://`).
 * Draws each webcam frame onto an offscreen canvas for reliable Windows DirectShow /
 * MediaFoundation compatibility across all laptop & USB webcams.
 */
class DesktopWebcamMonitor {
  constructor(videoEl) {
    this.videoEl = videoEl;
    this.offscreenCanvas = document.createElement('canvas');
    this.offscreenCtx = this.offscreenCanvas.getContext('2d', { willReadFrequently: true });
    this.landmarker = null;
    this.initPromise = null;
    this.timerId = null;
    this.activeStream = null;
    this.sampleInProgress = false;
    this.sampleStartedAt = 0;
    this.settings = null;
    this.monitorStatus = 'ACTIVE';
    this.lastRawEyeDistancePx = null;
    this.lastImageWidthPx = 640;
  }

  async ensureLandmarker() {
    if (this.landmarker) return this.landmarker;
    if (this.initPromise) return this.initPromise;

    this.initPromise = (async () => {
      const paths = await window.blinkCare.getMediaPipePaths();
      const vision = await import(paths.bundleUrl);
      const fileset = await vision.FilesetResolver.forVisionTasks(paths.wasmDirUrl);

      // Fetch model bytes explicitly via our secure protocol and pass as Uint8Array buffer
      const modelResp = await fetch(paths.modelUrl);
      if (!modelResp.ok) {
        throw new Error(`Model load HTTP ${modelResp.status}`);
      }
      const modelBuffer = new Uint8Array(await modelResp.arrayBuffer());

      this.landmarker = await vision.FaceLandmarker.createFromOptions(fileset, {
        baseOptions: {
          modelAssetBuffer: modelBuffer,
          delegate: 'CPU'
        },
        runningMode: 'IMAGE',
        numFaces: 1,
        minFaceDetectionConfidence: 0.4,
        minFacePresenceConfidence: 0.4
      });
      return this.landmarker;
    })();

    try {
      return await this.initPromise;
    } catch (err) {
      this.initPromise = null;
      throw err;
    }
  }

  syncState(settings, monitorStatus) {
    const prevFreq = this.settings?.distanceCheckIntervalSeconds;
    const prevRelease = this.settings?.releaseWebcamBetweenChecks;
    this.settings = settings;
    this.monitorStatus = monitorStatus;

    const shouldRun =
      settings.distanceMonitorEnabled &&
      monitorStatus !== 'PAUSED_MANUAL' &&
      monitorStatus !== 'PAUSED_IDLE' &&
      monitorStatus !== 'EXERCISE_IN_PROGRESS';

    if (!shouldRun) {
      this.stopLoop();
      this.releaseStream();
      return;
    }

    if (prevRelease === false && settings.releaseWebcamBetweenChecks === true) {
      this.releaseStream();
    }

    if (!this.timerId || prevFreq !== settings.distanceCheckIntervalSeconds) {
      this.stopLoop();
      const ms = Math.max(2, settings.distanceCheckIntervalSeconds || 3) * 1000;
      this.timerId = setInterval(() => this.sampleOnce(), ms);
      setTimeout(() => this.sampleOnce(), 700);
    }
  }

  stopLoop() {
    if (this.timerId) {
      clearInterval(this.timerId);
      this.timerId = null;
    }
  }

  releaseStream() {
    if (this.activeStream) {
      for (const track of this.activeStream.getTracks()) {
        try {
          track.stop();
        } catch (_) {}
      }
      this.activeStream = null;
    }
    if (this.videoEl) {
      this.videoEl.srcObject = null;
    }
  }

  async _acquireVideoCanvas() {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      const err = new Error('Camera API unavailable');
      err.name = 'NotSupportedError';
      throw err;
    }

    let stream = this.activeStream;
    const needsFreshStream =
      !stream || stream.getVideoTracks().every((t) => t.readyState !== 'live');

    if (needsFreshStream) {
      stream = await navigator.mediaDevices.getUserMedia({
        video: {
          width: { ideal: 640 },
          height: { ideal: 480 },
          facingMode: 'user'
        },
        audio: false
      });
      this.activeStream = stream;
      this.videoEl.srcObject = stream;
      await new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error('Webcam warmup timeout')), 3500);
        const onReady = () => {
          clearTimeout(timer);
          resolve();
        };
        if (this.videoEl.readyState >= 2 && this.videoEl.videoWidth > 0) {
          onReady();
        } else {
          this.videoEl.addEventListener('loadeddata', onReady, { once: true });
        }
      });
      await this.videoEl.play().catch(() => {});
      // Let Windows webcam auto-exposure warm up briefly on fresh open
      await new Promise((r) => setTimeout(r, 450));
    }

    const width = this.videoEl.videoWidth || 640;
    const height = this.videoEl.videoHeight || 480;
    if (this.offscreenCanvas.width !== width || this.offscreenCanvas.height !== height) {
      this.offscreenCanvas.width = width;
      this.offscreenCanvas.height = height;
    }
    this.offscreenCtx.drawImage(this.videoEl, 0, 0, width, height);
    return { canvas: this.offscreenCanvas, width, height };
  }

  _computeInchesFromLandmarks(landmarks, width, height) {
    // MediaPipe iris centers: 468 (right iris), 473 (left iris); eye outer corners fallback: 33 & 263
    let p1 = landmarks[468];
    let p2 = landmarks[473];
    let realMm = 63.0;

    if (!p1 || !p2) {
      p1 = landmarks[33];
      p2 = landmarks[263];
      realMm = 92.0;
    }
    if (!p1 || !p2) return null;

    const x1 = p1.x * width;
    const y1 = p1.y * height;
    const x2 = p2.x * width;
    const y2 = p2.y * height;
    const pxSpan = Math.hypot(x2 - x1, y2 - y1);
    if (pxSpan < 8) return null;

    this.lastRawEyeDistancePx = realMm === 63.0 ? pxSpan : pxSpan * (63.0 / 92.0);
    this.lastImageWidthPx = width;

    const customFocal = this.settings?.customFocalLengthPx;
    const defaultFovRad = ((62 / 2) * Math.PI) / 180;
    const focalPx = customFocal && customFocal > 50 ? customFocal : (width / 2) / Math.tan(defaultFovRad);

    const distanceMm = (realMm * focalPx) / pxSpan;
    const offset = this.settings?.distanceCalibrationOffsetInches || 0;
    const inches = distanceMm / 25.4 + offset;
    return Math.min(60, Math.max(4, inches));
  }

  async sampleOnce() {
    if (!this.settings || !this.settings.distanceMonitorEnabled) return;
    if (
      this.monitorStatus === 'PAUSED_MANUAL' ||
      this.monitorStatus === 'PAUSED_IDLE' ||
      this.monitorStatus === 'EXERCISE_IN_PROGRESS'
    ) {
      return;
    }

    const now = Date.now();
    if (this.sampleInProgress && now - this.sampleStartedAt < 6000) return;

    this.sampleInProgress = true;
    this.sampleStartedAt = now;

    try {
      const landmarker = await this.ensureLandmarker();
      const { canvas, width, height } = await this._acquireVideoCanvas();
      const result = landmarker.detect(canvas);
      const face = result?.faceLandmarks?.[0];

      if (!face) {
        window.blinkCare.reportDistanceSample({
          error: true,
          isNoFaceDetected: true,
          statusDetail: 'No face detected · look toward webcam'
        });
      } else {
        const inches = this._computeInchesFromLandmarks(face, width, height);
        if (inches != null) {
          window.blinkCare.reportDistanceSample({ rawInches: inches });
        } else {
          window.blinkCare.reportDistanceSample({
            error: true,
            isNoFaceDetected: true,
            statusDetail: 'Could not measure eye distance'
          });
        }
      }
    } catch (err) {
      const name = err?.name || '';
      const msg = err?.message || String(err || 'Unknown error');
      const busy = name === 'NotReadableError' || name === 'TrackStartError';
      const denied = name === 'NotAllowedError' || name === 'PermissionDeniedError';
      const notFound = name === 'NotFoundError' || name === 'DevicesNotFoundError';
      window.blinkCare.reportDistanceSample({
        error: true,
        isCameraBusy: busy,
        statusDetail: denied
          ? 'Camera blocked — allow desktop camera access in Windows Privacy Settings'
          : notFound
            ? 'No webcam detected on this PC'
            : busy
              ? 'Webcam in use by another app · retrying automatically'
              : `Distance detector error: ${msg.slice(0, 70)}`
      });
    } finally {
      if (this.settings?.releaseWebcamBetweenChecks) {
        this.releaseStream();
      }
      this.sampleInProgress = false;
    }
  }

  async calibrateAt20Inches() {
    await this.sampleOnce();
    if (!this.lastRawEyeDistancePx || this.lastRawEyeDistancePx < 8) {
      return null;
    }
    const knownMm = 20 * 25.4;
    const focalPx = (knownMm * this.lastRawEyeDistancePx) / 63.0;
    return Math.round(focalPx * 10) / 10;
  }
}

window.DesktopWebcamMonitor = DesktopWebcamMonitor;
