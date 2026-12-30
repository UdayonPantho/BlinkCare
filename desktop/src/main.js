const {
  app,
  BrowserWindow,
  ipcMain,
  Menu,
  Notification,
  powerMonitor,
  protocol,
  screen,
  session,
  Tray
} = require('electron');
const fs = require('fs');
const path = require('path');
const { BlinkStore } = require('./core/store');
const { DesktopTimerEngine, PAUSE_REASONS } = require('./core/timerEngine');
const { TOTAL_BLINKS_LOGGED } = require('./core/breakPlan');
const { DistanceAlertTracker } = require('./core/distanceMath');

protocol.registerSchemesAsPrivileged([
  {
    scheme: 'blinkcare',
    privileges: {
      standard: true,
      secure: true,
      supportFetchAPI: true,
      corsEnabled: true,
      stream: true
    }
  }
]);

const IDLE_THRESHOLD_SECONDS = 45;

let store;
let timerEngine;
let distanceTracker;
let mainWindow = null;
let overlayWindow = null;
let tray = null;
let isQuitting = false;
let isScreenLocked = false;
let lastAutoResetNotice = false;
let lastDistanceState = {
  isMonitoringActive: false,
  currentDistanceInches: null,
  minTargetInches: 20,
  isTooClose: false,
  isCameraBusy: false,
  isNoFaceDetected: false,
  isSnoozed: false,
  statusDetail: 'Starting webcam monitor...'
};
let tickInterval = null;
let tickCounter = 0;

// Enforce single instance
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    showMainWindow();
  });
}

function getAssetsDir() {
  return path.join(__dirname, '..', 'assets');
}

function getMediaPipeBaseDir() {
  return app.isPackaged
    ? path.join(process.resourcesPath, 'mediapipe')
    : path.join(__dirname, '..', 'assets', 'mediapipe');
}

function getMediaPipePaths() {
  return {
    bundleUrl: 'blinkcare://mediapipe/vision_bundle.mjs',
    wasmDirUrl: 'blinkcare://mediapipe/wasm',
    modelUrl: 'blinkcare://mediapipe/face_landmarker.task'
  };
}

function mimeTypeFor(filePath) {
  const ext = path.extname(filePath).toLowerCase();
  switch (ext) {
    case '.html':
      return 'text/html; charset=utf-8';
    case '.css':
      return 'text/css; charset=utf-8';
    case '.js':
    case '.mjs':
      return 'application/javascript; charset=utf-8';
    case '.wasm':
      return 'application/wasm';
    case '.json':
      return 'application/json; charset=utf-8';
    case '.png':
      return 'image/png';
    case '.ico':
      return 'image/x-icon';
    case '.task':
      return 'application/octet-stream';
    default:
      return 'application/octet-stream';
  }
}

function registerBlinkCareProtocol() {
  protocol.handle('blinkcare', (request) => {
    try {
      const url = new URL(request.url);
      const host = url.hostname;
      const relPath = decodeURIComponent(url.pathname).replace(/^\/+/, '');

      let baseDir;
      if (host === 'app') {
        baseDir = path.join(__dirname, 'renderer');
      } else if (host === 'mediapipe') {
        baseDir = getMediaPipeBaseDir();
      } else {
        return new Response('Not found', { status: 404 });
      }

      const fullPath = path.resolve(baseDir, relPath);
      const normalizedBase = path.resolve(baseDir);
      if (!fullPath.startsWith(normalizedBase + path.sep) && fullPath !== normalizedBase) {
        return new Response('Forbidden', { status: 403 });
      }

      if (!fs.existsSync(fullPath) || fs.statSync(fullPath).isDirectory()) {
        return new Response('Not found', { status: 404 });
      }

      const data = fs.readFileSync(fullPath);
      return new Response(data, {
        status: 200,
        headers: {
          'Content-Type': mimeTypeFor(fullPath),
          'Access-Control-Allow-Origin': '*'
        }
      });
    } catch (err) {
      return new Response(`Internal error: ${err.message}`, { status: 500 });
    }
  });
}

function formatCompact(sec) {
  const clamped = Math.max(0, Math.floor(sec || 0));
  const m = Math.floor(clamped / 60);
  const s = clamped % 60;
  return m > 0 ? `${m}m ${String(s).padStart(2, '0')}s` : `${s}s`;
}

