<div align="center">

<img src="docs/images/banner.jpg" alt="NothingSync — Rear LED & Minimal Screen Beat-Sync Engine" width="100%" />

<br />
<br />

# NOTHING<span style="color:#D71921">SYNC</span>

**Bring Nothing Phone Glyph-style rhythm-synced rear LED flash, ultra-minimal beat-synced screen effects, and full-res Nothing cloud wallpapers to ANY Android phone (Android 8.0–15+: Samsung, Xiaomi/Redmi, Pixel, OnePlus, Realme, Vivo, Honor, Motorola & Oppo) — with zero microphone usage and near-zero idle battery drain.**

<p>
  <a href="https://github.com/3B00D-0/NothingSync/releases/latest">
    <img src="https://img.shields.io/github/v/release/3B00D-0/NothingSync?style=for-the-badge&logo=android&logoColor=white&color=D71921&labelColor=161616" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%20to%2015%2B%20Universal-22C55E?style=for-the-badge&logo=android&logoColor=white&labelColor=161616" alt="Android 8 to 15+ Universal" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=161616" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white&labelColor=161616" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Microphone-Zero%20Usage-FFFFFF?style=for-the-badge&labelColor=161616" alt="Zero Mic" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-9E9E9E?style=for-the-badge&labelColor=161616" alt="MIT License" />
  </a>
</p>

<p>
  <a href="#-download--in-app-updates"><b>⬇️ Download Universal APK</b></a> •
  <a href="#-ui-preview"><b>📱 UI Preview</b></a> •
  <a href="#-minimal-screen-effects-no-flash-mode"><b>✨ Screen Effects</b></a> •
  <a href="#-nothing-cloud-wallpapers"><b>🖼️ Wallpapers</b></a> •
  <a href="#-how-it-works-architecture"><b>⚙️ Architecture</b></a> •
  <a href="#-hardware-led--thermal-safety"><b>🛡️ LED Safety</b></a>
</p>

</div>

---

## ✨ Why NothingSync?

Most Android flash alert apps either blink on a dull fixed timer, burn battery with a live microphone listener, or get killed by ColorOS / MIUI / One UI within minutes. **NothingSync** takes a clean, hardware-first engineering approach:

| Feature | How NothingSync Solves It |
| :--- | :--- |
| 🎵 **Dual-Mode Beat Engine (DSP v4)** | **Mode A** decodes native Nothing OS `.ogg` `AUTHOR` Vorbis/Opus Glyph metadata (60Hz zlib CSV). **Mode B** decodes any `.mp3` / `.ogg` / `.wav` offline via `MediaExtractor` + `MediaCodec` using pure audible RMS silence gating, valley detection, and **staccato burst preservation** (so rapid tracks like *Radiate* pulse crisply ON-OFF instead of staying solid ON) — **zero microphone permission**. |
| 🎯 **Hardware Audio-Head Preview + Call Sync** | Live Preview locks directly onto `MediaPlayer.currentPosition` (`CONTENT_TYPE_MUSIC`), while real incoming calls timestamp arrival and apply an OEM-aware **`INCOMING CALL DELAY`** (`0–1200ms`) minus startup latency. |
| ✨ **6 Minimal Beat-Synced Screen Effects (No-Flash)** | Pick **Flash**, **Screen Only** (zero flashlight), or **Both** right at the top of **`APPS`**. Includes **3 Top effects** (`Notch Halo` with automatic `DisplayCutout` camera-hole alignment, `Top Dots`, `Mini Pill`) and **3 Edge effects** (`Side Lines`, `Corners`, `Edge Dots`) in **Red / White / Duo** — 100% click-through. |
| 🔒 **3-Layer Screen-Off & Anti-Swipe Survival** | **Hide from Recents** (`excludeFromRecents`, ON by default) prevents accidental swipe-aways, reinforced by `SurvivalBootReceiver`, 15-min `ListenerGuardianJobService`, **3-layer incoming call wake** (`PhoneStateReceiver` + OS-bound `PhoneStateListener` + `CATEGORY_CALL` Dialer/WhatsApp/Telegram), and Android 14+ `shortService` compliance. |
| 🌍 **Multi-OEM Universal Support (Android 8–15+)** | Auto-detects **Samsung One UI**, **Xiaomi MIUI/HyperOS**, **Oppo/Realme ColorOS**, **OnePlus OxygenOS**, **Vivo Funtouch**, **Huawei/Honor**, **Pixel**, and **Stock Android**, adapting setup shortcuts, camera cutout alignment, and Android 13+ permissions automatically. |
| 🖼️ **On-Demand Full-Res Nothing Cloud Wallpapers** | Curated **1080×1920** Nothing OS wallpapers hosted directly in this repo and downloaded **only when you tap them** in the **`WALLS`** tab — with 1-tap **Home / Lock / Both** apply and **Save to Gallery**. |
| 🛡️ **Multi-Layer Hardware LED Protection** | Uses low-current `CameraManager.setTorchMode()`, enforces a **45–55ms hardware switch floor**, adds a **1.2s continuous-ON cooling breather**, and cuts off automatically at **`≥ 43°C`** battery temperature. |
| 🔔 **10 Studio Mode-A Tones + 76 Nothing OS 3.1 Tones** | Ships with **10 musical Studio-crafted tones** featuring embedded native Mode-A Glyph metadata alongside 76 original Nothing OS 3.1 tones, plus custom `.mp3`/`.ogg` SAF import and 1-tap system Ringtone / Notification assignment. |
| 🔄 **1-Tap In-App GitHub Updater** | Edition-aware GitHub Releases updater downloads signed APKs directly and installs **in-place via `FileProvider`** — upgrade without uninstalling or losing your settings. |

