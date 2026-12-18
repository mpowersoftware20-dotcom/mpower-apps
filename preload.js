// الجسر بين البرنامج ونظام التشغيل (window.MPD)
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('MPD', {
  desktop: true,
  backupNow: () => ipcRenderer.invoke('bk-now'),
  openBackups: () => ipcRenderer.invoke('bk-open'),
  backupDir: () => ipcRenderer.invoke('bk-dir'),
  version: () => ipcRenderer.invoke('app-ver'),
  checkUpdate: () => ipcRenderer.invoke('upd-check'),
  clip: () => ipcRenderer.invoke('clip-get'),
  clipClear: () => ipcRenderer.invoke('clip-clear')
});