function buildFullState() {
  const nowMs = Date.now();
  const settings = store.getSettings();
  const stats = store.getStats();
  const targetSeconds = settings.intervalMinutes * 60;
  const elapsed = timerEngine.elapsedActiveSeconds;
  const snoozeRemaining = timerEngine.snoozeRemainingSeconds(nowMs);
  const pauseRemaining = timerEngine.pauseRemainingSeconds(nowMs);
  const status = timerEngine.currentStatus(true);
  const remainingSeconds =
    snoozeRemaining > 0 ? snoozeRemaining : Math.max(0, targetSeconds - elapsed);

  return {
    settings,
    stats,
    monitor: {
      status,
      elapsedActiveSeconds: elapsed,
      targetSeconds,
      remainingSeconds,
      progressFraction: targetSeconds > 0 ? Math.min(1, Math.max(0, elapsed / targetSeconds)) : 0,
      snoozeRemainingSeconds: snoozeRemaining,
      pauseReason: timerEngine.pauseReason,
      pauseRemainingSeconds: pauseRemaining,
      lastAutoResetNotice,
      distanceState: {
        ...lastDistanceState,
        minTargetInches: settings.minDistanceInches,
        isSnoozed: distanceTracker.isSnoozed(nowMs)
      }
    }
  };
}

function broadcastState() {
  const state = buildFullState();
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send('state-update', state);
  }
  updateTrayUi(state);
}

function showMainWindow(bringToTop = false) {
  if (!mainWindow || mainWindow.isDestroyed()) {
    createMainWindow();
  }
  if (mainWindow.isMinimized()) {
    mainWindow.restore();
  }
  mainWindow.show();
  if (bringToTop) {
    mainWindow.setAlwaysOnTop(true, 'screen-saver');
    mainWindow.focus();
  } else {
    mainWindow.setAlwaysOnTop(false);
    mainWindow.focus();
  }
}

function hideMainWindowToTray() {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.setAlwaysOnTop(false);
    mainWindow.hide();
  }
}

function createMainWindow() {
  mainWindow = new BrowserWindow({
    width: 480,
    height: 760,
    minWidth: 420,
    minHeight: 640,
    title: 'BlinkCare',
    icon: path.join(getAssetsDir(), 'icon.png'),
    backgroundColor: '#0B1414',
    autoHideMenuBar: true,
    show: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      backgroundThrottling: false
    }
  });

  mainWindow.loadURL('blinkcare://app/index.html');

  mainWindow.on('close', (event) => {
    if (!isQuitting) {
      event.preventDefault();
      hideMainWindowToTray();
    }
  });

  mainWindow.webContents.on('did-finish-load', () => {
    broadcastState();
  });
}

function ensureOverlayWindow() {
  if (overlayWindow && !overlayWindow.isDestroyed()) return overlayWindow;

  const workArea = screen.getPrimaryDisplay().workArea;
  const width = 440;
  const height = 62;
  const x = Math.round(workArea.x + (workArea.width - width) / 2);
  const y = workArea.y + 18;

  overlayWindow = new BrowserWindow({
    width,
    height,
    x,
    y,
    frame: false,
    transparent: true,
    resizable: false,
    movable: false,
    minimizable: false,
    maximizable: false,
    skipTaskbar: true,
    focusable: false,
    alwaysOnTop: true,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'overlay-preload.js'),
      contextIsolation: true,
      nodeIntegration: false
    }
  });

  overlayWindow.setAlwaysOnTop(true, 'screen-saver');
  overlayWindow.setVisibleOnAllWorkspaces(true, { visibleOnFullScreen: true });
  overlayWindow.loadFile(path.join(__dirname, 'overlay.html'));
  return overlayWindow;
}

function showDistanceOverlay(currentInches, minTargetInches) {
  const win = ensureOverlayWindow();
  const payload = {
    currentInches: Math.max(1, Math.round(currentInches)),
    minTargetInches
  };
  if (win.webContents.isLoading()) {
    win.webContents.once('did-finish-load', () => {
      if (!win.isDestroyed()) {
        win.webContents.send('distance-warning', payload);
        win.showInactive();
      }
    });
  } else {
    win.webContents.send('distance-warning', payload);
    if (!win.isVisible()) {
      win.showInactive();
    }
  }
}

function hideDistanceOverlay() {
  if (overlayWindow && !overlayWindow.isDestroyed() && overlayWindow.isVisible()) {
    overlayWindow.hide();
  }
}

