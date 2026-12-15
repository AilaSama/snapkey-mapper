<p align="center"><img src=".github/readme/icon.png" width="96" alt="SnapKey Mapper icon"></p>

<p align="center">
  <b>English</b> | <a href="README.zh-CN.md">简体中文</a>
</p>

# SnapKey Mapper (Material 3 & Gemini Edition)

[![Latest release](https://img.shields.io/github/v/release/AilaSama/snapkey-mapper)](https://github.com/AilaSama/snapkey-mapper/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-green)](LICENSE)
[![Android 11+](https://img.shields.io/badge/Android-11%2B-3DDC84)](https://developer.android.com/)

A root-free, open-source fork of [Damien-llado/snapkey-mapper](https://github.com/Damien-llado/snapkey-mapper) that remaps the OPPO **Snap Key**, OnePlus **Plus Key** (and other ColorOS system key log events) to any app, link, or phone action — redesigned with **Material Design 3 (Material You Dynamic Color)** and enhanced with **Shizuku-powered native Gemini floating overlay presets** for **ColorOS 17 / Android 17**.

> [!IMPORTANT]
> **Verification Note**  
> The Gemini floating overlay modifications have **only been verified on OPPO Reno16 (`PMM110`, ColorOS 17.0.0.101 / Android 17)**. Because the implementation relies on the standard AOSP system keycode `KEYCODE_ASSIST (219)` (short press & long press) with no device-specific hardcoding, it should be compatible with other OPPO / OnePlus / Realme devices running ColorOS 17 / OxygenOS 17 (and Android 12–17). Feedback from other devices is welcome.

**[Download Latest APK (Releases)](https://github.com/AilaSama/snapkey-mapper/releases/latest)** · [Upstream Project](https://github.com/Damien-llado/snapkey-mapper) · [Third-Party Notices](THIRD-PARTY-NOTICES.md) · [Report an Issue](https://github.com/AilaSama/snapkey-mapper/issues/new)

---

## Key Changes (vs. Upstream)

1. **Material Design 3 (Material You) UI Redesign**
   * Automatic **Dynamic Color** wallpaper theming on Android 12–17 (full light & dark M3 tonal roles), with a refined M3 fallback palette on Android 11.
   * Extra-large `28dp` tonal cards, full-pill Filled / Tonal / Outlined buttons, M3 segmented gesture controls with active checkmarks, and a Dynamic Color phone illustration.
   * Built-in **live Shizuku status & one-tap authorization chip** right inside the home hero card.
2. **Two Native Gemini Floating Overlay Presets under *Assistant* (ColorOS 17 / Android 17)**
   * On Android 17 / ColorOS 17, standard third-party `startActivity(ACTION_ASSIST / VOICE_COMMAND)` intents no longer open the native Gemini floating overlay. This edition solves it cleanly via **Shizuku** using system-level `KEYCODE_ASSIST`:
     * **Gemini overlay · Circle to Ask (219)** (`snapkey:gemini`): runs `input keyevent 219` to summon the native Gemini bottom overlay with Circle to Ask.
     * **Gemini overlay · Voice input (long 219)** (`snapkey:gemini-voice`): runs `input keyevent --longpress 219` to directly launch the native Gemini voice listening overlay.
   * Both presets can be chained after **Only when unlocked** (`snapkey:unlocked-only`) to prevent accidental pocket triggers.
3. **ColorOS 17 Compatibility & Upstream Bug Fixes**
   * **Fixed custom `intent:` misidentification**: fixed `Recipes.forLink()` matching every custom `intent:` link as *"Write an email to someone"* (`gmail-compose-to-person`).
   * **Improved package visibility & intent resolution**: added `QUERY_ALL_PACKAGES` and assistant `<queries>`, plus explicit exported-activity fallback resolution when implicit `intent:` launches fail.
   * **Single-line ColorOS key log support**: preserves upstream `KEYCODE_ACTION_BUTTON_CLICK` (single / double / triple / long press) while also supporting single-line ColorOS system log patterns (such as `PowerKey:onLongPress`).

---

## Quick Start

### 1. Download & Install
Grab an APK from [GitHub Releases](https://github.com/AilaSama/snapkey-mapper/releases/latest):
* **`snapkey-mapper-gemini-full.apk`**: includes in-app local Wireless Debugging setup to grant `READ_LOGS` without a PC or Shizuku.
* **`snapkey-mapper-gemini-lite.apk` (ultra-lightweight, recommended if using Shizuku)**: no `INTERNET` permission; with **Shizuku** authorized it reads logs directly under `uid 2000` (no PC ADB command required).

> If you already have the upstream release installed, uninstall it first (different signing keys). Upgrades between releases of this fork install in-place without uninstalling.

### 2. Required Permissions (ColorOS / OxygenOS)
1. Open **App info → ⋮ → Allow restricted settings** (required by Android for sideloaded apps).
2. Follow the in-app setup to enable **Display over other apps** and **Display pop-up windows while running in the background**.
3. **Important on ColorOS (prevents background freezing)**: open **App info → Battery usage** and enable **Allow background activity / Fully allow background behavior** (otherwise ColorOS HANS freezes the app when another app is in foreground, causing key presses to queue up until you reopen SnapKey Mapper).
4. Authorize **Shizuku** (recommended — automatically satisfies persistent log reading + Gemini `219`), or grant `READ_LOGS` via Full edition's in-app setup / PC ADB.

### 3. Enable the Gemini Overlay Presets (219 / Long 219)
1. In **Settings → Apps → Default apps → Digital assistant app**, select **Google**, and ensure **Gemini** is selected as your assistant inside the Google / Gemini app settings.
2. Install and start **[Shizuku](https://shizuku.rikka.app/)** (root-free via Wireless Debugging).
3. Open SnapKey Mapper and tap the **Authorize Shizuku** chip on the hero card until it shows **Shizuku ready**.
4. Pick a gesture (single / double / triple / long) → **Browse the shortcut library → Assistant**, and choose:
   * **Gemini overlay · Circle to Ask (219)**
   * **Gemini overlay · Voice input (long 219)**

---

## Build from Source

GitHub Actions (`.github/workflows/build-apk.yml`) automatically runs unit tests and publishes Full & Lite APKs to Releases on code pushes to `main`.

To build locally (JDK 17 + Android SDK 35):
```bash
./gradlew testFullDebugUnitTest assembleFullDebug assembleLiteDebug
```

---

## Contributors & Credits

* **[Damien-llado](https://github.com/Damien-llado)** — Creator of upstream [SnapKey Mapper](https://github.com/Damien-llado/snapkey-mapper)
* **[AilaSama](https://github.com/AilaSama)** — Fork maintainer and real-device testing
* **Gemini** (Google DeepMind) — ColorOS 17 / Android 17 diagnostics, Shizuku `219` / `--longpress 219` integration, bug fixes, and Material Design 3 UI redesign
* Thanks also to **Claude** (upstream ecosystem) and **[Shizuku](https://github.com/RikkaApps/Shizuku)**

---

## License & Disclaimer

* Licensed under the **MIT License** — see [LICENSE](LICENSE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
* Independent community fork; not affiliated with or endorsed by OPPO, OnePlus, Google, Gemini, or the upstream author.
