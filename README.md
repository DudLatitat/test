# Hermes for Android

A small Android app that opens your self-hosted **Hermes** web UI full-screen, like a native app, with no browser address bar or tabs.

## Install
1. Download `Hermes.apk` to your phone. Get it from **Actions → Build APK → Run workflow → (open the finished run) → Hermes-apk** on GitHub, or build it yourself (see below).
2. Open the file. When Android asks, allow your browser or file manager to **install unknown apps**.
3. Open **Hermes** and enter your server address, for example `192.168.1.50:8080`.

Your phone must be able to reach the server: be on the same Wi-Fi, or use a VPN such as Tailscale or WireGuard when you're away from home.

## Features
- Remembers your server address and opens straight into Hermes.
- **Change server:** long-press the Hermes app icon → *Change server*.
- If the server can't be reached, it shows the error with **Retry** and **Connect** buttons.
- Plain `http://` addresses work, which is the usual setup on a home network.
- Self-signed HTTPS certificates are accepted for your Hermes server only.
- Back button navigates within Hermes.
- File and image uploads use the Android file picker.
- Microphone and camera access (e.g. voice input) is asked for only when Hermes requests it.
- Links to other websites open in your normal browser.
- **Task-finished alerts:** while Hermes is working (a Stop button is showing), the app keeps the screen on. If you leave the app, it shows a quiet "Hermes is working…" notification so Android doesn't freeze it, then alerts you when the task finishes. Notifications Hermes sends itself are also shown as Android notifications. Finished tasks are grouped into one "Hermes" conversation notification; long-press it → **Priority** to keep it at the top of the shade.
- Status and navigation bars take on the page's colors.
- Supports light and dark mode, and keeps the screen clear of the keyboard and notch.

## Build it yourself
Requires JDK 17+ and the Android SDK (`ANDROID_HOME` set).
```bash
./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

Note: the APK is signed with the build machine's debug key. An APK built on a different machine or CI run has a different key, so Android will refuse to install it over the old one. Uninstall Hermes first, then install the new APK. You'll need to re-enter the server address.

---

# Antigravity for Android (`antigravity/`)

A second app that opens Google Antigravity like a standalone app. It has its own icon, opens straight to your project, and uses a dark theme.

- **Why it's different from Hermes:** it opens in a Chrome Custom Tab, not a WebView, because Google blocks sign-in inside embedded WebViews. You stay signed in with the Google accounts already in Chrome.
- **Address bar:** a thin address bar remains at the top. Android only lets an app fully hide it for websites the app owner controls. It slides away as you scroll.
- **Long-press the icon** for these shortcuts:
  - **Change start page:** paste any Antigravity link.
  - **Antigravity home:** opens the main page.
- No task-finished alerts or keep-screen-on. The app can't read Google's page, so it can't tell when a task finishes.

Build it with `./gradlew :antigravity:assembleRelease`. The APK is written to `antigravity/build/outputs/apk/release/`.