function triggerBlinkReminderNow() {
  const settings = store.getSettings();
  hideDistanceOverlay();

  if (settings.autoOpenOnReminder) {
    showMainWindow(true);
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('open-prompt', {
        intervalMinutes: settings.intervalMinutes,
        playChime: settings.soundEnabled
      });
    }
  } else if (Notification.isSupported()) {
    const notif = new Notification({
      title: 'Time to blink \uD83D\uDC40',
      body: `${settings.intervalMinutes} min of active screen use · Take a 60s BlinkCare break.`,
      icon: path.join(getAssetsDir(), 'icon.png')
    });
    notif.on('click', () => {
      showMainWindow(true);
      if (mainWindow && !mainWindow.isDestroyed()) {
        mainWindow.webContents.send('open-prompt', {
          intervalMinutes: settings.intervalMinutes,
          playChime: false
        });
      }
    });
    notif.show();
  }
}

function createTray() {
  const iconPath = path.join(getAssetsDir(), 'tray-icon.png');
  tray = new Tray(iconPath);
  tray.setToolTip('BlinkCare · Active Eye Protection');
  tray.on('click', () => {
    if (mainWindow && mainWindow.isVisible()) {
      mainWindow.focus();
    } else {
      showMainWindow(false);
    }
  });
  updateTrayUi(buildFullState());
}

function updateTrayUi(state) {
  if (!tray) return;
  const m = state.monitor;
  const distText =
    m.distanceState.currentDistanceInches != null
      ? ` · ${Math.round(m.distanceState.currentDistanceInches)}"`
      : '';

  const statusLine =
    m.status === 'PAUSED_MANUAL'
      ? `Paused (${PAUSE_REASONS[m.pauseReason] || 'Manual'})`
      : m.status === 'PAUSED_IDLE'
        ? 'Paused (Idle / Locked)'
        : m.status === 'REMINDER_DUE'
          ? 'Time to blink!'
          : `Next break in ${formatCompact(m.remainingSeconds)}`;

  tray.setToolTip(`BlinkCare · ${statusLine}${distText}`);

  const contextMenu = Menu.buildFromTemplate([
    { label: `BlinkCare — ${statusLine}`, enabled: false },
    { type: 'separator' },
    {
      label: 'Open BlinkCare',
      click: () => showMainWindow(false)
    },
    {
      label: 'Start 60s Blink Break Now',
      click: () => {
        showMainWindow(true);
        timerEngine.setExerciseActive(true, Date.now());
        hideDistanceOverlay();
        if (mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.webContents.send('open-exercise');
        }
        broadcastState();
      }
    },
    { type: 'separator' },
    {
      label: m.status === 'PAUSED_MANUAL' ? 'Resume Reminders' : 'Pause Reminders',
      submenu:
        m.status === 'PAUSED_MANUAL'
          ? [
              {
                label: 'Resume Now',
                click: () => {
                  timerEngine.setManualPause(false, Date.now());
                  broadcastState();
                }
              }
            ]
          : [
              {
                label: 'Meeting (1 hour)',
                click: () => pauseForMode('MEETING', 3600)
              },
              {
                label: 'Gaming (1 hour)',
                click: () => pauseForMode('GAMING', 3600)
              },
              {
                label: 'Presentation (1 hour)',
                click: () => pauseForMode('PRESENTATION', 3600)
              },
              {
                label: 'Pause Until Resumed',
                click: () => pauseForMode('MANUAL', null)
              }
            ]
    },
    {
      label: 'Reset Timer',
      click: () => {
        timerEngine.resetTimer(Date.now());
        lastAutoResetNotice = false;
        broadcastState();
      }
    },
    { type: 'separator' },
    {
      label: 'Quit BlinkCare',
      click: () => {
        isQuitting = true;
        app.quit();
      }
    }
  ]);

  tray.setContextMenu(contextMenu);
}

function pauseForMode(reason, durationSeconds) {
  const delta = timerEngine.setManualPause(true, Date.now(), reason, durationSeconds);
  if (delta > 0) store.addActiveScreenSeconds(delta);
  hideDistanceOverlay();
  broadcastState();
}

function applyAutoStartSetting(enabled) {
  if (!app.isPackaged) return;
  try {
    app.setLoginItemSettings({
      openAtLogin: Boolean(enabled),
      openAsHidden: true
    });
  } catch (_) {
    // Ignore on unsupported platforms
  }
}

