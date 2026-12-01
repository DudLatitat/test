const { contextBridge, ipcRenderer } = require('electron');

// Only the local setup screen gets this API — never the remote Hermes page.
if (window.location.protocol === 'file:') {
  contextBridge.exposeInMainWorld('hermes', {
    connect: (url) => ipcRenderer.invoke('hermes:connect', url),
    retry: () => ipcRenderer.invoke('hermes:retry'),
  });
}