---

## 📱 UI Preview

<div align="center">
  <img src="docs/images/screens.jpg" alt="NothingSync UI — Ringtones, Apps & Smart Guards, Oppo Setup & In-App Updater" width="100%" />
</div>

<br />

| `01` **TONES** | `02` **APPS & EFFECTS** | `03` **WALLS (CLOUD)** | `04` **OPPO SETUP** |
| :--- | :--- | :--- | :--- |
| • Real-time dot-matrix LED bar<br>• Play + real flash sync preview<br>• Beat Sensitivity (`LOW`/`MED`/`HIGH`)<br>• **Incoming Call Delay** (`0..1200ms`)<br>• Set Call/Notif Sync or System Tone<br>• Import `.mp3` / Nothing `.ogg` | • Output Mode: **Flash / Screen / Both**<br>• **6 Minimal Top & Edge Effects**<br>• No-Flash Live Effect Preview<br>• **Screen-Off Only**, **Pocket Mode** & **Quiet Hours (DND)**<br>• Searchable installed app toggles | • Curated Nothing OS aesthetic<br>• Fast lightweight thumbnails<br>• **On-demand 1080×1920** download from GitHub Raw<br>• 1-tap Apply (**Home / Lock / Both**)<br>• Save full-res copy to Gallery | • Live auto-refreshing `6/6` checklist<br>• **Anti-Swipe Hide from Recents** toggle<br>• 1-tap Phone, Overlay, Battery, Write Settings & Notif Access<br>• Safe ColorOS Auto-Launch shortcut<br>• Built-in **App Update** & LED test |

---

## ✨ Minimal Screen Effects (No-Flash Mode)

