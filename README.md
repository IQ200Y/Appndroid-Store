<div align="center">

<img src="docs/screenshots/banner.jpg" alt="Appndroid Store" width="700" />

# Appndroid Store (`v3.0.0`)

[![Total Downloads](https://img.shields.io/github/downloads/IQ200Y/Appndroid-Store/total?style=for-the-badge&color=007AFF&label=Downloads)](https://github.com/IQ200Y/Appndroid-Store/releases)
[![Latest Downloads](https://img.shields.io/github/downloads/IQ200Y/Appndroid-Store/latest/total?style=for-the-badge&color=34C759&label=Latest%20Downloads)](https://github.com/IQ200Y/Appndroid-Store/releases/latest)
[![Latest Release](https://img.shields.io/github/v/release/IQ200Y/Appndroid-Store?style=for-the-badge&color=5856D6&label=Version)](https://github.com/IQ200Y/Appndroid-Store/releases/latest)
[![GitHub Stars](https://img.shields.io/github/stars/IQ200Y/Appndroid-Store?style=for-the-badge&color=FF9500&label=Stars)](https://github.com/IQ200Y/Appndroid-Store/stargazers)

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-34C759?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com)
[![Built With](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)
[![Telegram](https://img.shields.io/badge/Telegram-@appndroidstore-26A5E4?style=for-the-badge&logo=telegram&logoColor=white)](https://t.me/appndroidstore)
[![Instagram](https://img.shields.io/badge/Instagram-@qi10y-E4405F?style=for-the-badge&logo=instagram&logoColor=white)](https://instagram.com/qi10y)

**Appndroid Store** is an open-source, iOS-inspired Android App Store built with Kotlin, Jetpack Compose, and real-time GPU-accelerated Liquid Glass refraction. Designed for 120Hz fluidity across phones, foldables, and tablets, it brings editorial discovery, multi-mirror verification, silent Shizuku/Dhizuku/Root installation, and background auto-updates together in one unified experience.

</div>

---

<div align="center">

<img src="docs/screenshots/v3.0.0-banner.jpg" alt="Appndroid Store v3.0.0 — What's New" width="760" />

</div>

## Screenshots

| Phone · Today & Discovery | Phone · App Detail & Preview | Phone · Settings | Tablet · Adaptive Layout |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/phone-today.jpg" alt="Phone Today" width="210" /> | <img src="docs/screenshots/phone-detail.jpg" alt="Phone App Detail" width="210" /> | <img src="docs/screenshots/phone-settings.jpg" alt="Phone Settings" width="210" /> | <img src="docs/screenshots/tablet-layout.jpg" alt="Tablet Layout" width="260" /> |

---

## What's New in `v3.0.0`

- **Book-Style Foldable Support:** Automatic `Side` navigation bar on book-style foldables (`Pixel Fold`, `Galaxy Z Fold`, `OnePlus Open`, `Magic V`, `Mix Fold`, `X Fold`, `Find N`), hinge-aware **Dual-Tab** (two store tabs side by side) and organized **Single-Tab** inner screen layouts, plus Fold-only display & Dual-Tab app opening settings (`Same Half` / `Opposite Half` / `Full Screen`).
- **Floating `Side` Navigation Bar, Metaball Fusion & 7-Level Bar Width:** Vertical floating `Side` bar (`Left`/`Right` edge, vertical height slider, vertical tab transitions) with AGSL SDF metaball fusion for quick actions and the Download Queue orb, a **7-Level Bar Width** thickness slider (`1`–`7`), unified per-section Liquid Glass tuning, and iOS 26 specular app icon rims.
- **Archive & Regional Search + Advanced Liquid Glass Filters:** Search archived and regional apps alongside Play, F-Droid/IzzyOnDroid/FOSS, and GitHub Releases, with an anchored iOS 27 Liquid Glass **Search Filters** popup (`Sources`, `Sort By`, `Type`, `Price` & `Max Price`, `On Sale`, `No IAP`, `No Ads`, `Min Rating`, `Min Downloads`, `Age Rating`, `Max Size`, `Install Status`, `Compatible Only`) and **App Availability Alerts**.
- **`Dhizuku (Silent)` Installer, Download ETA & Update Controls:** Added Device-Owner `Dhizuku (Silent)` installs with `Root -> Shizuku -> Dhizuku -> Standard` failover, Android 12+ silent standard updates, smooth **Download ETA** in notifications & in-app UI, **Skip This Update**, **Per-App Auto-Update Selection**, customizable **External Store Button**, and power-user layout toggles (`Merge Updates with Installed Apps`, `Move Installed Apps to Settings`, `Auto-Open Keyboard on Search Tab`).
- **Performance, 32-bit Compatibility & Editorial Upgrades:** R8 + Baseline Profile AOT optimization, zero-freeze staged cold start, faster batched `Apps`/`Games`/`Arcade` feed loading with instant account switching, full-bleed video editorial cards in `Apps`, and improved 32-bit ABI compatibility.

---

## Key Features

- **Liquid Glass UI & 120Hz Performance:** Live optical backdrop refraction powered by `io.github.kyant0:backdrop` and `dev.chrisbanes.haze`, with `Liquid Glass`, `Frosted`, `Solid`, and `Custom` presets, optical Liquid Glass switches and sliders, floating top notifications, and full blur/shader bypass in `Solid` and `Battery Saver` modes for older devices.
- **Adaptive Phone & Tablet Layouts:** Responsive window-size-class layouts across Phone, Tablet Portrait, and Tablet Landscape, with customizable navigation bar positioning (`Auto`, `Top`, `Bottom`), display styles, sticky live preview, and reorderable tabs.
- **Multi-Source, F-Droid & GitHub Releases:** Supports `Google Play`, `APKPure`, `Uptodown`, `APKCombo`, `Aptoide`, `APKMirror`, built-in `F-Droid` / `IzzyOnDroid` + custom F-Droid repo URLs (with SHA-256 verification), and public GitHub Releases (`owner/repo` with optional local PAT and ABI matching).
- **Download Queue, Version History & Deep Links:** Pause/resume/retry/cancel Download Queue with configurable Max Concurrent Downloads (`1`–`5`), adaptive active-downloads indicator, Version History & downgrade support, Play Store / `market://` link handling, download speed limits, and network policies (`Auto`, `Wi-Fi Only`, `Mobile Data Only`).
- **Flexible Installer Engines, Auto-Updates & In-App Store Updater:** Supports `Auto`, `Shizuku (Silent)`, `Root (Silent)`, and `Standard` installs (including Split-APK / XAPK / APKS), per-app Ignore Updates, optional sideloaded app updates, APK auto-cleanup, WorkManager background auto-updates, and an in-app Store Self-Updater via GitHub Releases.
- **Global Localization:** Full native localization in **12 languages** (`English`, `العربية` with full RTL layout, `Deutsch`, `Español`, `Français`, `Italiano`, `日本語`, `한국어`, `Português`, `Русский`, `Türkçe`, and `简体中文`), alongside in-place App Description and What's New translation.
- **Personalization, Backup & Controls:** **12 selectable Home Screen App Icons**, Light & Dark themes, customizable Auto Battery Saver mode, Hidden / Not Recommended / Ignored management, and JSON Backup & Restore for settings and lists (without exporting credentials or tokens).

---

## Tech Stack

- **Language & UI:** Kotlin (`2.4.21`), Jetpack Compose (`BOM 2026.09.00`), Material 3, Navigation Compose
- **Optical Glass & Rendering:** `io.github.kyant0:backdrop` (`2.0.1`), `dev.chrisbanes.haze` (`2.1.0`: `haze`, `haze-glass`, `haze-blur`)
- **Media & Images:** Coil (`2.6.0`), AndroidX Media3 ExoPlayer + HLS (`1.5.1`)
- **Data & Networking:** OkHttp (`4.12.0`), Retrofit (`2.11.0`), Gson (`2.11.0`), Room (`2.7.2` + KSP), DataStore Preferences, Aurora `gplayapi` (`4.0.0`)
- **Background & Privileged Installers:** AndroidX WorkManager (`2.10.5`), `libsu` (`6.0.0`), Shizuku API/Provider (`13.1.5`)
- **Toolchain:** Gradle `9.8.2` Kotlin DSL, AGP `9.5.1`, JDK `17`, `minSdk 26`, `compileSdk 37`, `targetSdk 37`

---

## Building from Source

### Prerequisites

- **JDK 17** (for example, Android Studio's embedded JetBrains Runtime or Temurin 17)
- **Android SDK** with **API 37** (`compileSdk 37`, `buildToolsVersion "36.0.0"`)
- Configured `ANDROID_HOME` or root `local.properties` (automatically ignored by Git)

### Commands

Build the **Debug APK**:

```bash
./gradlew :app:assembleDebug
```

Build the **Release APK**:

```bash
./gradlew :app:assembleRelease
```

> **Signing note:** Out of the box, `:app:assembleRelease` falls back to debug signing so contributors can compile and test immediately without private keys. If you configure custom release signing for distribution, copy [`keystore.properties.example`](keystore.properties.example) to `keystore.properties` (already in `.gitignore`) and never commit `.jks`, `.keystore`, or credential files.

*(Optional)* Package a systemless KernelSU / Magisk ZIP module from the release APK:

```bash
chmod +x build_module.sh
./build_module.sh
```

---

## License, Attribution & Community

- **License:** Distributed under the **GNU General Public License v3.0** — see [`LICENSE`](LICENSE) for full terms.
- **Additional Terms (GPL-3.0 Sections 7(b) & 7(e)):** As detailed in [`NOTICE`](NOTICE), any fork, modified build, or redistribution **MUST** keep the original creator attribution (**`IQ200Y (YunsFarqed)`**) and the existing in-app **`Account -> About -> Credits`** screen intact and unaltered, and must clearly label modified distributions as unofficial builds.
- **Official Community Channels:**
  - **Telegram:** [t.me/appndroidstore](https://t.me/appndroidstore)
  - **Instagram:** [@qi10y](https://instagram.com/qi10y)

---

<div align="center">

**Made by IQ200Y (YunsFarqed)**

</div>