function startMonitorLoop() {
  if (tickInterval) return;

  powerMonitor.on('lock-screen', () => {
    isScreenLocked = true;
    const settings = store.getSettings();
    const res = timerEngine.setAwayState(
      { isIdle: true, isLocked: true },
      Date.now(),
      settings.resetOnLongIdle,
      settings.longIdleResetMinutes * 60_000
    );
    if (res.deltaActiveSeconds > 0) store.addActiveScreenSeconds(res.deltaActiveSeconds);
    hideDistanceOverlay();
    broadcastState();
  });

  powerMonitor.on('unlock-screen', () => {
    isScreenLocked = false;
    const settings = store.getSettings();
    const res = timerEngine.setAwayState(
      { isIdle: false, isLocked: false },
      Date.now(),
      settings.resetOnLongIdle,
      settings.longIdleResetMinutes * 60_000
    );
    if (res.wasAutoReset) lastAutoResetNotice = true;
    broadcastState();
  });

  powerMonitor.on('suspend', () => {
    isScreenLocked = true;
    const settings = store.getSettings();
    timerEngine.setAwayState(
      { isIdle: true, isLocked: true },
      Date.now(),
      settings.resetOnLongIdle,
      settings.longIdleResetMinutes * 60_000
    );
    hideDistanceOverlay();
    broadcastState();
  });

  powerMonitor.on('resume', () => {
    isScreenLocked = false;
    const settings = store.getSettings();
    const res = timerEngine.setAwayState(
      { isIdle: false, isLocked: false },
      Date.now(),
      settings.resetOnLongIdle,
      settings.longIdleResetMinutes * 60_000
    );
    if (res.wasAutoReset) lastAutoResetNotice = true;
    broadcastState();
  });

  tickInterval = setInterval(() => {
    const nowMs = Date.now();
    const settings = store.getSettings();
    const idleSec = powerMonitor.getSystemIdleTime();
    const isIdle = idleSec >= IDLE_THRESHOLD_SECONDS;

    const awayRes = timerEngine.setAwayState(
      { isIdle, isLocked: isScreenLocked },
      nowMs,
      settings.resetOnLongIdle,
      settings.longIdleResetMinutes * 60_000
    );
    if (awayRes.deltaActiveSeconds > 0) {
      store.addActiveScreenSeconds(awayRes.deltaActiveSeconds);
    }
    if (awayRes.wasAutoReset) {
      lastAutoResetNotice = true;
    }

    const tickRes = timerEngine.tick(nowMs, settings.intervalMinutes * 60);
    if (tickRes.deltaActiveSeconds > 0) {
      store.addActiveScreenSeconds(tickRes.deltaActiveSeconds);
      if (lastAutoResetNotice && timerEngine.elapsedActiveSeconds >= 5) {
        lastAutoResetNotice = false;
      }
    }

    if (tickRes.reminderTriggered) {
      triggerBlinkReminderNow();
    }

    if (isIdle || isScreenLocked || timerEngine.isManuallyPaused || timerEngine.isExerciseActive) {
      hideDistanceOverlay();
    }

    tickCounter++;
    // Broadcast live state to UI every second; tray updates smoothly too
    broadcastState();
  }, 1000);
}

