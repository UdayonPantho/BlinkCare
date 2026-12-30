const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('blinkOverlay', {
  onDistanceWarning: (cb) => {
    ipcRenderer.on('distance-warning', (_e, data) => cb(data));
  },
  snooze10Min: () => ipcRenderer.send('overlay-snooze-distance')
});