Designed to stay ultra-clean and keep the center of your display completely unobstructed (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`):

| Category | Style | Visual Footprint |
| :--- | :--- | :--- |
| **TOP** | **Notch Halo** | Slim glowing arc + flanking dot-matrix pulses wrapping the Oppo F11 waterdrop notch |
| **TOP** | **Top Dots** | 4dp Nothing dot-matrix strip radiating from center along the top bezel |
| **TOP** | **Mini Pill** | Compact `88dp × 18dp` dark floating capsule under the notch with 5 synced beat LEDs |
| **EDGES** | **Side Lines** | Razor-thin `2.6dp` glowing hairlines hugging only the left & right vertical screen edges |
| **EDGES** | **Corners** | Minimalist rounded glowing arcs framing only the 4 corners of the screen |
| **EDGES** | **Edge Dots** | Symmetrical Nothing dot-matrix beats along the left & right outer bezels |

> **Colors:** Choose **Nothing Red (`#D71921`)**, **Pure White (`#FFFFFF`)**, or **Red + White Duo** alternating on each beat.

---

## 🖼️ Nothing Cloud Wallpapers

Hosted right inside [`wallpapers/`](wallpapers/) and fetched on demand in the app's **`WALLS`** tab (`1080×1920` full resolution, `Q95`):

| Obsidian Ribbed Glass | Rubrane Crimson Orb | Dot Matrix Eclipse | Azunim Minimal White |
| :---: | :---: | :---: | :---: |
| <img src="wallpapers/thumbs/thumb_01_obsidian_glass.jpg" width="160" alt="Obsidian Ribbed Glass" /> | <img src="wallpapers/thumbs/thumb_02_rubrane_orb.jpg" width="160" alt="Rubrane Crimson Orb" /> | <img src="wallpapers/thumbs/thumb_03_dot_matrix_eclipse.jpg" width="160" alt="Dot Matrix Eclipse" /> | <img src="wallpapers/thumbs/thumb_04_azunim_white.jpg" width="160" alt="Azunim Minimal White" /> |
| *Nothing OS 3.1 • GLASS* | *Phone (2a) Dark • DARK* | *Nothing AMOLED • DARK* | *Phone (2a) Light • LIGHT* |

| Glyph Schematic Dark | Atmosphere Glass Mist | Prism Refraction Mono | Crimson Horizon |
| :---: | :---: | :---: | :---: |
| <img src="wallpapers/thumbs/thumb_05_glyph_schematic.jpg" width="160" alt="Glyph Schematic Dark" /> | <img src="wallpapers/thumbs/thumb_06_atmosphere_frost.jpg" width="160" alt="Atmosphere Glass Mist" /> | <img src="wallpapers/thumbs/thumb_07_prism_mono.jpg" width="160" alt="Prism Refraction Mono" /> | <img src="wallpapers/thumbs/thumb_08_crimson_horizon.jpg" width="160" alt="Crimson Horizon" /> |
| *Transparent Hardware • DARK* | *Nothing OS 3.0 • GLASS* | *Phone (3a) Mono • GLASS* | *Nothing AMOLED • DARK* |

---

## ⚙️ How It Works (Architecture)

```mermaid
flowchart LR
    subgraph Engine["FlashSyncEngine v2 (Zero Mic • Cached JSON)"]
        A[".ogg / .mp3 Audio"] --> B{"Nothing AUTHOR<br/>Glyph Metadata?"}
        B -- "Yes (Mode A)" --> C["Base64 + Zlib 60Hz CSV<br/>Zone Collapse"]
        B -- "No (Mode B)" --> D["MediaExtractor + MediaCodec<br/>20ms RMS + HF Spectral Flux"]
        C --> E["Hysteresis + Onset Retrigger<br/>45ms Hardware Floor"]
        D --> E
        E --> F[("filesDir/timelines/*.json<br/>< 2ms Call Startup")]
    end

    subgraph Triggers["ColorOS 11 Anti-Swipe Survival"]
        G["Incoming Call<br/>PhoneStateReceiver + Timestamp"] --> H["TorchSyncService<br/>Short-Lived FGS"]
        I["App Notification<br/>OS-Bound NotificationListener"] --> J{"Smart Guards<br/>Pocket • DND<br/>Screen • Temp < 43°C"}
        J -- Pass --> H
        K["SurvivalBootReceiver &<br/>15m ListenerGuardianJob"] -. "Auto-Rebind" .-> I
        F --> H
        H --> L["TorchController<br/>try/finally forceOff"]
        H --> M["ScreenBeatOverlay<br/>6 Top/Edge Effects"]
    end
```

---

## 🛡️ Hardware LED & Thermal Safety

Engineered so the rear camera LED on your Oppo F11 stays completely safe:

| Protection Layer | Implementation |
| :--- | :--- |
| **Safe Torch Current** | Uses `CameraManager.setTorchMode()` (continuous low-current flashlight mode regulated by Oppo's hardware driver), never high-current photo strobe flash. |
| **45ms Hardware Switch Floor** | [`TimelineNormalizer`](app/src/main/java/com/nothingsync/app/engine/TimelineNormalizer.kt) guarantees `≥ 45ms` between every ON/OFF toggle so the MediaTek Camera2 HAL never lags or locks up. |
| **Thermal Cutoff (`≥ 43°C`)** | [`SmartGuardChecker`](app/src/main/java/com/nothingsync/app/util/SmartGuardChecker.kt) reads `BatteryManager.EXTRA_TEMPERATURE` (zero permissions) and skips flashing if the phone is hot. |
| **1.2s Duty-Cycle Breather** | If any track has a continuous ON block longer than `1200ms`, the engine automatically inserts a `60ms` OFF cooling breath. |
| **Guaranteed `forceOff()` & Overlay Cleanup** | Every loop executes inside `try / finally` calling `TorchController.forceOff()` + `ScreenBeatOverlayController.hide()`, backed by telephony state checks (`CALL_STATE_RINGING`), 60s call timeout, and 5s notification cap. |
| **Spam Cooldown & Pocket Guard** | 3s per-app / 2s global cooldown + one-shot proximity check prevents firing while trapped inside pockets or pillows. |

---

## ⬇️ Download & In-App Updates

| Edition | Best For | Target SDK | Direct Download |
| :--- | :--- | :---: | :--- |
| 🌍 **Universal (All Android Phones)** | **Samsung, Xiaomi/Redmi/POCO, Pixel, OnePlus, Realme, Vivo, Honor, Motorola, Nothing & Oppo** *(Android 8.0 – 15+)* | `API 34` | **[⬇️ Download NothingSync-v1.2.1-Universal.apk](https://raw.githubusercontent.com/3B00D-0/NothingSync/releases/NothingSync-v1.2.1-Universal.apk)** |
| 📱 **Oppo F11 Dedicated** | **Oppo F11 / ColorOS 11** *(Android 11 optimized build)* | `API 30` | **[⬇️ Download NothingSync-v1.2.1-OppoF11.apk](https://raw.githubusercontent.com/3B00D-0/NothingSync/releases/NothingSync-v1.2.1-OppoF11.apk)** |

- All releases & changelogs: **[GitHub Releases](https://github.com/3B00D-0/NothingSync/releases/latest)**
- For all future updates: open **NothingSync → `SETUP` → `APP UPDATE`** and tap **`CHECK` / `UPDATE`**. Updates install **in-place** without uninstalling or wiping your settings.

---

## 📲 Quick Device Setup (Multi-OEM)

After installing, open the **`SETUP`** tab — NothingSync automatically detects your brand (**Samsung One UI, Xiaomi MIUI/HyperOS, Oppo ColorOS, Realme UI, OnePlus OxygenOS, Vivo, Honor/Huawei, or Pixel/Stock Android**) and adapts the checklist:

1. **Anti-Swipe Protection (ON by default)** — keeps NothingSync hidden from Recent Apps so you never swipe it away by mistake, backed by boot & 15-minute OS auto-rebind.
2. **Phone State (`READ_PHONE_STATE`) + Notification Access** — powers the **3-layer screen-off incoming call wake** (BroadcastReceiver + OS-bound `PhoneStateListener` + `CATEGORY_CALL` Dialer/WhatsApp/Telegram) and app notification alerts.
3. **Post Notifications (`Android 13+`) & Ignore Battery Optimization** — guarantees instant wake-ups when the screen is off.
4. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** — enables the 6 minimal Top & Edge beat-synced notification screen effects (auto-aligned to your front camera cutout!).
5. **Modify System Settings (`WRITE_SETTINGS`)** — allows applying any Studio or Nothing tone as your system Ringtone / Notification sound.

> **Face-Down Tip:** **Pocket / Face-Down Guard** is **OFF by default** so placing your phone face-down on a table to enjoy the rear LED flash works out of the box!

---

## 🛠️ Build from Source

```bash
git clone https://github.com/3B00D-0/NothingSync.git
cd NothingSync

# Build Universal Edition (All Android 8.0–15+ devices, targetSdk 34)
./gradlew testUniversalDebugUnitTest assembleUniversalDebug

# Build Dedicated Oppo F11 Edition (Android 11 / ColorOS 11, targetSdk 30)
./gradlew testOppoF11DebugUnitTest assembleOppoF11Debug
```

Output APKs:
```
app/build/outputs/apk/universal/debug/app-universal-debug.apk
app/build/outputs/apk/oppoF11/debug/app-oppoF11-debug.apk
```

### Tech Stack
- **Language:** Kotlin `2.0.21` + Coroutines `1.8.1`
- **UI:** Jetpack Compose (BOM `2024.09.03`) + Material 3 (Nothing OS `#0A0A0A` / `#161616` / `#D71921`)
- **Audio & Hardware:** `MediaExtractor`, `MediaCodec`, `MediaPlayer`, `CameraManager` (`Camera2`), `DisplayCutout`, `WindowManager` Overlay, `WallpaperManager`, `Sensor.TYPE_PROXIMITY`, `JobScheduler`, `RingtoneManager`, `FileProvider`
- **SDK Targets:** `minSdk = 26` • `targetSdk = 34` (Universal) / `targetSdk = 30` (Oppo F11) • `compileSdk = 34`

---

<div align="center">
  <sub>Built for <b>All Android Phones (8.0–15+)</b> with dedicated <b>Oppo F11 (ColorOS 11)</b> support • Crafted in pure Nothing OS minimalism</sub>
</div>
