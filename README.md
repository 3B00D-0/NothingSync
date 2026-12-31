<div align="center">

<img src="docs/images/banner.jpg" alt="NothingSync — Rear LED Audio-to-Flash Sync Engine" width="100%" />

<br />
<br />

# NOTHING<span style="color:#D71921">SYNC</span>

**Bring Nothing Phone Glyph-style rhythm-synced LED flash alerts to standard Android phones — engineered from the ground up for Oppo F11 (ColorOS 11 / Android 11) with zero microphone usage and near-zero idle battery drain.**

<p>
  <a href="https://github.com/3B00D-0/NothingSync/releases/latest">
    <img src="https://img.shields.io/github/v/release/3B00D-0/NothingSync?style=for-the-badge&logo=android&logoColor=white&color=D71921&labelColor=161616" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=161616" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white&labelColor=161616" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Target-Android%2011%20%2F%20ColorOS%2011-22C55E?style=for-the-badge&logo=android&logoColor=white&labelColor=161616" alt="Android 11 / ColorOS 11" />
  <img src="https://img.shields.io/badge/Microphone-Zero%20Usage-FFFFFF?style=for-the-badge&labelColor=161616" alt="Zero Mic" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-9E9E9E?style=for-the-badge&labelColor=161616" alt="MIT License" />
  </a>
</p>

<p>
  <a href="#-download--in-app-updates"><b>⬇️ Download APK</b></a> •
  <a href="#-ui-preview"><b>📱 UI Preview</b></a> •
  <a href="#-how-it-works-architecture"><b>⚙️ Architecture</b></a> •
  <a href="#-hardware-led--thermal-safety"><b>🛡️ LED Safety</b></a> •
  <a href="#-oppo-f11--coloros-11-setup"><b>📲 Oppo Setup</b></a>
</p>

</div>

---

## ✨ Why NothingSync?

Most Android flash alert apps either blink in a dull, fixed timer pattern or keep your microphone constantly active to react to sound (destroying battery life and getting killed by ColorOS within minutes).

**NothingSync** takes a completely different engineering approach:

| Feature | How NothingSync Solves It |
| :--- | :--- |
| 🎵 **Dual-Mode Audio-to-Flash Engine** | **Mode A** parses native Nothing OS `.ogg` `AUTHOR` Vorbis/Opus Glyph metadata (60Hz zlib CSV). **Mode B** decodes any `.mp3` / `.ogg` / `.wav` offline via `MediaExtractor` + `MediaCodec` into 40ms RMS adaptive beat timelines — **zero microphone permission**. |
| 🎛️ **Live Latency Offset Calibration** | Speaker audio pipelines lag hardware LED drivers by ~150–220ms. NothingSync defaults to **`+180ms`** for Oppo F11 (MediaTek Helio P70) and lets you scrub **`-250ms` to `+450ms`** **live while previewing** to lock flashes dead-on with the beat. |
| 🔋 **ColorOS 11 Zero-Idle Survival** | No permanent background service to kill. Incoming calls wake via a static `PHONE_STATE` `BroadcastReceiver` → short-lived `ForegroundService`; app notifications survive via an OS-bound `NotificationListenerService`. |
| 🛡️ **Multi-Layer Hardware LED Protection** | Uses low-current `CameraManager.setTorchMode()` (never high-current camera photo strobe), enforces a **45ms minimum switch floor**, adds a **1.2s continuous-ON thermal breather**, and cuts off automatically if battery temperature reaches **`≥ 43°C`**. |
| 🔔 **76 Bundled Nothing OS 3.1 Tones + SAF Import** | Comes pre-loaded with Nothing OS 3.1 Ringtones, Notifications, Alarms & UI tones, supports importing custom `.mp3`/`.ogg` files via Storage Access Framework, and can set any tone directly as your system Ringtone or Notification sound. |
| 🔄 **1-Tap In-App GitHub Updater** | Built-in GitHub Releases updater downloads signed APKs directly and installs **in-place via `FileProvider`** — upgrade without uninstalling or losing your permissions and calibration. |

---

## 📱 UI Preview

<div align="center">
  <img src="docs/images/screens.jpg" alt="NothingSync UI — Ringtones, Apps & Smart Guards, Oppo Setup & In-App Updater" width="100%" />
</div>

<br />

| `01` **Ringtones** | `02` **Apps & Smart Guards** | `03` **Oppo Setup & Updates** |
| :--- | :--- | :--- |
| • Real-time dot-matrix LED timeline bar<br>• Play + real flashlight sync preview<br>• Beat Sensitivity (`LOW` / `MED` / `HIGH`)<br>• Live **Flash Sync Offset** (`-250ms`..`+450ms`)<br>• Set Call Sync, Notif Sync, or System Ringtone<br>• Import `.mp3` / Nothing Glyph `.ogg` | • Master Call & Notification Sync toggles<br>• **Screen-Off Only** (default ON)<br>• **Pocket Mode** (`Sensor.TYPE_PROXIMITY`)<br>• **Quiet Hours (DND)** overnight time picker<br>• Quick Notification tone pattern switcher<br>• Searchable installed app toggles | • Live auto-refreshing `5/5` green/red checklist<br>• 1-tap `READ_PHONE_STATE`, `WRITE_SETTINGS`, Battery Exempt & Notification Access<br>• Safe ColorOS Auto-Launch launcher with App Info fallback<br>• Visual **Lock in Recent Apps** guide<br>• Built-in **App Update** card & LED self-test |

