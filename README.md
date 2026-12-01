# Hermes Desktop

A small standalone desktop app that opens your self-hosted **Hermes** web UI in its own window. It works like a dedicated browser that only goes to your Hermes server.

## Features
- On first launch it asks for your server address (for example `192.168.1.50:8080` or `http://my-server.local:8080`) and remembers it.
- Opens straight into Hermes after that, and remembers the window size and position.
- **Hermes → Change Server Address…** (`Ctrl/Cmd + ,`) lets you change the address at any time.
- If the server can't be reached, it shows the error with **Retry** and **Connect** buttons instead of a blank window.
- Links to other websites open in your normal browser.
- Self-signed HTTPS certificates are accepted for your Hermes server only.
- Microphone, camera and notification access is granted to your Hermes server only.

## Get an installer (no build tools needed)
1. On GitHub, open **Actions → Build installers → Run workflow**.
2. When the run finishes, download the artifact for your OS:
   - Windows: `.exe` installer, or the portable `.exe`
   - macOS: `.dmg`. The app is unsigned, so the first time you open it, right-click it and choose **Open**.
   - Linux: `.AppImage` (run `chmod +x` on it first) or `.deb`

Pushing a tag such as `v1.0.0` also starts the build.

## Run or build it yourself
Requires Node.js 18 or newer.
```bash
npm install
npm start            # run in development
npm run dist         # build an installer for the OS you're on (output goes to dist/)
```

Settings are stored in `config.json` in the app's user-data folder:
- Windows: `%APPDATA%\Hermes Desktop`
- macOS: `~/Library/Application Support/Hermes Desktop`
- Linux: `~/.config/Hermes Desktop`
