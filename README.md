# SnapComplete Bubble

An unofficial Android floating-bubble wrapper for [SnapComplete](https://snapcomplete.com)'s live *Marvel Snap* match overlay (`https://snapcomplete.com/play/matches/overlay`).

Designed so you can toggle the live overlay open and closed with a single tap over *Marvel Snap* without leaving the game or relying on browser Picture-in-Picture support.

## Features

- **Draggable Square Floating Bubble:** Snaps flush to the left or right edge of the screen with configurable size (`28–56 dp`); tap to expand or collapse the overlay card, or drag to the bottom `×` target to close completely.
- **Persistent WebView:** Keeps your live match connection active while collapsed (`View.INVISIBLE` + non-touchable `1×1` window) so reopening is instant.
- **Direct `<canvas>` Overlay Rendering:** Hooks SnapComplete's offscreen `<canvas>` stream and renders it directly inside the floating card, avoiding WebView `captureStream()` video issues.
- **Deck / Draft Controls:** Polyfills `navigator.mediaSession` and `MediaMetadata` so `⏮ Deck` and `⏭ Deck` switch between your deck, your opponent's deck, or Draft picks.
- **Auto-Launch Overlay:** Automatically clicks SnapComplete's **Overlay** button once `/play/matches/overlay` finishes loading.
- **Floating Card Controls:** Drag top bar to move, drag bottom-right corner to resize, cycle opacity (`100%` / `85%` / `70%`), adjust text zoom (`A-` / `A+`), reload, collapse (`—`), or close (`×`).
- **Google Sign-In Compatible:** Uses a dedicated `LoginActivity` with popup (`onCreateWindow`) support, third-party cookies, and cleaned WebView headers.
- **Quick Settings Tile:** Toggle the bubble directly from Android's Quick Settings shade.

## Requirements

- **JDK 17**
- **Android SDK 36** (minSdk 26 / Android 8.0+)

## Build & Install

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows PowerShell:

```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## First-Run Setup

1. Open **SnapComplete Bubble** and grant **Display over other apps** and **Notifications**.
2. Tap **Sign In / Pick Overlay Page** and sign in with your SnapComplete account (Google OAuth supported).
3. Tap **Start Bubble** (or use the **SnapComplete** Quick Settings tile).
4. Launch *Marvel Snap* and tap the floating bubble whenever you want to peek at the overlay.