function registerIpcHandlers() {
  ipcMain.handle('get-state', () => buildFullState());
  ipcMain.handle('get-mediapipe-paths', () => getMediaPipePaths());

  ipcMain.handle('update-settings', (_event, patch) => {
    const updated = store.updateSettings(patch);
    applyAutoStartSetting(updated.autoStartOnLogin);
    if (!updated.distanceMonitorEnabled) {
      distanceTracker.reset();
      lastDistanceState = {
        ...lastDistanceState,
        isMonitoringActive: false,
        isTooClose: false,
        currentDistanceInches: null,
        statusDetail: 'Distance guard turned off'
      };
      hideDistanceOverlay();
    }
    broadcastState();
    return updated;
  });

  ipcMain.handle('toggle-pause', () => {
    const nowMs = Date.now();
    const willPause = !timerEngine.isManuallyPaused;
    const delta = timerEngine.setManualPause(willPause, nowMs, 'MANUAL', null);
    if (delta > 0) store.addActiveScreenSeconds(delta);
    if (willPause) hideDistanceOverlay();
    broadcastState();
    return buildFullState();
  });

  ipcMain.handle('pause-for-mode', (_event, { reason, durationSeconds }) => {
    pauseForMode(reason || 'MANUAL', durationSeconds || null);
    return buildFullState();
  });

  ipcMain.handle('resume-tracking', () => {
    timerEngine.setManualPause(false, Date.now());
    broadcastState();
    return buildFullState();
  });

  ipcMain.handle('reset-timer', () => {
    timerEngine.resetTimer(Date.now());
    lastAutoResetNotice = false;
    broadcastState();
    return buildFullState();
  });

  ipcMain.handle('snooze-reminder', () => {
    timerEngine.snooze(Date.now(), 300);
    hideMainWindowToTray();
    broadcastState();
    return buildFullState();
  });

  ipcMain.handle('skip-reminder', () => {
    timerEngine.skipReminder(Date.now());
    lastAutoResetNotice = false;
    hideMainWindowToTray();
    broadcastState();
    return buildFullState();
  });

  ipcMain.handle('exercise-started', () => {
    const delta = timerEngine.setExerciseActive(true, Date.now());
    if (delta > 0) store.addActiveScreenSeconds(delta);
    hideDistanceOverlay();
    broadcastState();
  });

  ipcMain.handle('exercise-finished', (_event, { completed, blinksCompleted }) => {
    const nowMs = Date.now();
    timerEngine.setExerciseActive(false, nowMs);
    if (completed) {
      store.recordBlinkSession(blinksCompleted || TOTAL_BLINKS_LOGGED, '60s BlinkCare Break');
      timerEngine.resetTimer(nowMs);
      lastAutoResetNotice = false;
    }
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.setAlwaysOnTop(false);
    }
    broadcastState();
    return buildFullState();
  });

  ipcMain.handle('test-reminder-now', () => {
    triggerBlinkReminderNow();
  });

  ipcMain.handle('test-auto-open-5s', () => {
    hideMainWindowToTray();
    setTimeout(() => {
      if (!isQuitting) {
        triggerBlinkReminderNow();
      }
    }, 5000);
  });

  ipcMain.handle('snooze-distance', () => {
    distanceTracker.snooze(Date.now(), 600);
    lastDistanceState = { ...lastDistanceState, isTooClose: false, isSnoozed: true };
    hideDistanceOverlay();
    broadcastState();
  });

  ipcMain.on('overlay-snooze-distance', () => {
    distanceTracker.snooze(Date.now(), 600);
    lastDistanceState = { ...lastDistanceState, isTooClose: false, isSnoozed: true };
    hideDistanceOverlay();
    broadcastState();
  });

  ipcMain.on('distance-sample', (_event, sample) => {
    const nowMs = Date.now();
    const settings = store.getSettings();
    const status = timerEngine.currentStatus(true);
    const monitorAllowed =
      settings.distanceMonitorEnabled &&
      status !== 'PAUSED_MANUAL' &&
      status !== 'PAUSED_IDLE' &&
      status !== 'EXERCISE_IN_PROGRESS';

    if (!monitorAllowed) {
      hideDistanceOverlay();
      return;
    }

    if (sample.error) {
      lastDistanceState = {
        ...lastDistanceState,
        isMonitoringActive: true,
        isCameraBusy: Boolean(sample.isCameraBusy),
        isNoFaceDetected: Boolean(sample.isNoFaceDetected),
        statusDetail: sample.statusDetail || null
      };
      broadcastState();
      return;
    }

    if (typeof sample.rawInches === 'number') {
      const decision = distanceTracker.recordSample(
        sample.rawInches,
        settings.minDistanceInches,
        nowMs
      );
      lastDistanceState = {
        isMonitoringActive: true,
        currentDistanceInches: decision.smoothedInches,
        minTargetInches: settings.minDistanceInches,
        isTooClose: decision.isTooClose,
        isCameraBusy: false,
        isNoFaceDetected: false,
        isSnoozed: distanceTracker.isSnoozed(nowMs),
        statusDetail: null
      };

      if (decision.isTooClose) {
        showDistanceOverlay(decision.smoothedInches, settings.minDistanceInches);
        if (decision.shouldAlertNow && settings.soundEnabled && mainWindow && !mainWindow.isDestroyed()) {
          mainWindow.webContents.send('play-distance-chime');
        }
      } else {
        hideDistanceOverlay();
      }
      broadcastState();
    }
  });
}

app.whenReady().then(() => {
  registerBlinkCareProtocol();

  // Automatically allow webcam access inside BlinkCare's local renderer
  session.defaultSession.setPermissionCheckHandler((_webContents, permission) => {
    if (permission === 'media' || permission === 'camera') return true;
    return false;
  });
  session.defaultSession.setPermissionRequestHandler((_webContents, permission, callback) => {
    if (permission === 'media' || permission === 'camera') {
      callback(true);
    } else {
      callback(false);
    }
  });

  store = new BlinkStore(app.getPath('userData'));
  timerEngine = new DesktopTimerEngine(Date.now());
  distanceTracker = new DistanceAlertTracker();

  applyAutoStartSetting(store.getSettings().autoStartOnLogin);
  registerIpcHandlers();
  createMainWindow();
  createTray();
  startMonitorLoop();
});

app.on('before-quit', () => {
  isQuitting = true;
  if (tickInterval) {
    clearInterval(tickInterval);
    tickInterval = null;
  }
  hideDistanceOverlay();
});

app.on('window-all-closed', () => {
  // Keep running silently in the system tray on Windows/Linux
});
