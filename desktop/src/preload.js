const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('blinkCare', {
  getState: () => ipcRenderer.invoke('get-state'),
  getMediaPipePaths: () => ipcRenderer.invoke('get-mediapipe-paths'),
  updateSettings: (patch) => ipcRenderer.invoke('update-settings', patch),
  togglePause: () => ipcRenderer.invoke('toggle-pause'),
  pauseForMode: (reason, durationSeconds) =>
    ipcRenderer.invoke('pause-for-mode', { reason, durationSeconds }),
  resumeTracking: () => ipcRenderer.invoke('resume-tracking'),
  resetTimer: () => ipcRenderer.invoke('reset-timer'),
  snoozeReminder: () => ipcRenderer.invoke('snooze-reminder'),
  skipReminder: () => ipcRenderer.invoke('skip-reminder'),
  exerciseStarted: () => ipcRenderer.invoke('exercise-started'),
  exerciseFinished: (completed, blinksCompleted) =>
    ipcRenderer.invoke('exercise-finished', { completed, blinksCompleted }),
  testReminderNow: () => ipcRenderer.invoke('test-reminder-now'),
  testAutoOpen5s: () => ipcRenderer.invoke('test-auto-open-5s'),
  snoozeDistance: () => ipcRenderer.invoke('snooze-distance'),
  reportDistanceSample: (sample) => ipcRenderer.send('distance-sample', sample),

  onStateUpdate: (cb) => {
    const handler = (_e, state) => cb(state);
    ipcRenderer.on('state-update', handler);
    return () => ipcRenderer.removeListener('state-update', handler);
  },
  onOpenPrompt: (cb) => {
    const handler = (_e, data) => cb(data);
    ipcRenderer.on('open-prompt', handler);
    return () => ipcRenderer.removeListener('open-prompt', handler);
  },
  onOpenExercise: (cb) => {
    const handler = () => cb();
    ipcRenderer.on('open-exercise', handler);
    return () => ipcRenderer.removeListener('open-exercise', handler);
  },
  onPlayDistanceChime: (cb) => {
    const handler = () => cb();
    ipcRenderer.on('play-distance-chime', handler);
    return () => ipcRenderer.removeListener('play-distance-chime', handler);
  }
});
