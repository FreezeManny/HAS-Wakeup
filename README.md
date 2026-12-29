<p align="left">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="custom_components/nightarc/brand/dark_logo.png">
    <source media="(prefers-color-scheme: light)" srcset="custom_components/nightarc/brand/logo.png">
    <img alt="NightArc" src="custom_components/nightarc/brand/logo.png" height="64">
  </picture>
</p>

**NightArc** is a calm, open-source Android sleep & wakeup clock with native **Home Assistant** integration.

Designed around a single daily sleep schedule (bedtime, wakeup time, and sleep duration), NightArc keeps your bedside alarm simple and distraction-free while pushing real-time alarm state and lifecycle events directly to Home Assistant over a local webhook — no polling and no Long-Lived Access Token required.

## Table of Contents

- [Features](#features)
- [Home Assistant Integration (HACS)](#home-assistant-integration-hacs)
- [Download](#download)
- [Development](#development)
- [Common Issues](#common-issues)
- [License & Credits](#license--credits)

## Features

### Sleep & Wakeup Schedule
- **Single daily schedule** directly on the main screen (bedtime, wakeup time, and calculated sleep duration)
- **Live countdown** banner showing time until the next wakeup
- **Skip next wakeup** (with confirmation) and one-off date override without altering your daily rhythm
- **Dedicated snooze card** with configurable snooze duration (1–120 minutes)
- **Compact lock screen next-wakeup widget**
- **Flexible dismiss & snooze actions:** flip or shake device, power/volume buttons, or math challenges
- **Custom ringtones** (including random playback), gentle volume crescendo, vibration, and flash

### Design & Privacy
- **Material Design 3** with light, dark, system, and true black AMOLED themes
- **Dynamic colors** on Android 12+ and customizable alarm display
- **Privacy-first:** completely offline by default; network access is only used when you explicitly configure a Home Assistant address and API key
- **Direct Boot** support and backup/restore of app settings

## Home Assistant Integration (HACS)

This repository includes a Home Assistant custom integration (`custom_components/nightarc/`) for one-way webhook sync (`Phone → Home Assistant`) with instant `local_push` updates and automatic retry when connectivity returns.

### 1. Install via HACS
1. In Home Assistant, open **HACS → Custom repositories**.
2. Add `https://github.com/FreezeManny/NightArc` with category **Integration**, install **NightArc**, and restart Home Assistant.
3. Go to **Settings → Devices & Services → Add Integration → NightArc**, enter your phone's name, and copy the generated **API key** (you can view or rotate it anytime under **Configure**).

### 2. Connect the Android App
1. Open **NightArc → Settings → Home Assistant**.
2. Enter your **Home Assistant address** (e.g. `https://homeassistant.example.com` or `http://192.168.1.10:8123`), paste the **API key**, enable **Home Assistant sync**, and tap **Sync now**.

### Entities Created (per phone)

| Entity | Type | Description |
| --- | --- | --- |
| `sensor.<phone>_next_wakeup` | `timestamp` | Next scheduled wakeup timestamp (ideal for pre-alarm offsets) |
| `sensor.<phone>_state` | `enum` | `disabled`, `scheduled`, `upcoming`, `ringing`, `snoozed`, `missed` |
| `sensor.<phone>_wakeup_time` | `string` | Configured daily wakeup time (`HH:MM`) |
| `sensor.<phone>_bedtime` | `string` | Configured daily bedtime (`HH:MM`) |
| `sensor.<phone>_sleep_duration` | `duration` | Sleep duration in minutes |
| `binary_sensor.<phone>_ringing` | `binary_sensor` | `on` while the wakeup alarm is actively ringing |
| `binary_sensor.<phone>_snoozed` | `binary_sensor` | `on` while snoozed (includes `snoozed_until` attribute) |
| `binary_sensor.<phone>_enabled` | `binary_sensor` | `on` when the daily wakeup schedule is enabled |
| `event.<phone>_wakeup` | `event` | Discrete lifecycle events: `upcoming`, `ringing`, `snoozed`, `skipped`, `dismissed`, `missed` |

## Download

[<img src="images/badge_github.png" alt="Get it on GitHub" height="72">](https://github.com/FreezeManny/NightArc/releases)
[<img src="images/badge_obtainium.png" alt="Get it on Obtainium" height="72">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/FreezeManny/NightArc/releases)

> [!NOTE]
> **Build variants** (`Release`, `Nightly`, and `Debug`) use distinct application IDs and icon tints so they can be installed side by side without conflict.

## Development

This repository includes an Android [devcontainer](.devcontainer/devcontainer.json) with JDK 21, the Android SDK, `adb`, and `just`, along with persistent volumes for `.android` keys/keystore and Gradle cache.

### 1. Start and enter the devcontainer
```bash
devcontainer up --workspace-folder .
devcontainer exec --workspace-folder . bash
```

### 2. Build, install & launch on a connected Android phone (USB)
Make sure **USB debugging** is enabled on your phone and plugged in via USB. Inside the container:
```bash
adb devices
cd android-app && ./gradlew installDebug
adb shell am start -n io.github.freezemanny.nightarc.debug/com.best.deskclock.DeskClock
```
*(Or from the repo root using `just`: `just install && just launch`.)*

### 3. Run tests & view logs
```bash
just test-android   # Android JVM unit tests
just test-ha        # Home Assistant integration unit tests
just logs           # Tail live logcat for NightArc Debug
```

### Troubleshooting ADB in the container
- **Host `adb` conflict:** only one `adb` server can own a USB device at a time. If `adb devices` is empty inside the container, stop the host server first (`adb kill-server`).
- **Wireless debugging (no USB cable):** enable *Settings → Developer options → Wireless debugging* on the phone, then inside the container run:
  ```bash
  adb pair <phone-ip>:<pair-port>
  adb connect <phone-ip>:<connect-port>
  ```

## Common Issues

- **Aggressive battery optimization (MIUI / HyperOS / Samsung / ZTE):** disable battery optimization for **NightArc** so alarms and Home Assistant webhook pushes fire reliably.
- **Android 14+ / HyperOS:** ensure the *"Full screen notification"* permission is granted for full-screen alarm alerts.
- **Direct Boot & power-off alarms:** hardware and ROM support varies by device.

## License & Credits

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

NightArc is licensed under the **GNU General Public License v3.0 (GPLv3)** — see [LICENSE](LICENSE).
Because the Android app builds upon **AOSP DeskClock** (Apache License 2.0), [LICENSE-Apache-2.0](LICENSE-Apache-2.0) is also included.

### Credits
- Based on [BlackyHawky/Clock](https://github.com/BlackyHawky/Clock), with roots in **AOSP DeskClock**, [LineageOS](https://github.com/LineageOS/android_packages_apps_DeskClock), and [crDroid](https://github.com/crdroidandroid/android_packages_apps_DeskClock).
- Translations originally contributed by the Clock community via Weblate.