---

## ⚙️ How It Works (Architecture)

```mermaid
flowchart LR
    subgraph Engine["FlashSyncEngine (Zero Mic • Cached JSON)"]
        A[".ogg / .mp3 Audio"] --> B{"Nothing AUTHOR<br/>Glyph Metadata?"}
        B -- "Yes (Mode A)" --> C["Base64 + Zlib 60Hz CSV<br/>Zone Collapse"]
        B -- "No (Mode B)" --> D["MediaExtractor + MediaCodec<br/>40ms RMS Adaptive Beat"]
        C --> E["45ms Hardware Floor<br/>TimelineNormalizer"]
        D --> E
        E --> F[("filesDir/timelines/*.json<br/>< 2ms Call Startup")]
    end

    subgraph Triggers["ColorOS 11 Survival Architecture"]
        G["Incoming Call<br/>Static PhoneStateReceiver"] --> H["TorchSyncService<br/>Short-Lived FGS"]
        I["App Notification<br/>OS-Bound NotificationListener"] --> J{"Smart Guards<br/>Screen Off • DND<br/>Pocket • Temp < 43°C"}
        J -- Pass --> H
        F --> H
        H --> K["TorchController<br/>setTorchMode + try/finally forceOff"]
    end
```

---

## 🛡️ Hardware LED & Thermal Safety

Engineered so the rear camera LED on your Oppo F11 stays completely safe:

| Protection Layer | Implementation |
| :--- | :--- |
| **Safe Torch Current** | Uses `CameraManager.setTorchMode()` (continuous low-current flashlight mode regulated by Oppo's hardware driver), never high-current photo strobe flash. |
| **45ms Hardware Switch Floor** | [`TimelineNormalizer`](app/src/main/java/com/nothingsync/app/engine/TimelineNormalizer.kt) guarantees `≥ 45ms` between every ON/OFF toggle so the MediaTek Camera2 HAL never lags or locks up. |
| **Thermal Cutoff (`≥ 43°C`)** | [`SmartGuardChecker`](app/src/main/java/com/nothingsync/app/util/SmartGuardChecker.kt) reads `BatteryManager.EXTRA_TEMPERATURE` (zero permissions) and skips flashing if the phone is hot (e.g., charging in summer heat). |
| **1.2s Duty-Cycle Breather** | If any imported track has a continuous ON block longer than `1200ms`, the engine inserts a `60ms` OFF cooling breath automatically. |
| **Guaranteed `forceOff()`** | Every flash loop executes inside `try / finally` calling `TorchController.forceOff()`, backed by telephony state verification (`CALL_STATE_RINGING`), 60s call timeout, and 5s notification cap. |
| **Spam Cooldown & Pocket Guard** | 3s per-app / 2s global notification cooldown + one-shot proximity check prevents flashing trapped inside pockets or pillows. |

---

## ⬇️ Download & In-App Updates

1. Download the latest APK from **[GitHub Releases](https://github.com/3B00D-0/NothingSync/releases/latest)**.
2. Install on your Android device (`Android 8.0+`, optimized for **Oppo F11 / ColorOS 11**).
3. For all future updates: open **NothingSync → `OPPO SETUP` → `APP UPDATE`** and tap **`CHECK` / `UPDATE`**. Updates install **in-place** without uninstalling or wiping your settings.

---

## 📲 Oppo F11 / ColorOS 11 Setup

After installing, open the **`OPPO SETUP`** tab inside the app and complete the 5 one-tap items:

1. **Phone State (`READ_PHONE_STATE`)** — wakes flash sync strictly on incoming rings.
2. **Modify System Settings (`WRITE_SETTINGS`)** — allows applying Nothing tones as your system Ringtone / Notification sound.
3. **Ignore Battery Optimization** — prevents ColorOS Doze from delaying rear LED pulses when the screen is off.
4. **Notification Access** — lets Android bind and auto-restart `GlyphNotificationListener`.
5. **ColorOS Auto-Launch + Lock in Recent Apps** — enable Auto-launch in Startup Manager, then lock `NothingSync` in Recent Apps so *Clear All* preserves notification sync.

> **Tip:** While previewing a ringtone in the **`RINGTONES`** tab, drag the **`FLASH SYNC OFFSET`** slider (`+10ms` / `-10ms`) live until the rear flashlight locks onto the exact millisecond you hear each beat.

---

## 🛠️ Build from Source

```bash
git clone https://github.com/3B00D-0/NothingSync.git
cd NothingSync
./gradlew testDebugUnitTest assembleDebug
```

The built APK is output to:
```
app/build/outputs/apk/debug/app-debug.apk
```

### Tech Stack
- **Language:** Kotlin `2.0.21` + Coroutines `1.8.1`
- **UI:** Jetpack Compose (BOM `2024.09.03`) + Material 3 (Nothing OS `#0A0A0A` / `#161616` / `#D71921`)
- **Audio & Hardware:** `MediaExtractor`, `MediaCodec`, `MediaPlayer`, `CameraManager` (`Camera2`), `Sensor.TYPE_PROXIMITY`, `RingtoneManager`, `FileProvider`
- **SDK Targets:** `minSdk = 26` • `targetSdk = 30` (Android 11 / ColorOS 11) • `compileSdk = 34`

---

<div align="center">
  <sub>Built with precision for <b>Oppo F11 (ColorOS 11)</b> • Crafted in pure Nothing OS minimalism</sub>
</div>
