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

A second app that opens Google Antigravity like a standalone app. It uses the official Antigravity icon, opens straight to your project, and uses a dark theme.

It runs Antigravity in Chrome, not a WebView, because Google blocks sign-in inside embedded WebViews. You stay signed in with the Google accounts already in Chrome. The app is a Trusted Web Activity, so it runs full-screen with no address bar once Chrome is told to trust it (below). Until then, Chrome shows a thin address bar.

## Remove the address bar (one-time setup)
Chrome normally hides the bar only after antigravity.google.com confirms it approves this app, which Google's site won't do. Chrome has a developer switch that skips that check for one site on your own phone. You set it with one command:

1. **Turn on Developer options:** go to *Settings → About phone → Software information* and tap **Build number** 7 times.
2. **Run this command once** in an `adb shell`. Choose one of:
   - **From a computer** with adb (USB debugging on):
     ```
     adb shell "echo '_ --disable-digital-asset-link-verification-for-url=\"https://antigravity.google.com\"' > /data/local/tmp/chrome-command-line"
     ```
   - **On the phone, no computer:** install **Shizuku** and **aShell** from the Play Store. Start Shizuku via *Wireless debugging* (Shizuku walks you through it). Then run this in aShell:
     ```
     echo '_ --disable-digital-asset-link-verification-for-url="https://antigravity.google.com"' > /data/local/tmp/chrome-command-line
     ```
3. **Enable the Chrome flag:** in Chrome, open `chrome://flags`, search **"command line"**, set **Enable command line on non-rooted devices** to *Enabled*, then tap **Relaunch**.
4. **Restart Chrome:** go to *Settings → Apps → Chrome → Force stop*. Then open the Antigravity app; the bar is gone.

This lasts across reboots. Clearing Chrome's data or resetting flags undoes it, so repeat steps 3–4 if the bar comes back. The skip applies only to antigravity.google.com.

## Shortcuts
Long-press the app icon for:
- **Change start page:** paste any Antigravity link.
- **Antigravity home:** opens the main page.

The app can't read Google's page, so there are no task-finished alerts or keep-screen-on.

## Build
```bash
./gradlew :antigravity:assembleRelease   # -> antigravity/build/outputs/apk/release/
```
The build downloads the Antigravity logo from gstatic.com, so the image isn't stored in this repo.
