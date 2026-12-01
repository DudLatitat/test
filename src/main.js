const { app, BrowserWindow, Menu, ipcMain, shell, dialog } = require('electron');
const path = require('path');
const fs = require('fs');

const CONFIG_PATH = path.join(app.getPath('userData'), 'config.json');

function loadConfig() {
  try {
    return JSON.parse(fs.readFileSync(CONFIG_PATH, 'utf8'));
  } catch {
    return {};
  }
}

function saveConfig(cfg) {
  fs.mkdirSync(path.dirname(CONFIG_PATH), { recursive: true });
  fs.writeFileSync(CONFIG_PATH, JSON.stringify(cfg, null, 2));
}

// Accepts "192.168.1.50:8080", "http://host:port/path", "myserver.local", etc.
function normalizeUrl(input) {
  let s = String(input || '').trim();
  if (!s) throw new Error('Please enter an address.');
  if (!/^https?:\/\//i.test(s)) s = 'http://' + s;
  const u = new URL(s);
  if (!u.hostname) throw new Error('That address does not look valid.');
  return u.toString();
}

let config = loadConfig();
let win = null;

function serverOrigin() {
  try {
    return new URL(config.url).origin;
  } catch {
    return null;
  }
}

function showSetup(errorMessage) {
  const query = {};
  if (config.url) query.current = config.url;
  if (errorMessage) query.error = errorMessage;
  win.loadFile(path.join(__dirname, 'setup.html'), { query });
}

function loadServer() {
  if (!config.url) return showSetup();
  win.loadURL(config.url);
}

function buildMenu() {
  const isMac = process.platform === 'darwin';
  const template = [
    ...(isMac ? [{ role: 'appMenu' }] : []),
    {
      label: 'Hermes',
      submenu: [
        { label: 'Home', accelerator: 'CmdOrCtrl+Shift+H', click: () => loadServer() },
        { label: 'Change Server Address…', accelerator: 'CmdOrCtrl+,', click: () => showSetup() },
        { type: 'separator' },
        { label: 'Back', accelerator: 'Alt+Left', click: () => win.webContents.navigationHistory.canGoBack() && win.webContents.navigationHistory.goBack() },
        { label: 'Forward', accelerator: 'Alt+Right', click: () => win.webContents.navigationHistory.canGoForward() && win.webContents.navigationHistory.goForward() },
        { role: 'reload' },
        { role: 'forceReload' },
        { type: 'separator' },
        isMac ? { role: 'close' } : { role: 'quit' },
      ],
    },
    { role: 'editMenu' },
    {
      label: 'View',
      submenu: [
        { role: 'resetZoom' },
        { role: 'zoomIn' },
        { role: 'zoomOut' },
        { type: 'separator' },
        { role: 'togglefullscreen' },
        { role: 'toggleDevTools' },
      ],
    },
    { role: 'windowMenu' },
  ];
  Menu.setApplicationMenu(Menu.buildFromTemplate(template));
}

function createWindow() {
  const bounds = config.bounds || { width: 1200, height: 850 };
  win = new BrowserWindow({
    ...bounds,
    minWidth: 480,
    minHeight: 400,
    title: 'Hermes',
    backgroundColor: '#111318',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: true,
    },
  });

  // Remember window size/position between launches.
  const rememberBounds = () => {
    if (!win.isMaximized() && !win.isMinimized()) {
      config.bounds = win.getBounds();
      saveConfig(config);
    }
  };
  win.on('resize', rememberBounds);
  win.on('move', rememberBounds);

  // Links to other sites open in your normal browser; Hermes links stay in the app.
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (new URL(url).origin === serverOrigin()) return { action: 'allow' };
    if (/^https?:/i.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (event, url) => {
    const origin = serverOrigin();
    if (url.startsWith('file:') || !origin) return;
    if (new URL(url).origin !== origin) {
      event.preventDefault();
      shell.openExternal(url);
    }
  });

  // Server unreachable -> show the setup screen with the error and a retry button.
  win.webContents.on('did-fail-load', (_e, code, desc, url, isMainFrame) => {
    if (!isMainFrame || code === -3 /* ABORTED, e.g. redirects */) return;
    showSetup(`Could not reach ${url}\n(${desc})`);
  });

  buildMenu();
  loadServer();
}

// Allow a self-signed HTTPS certificate, but only for the server you configured.
app.on('certificate-error', (event, _wc, url, _err, _cert, callback) => {
  if (serverOrigin() && new URL(url).origin === serverOrigin()) {
    event.preventDefault();
    callback(true);
  } else {
    callback(false);
  }
});

ipcMain.handle('hermes:connect', (_e, rawUrl) => {
  try {
    config.url = normalizeUrl(rawUrl);
    saveConfig(config);
    loadServer();
    return { ok: true };
  } catch (err) {
    return { ok: false, error: err.message };
  }
});

ipcMain.handle('hermes:retry', () => {
  loadServer();
});

app.whenReady().then(() => {
  // Grant mic/camera/notification permissions only to your Hermes server.
  const { session } = require('electron');
  session.defaultSession.setPermissionRequestHandler((wc, _perm, callback, details) => {
    try {
      callback(new URL(details.requestingUrl || wc.getURL()).origin === serverOrigin());
    } catch {
      callback(false);
    }
  });

  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

process.on('uncaughtException', (err) => {
  dialog.showErrorBox('Hermes Desktop error', String(err && err.stack ? err.stack : err));
});
