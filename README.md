<div align="center">

# Tenaya Remote

**A fast, tiny, private remote control for your Android TV.**
No account. No ads. No tracking. Just your phone and your TV.

[![Latest release](https://img.shields.io/github/v/release/Korg1ch/tenaya.remote?style=for-the-badge&color=6750A4&label=release)](https://github.com/Korg1ch/tenaya.remote/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Korg1ch/tenaya.remote/total?style=for-the-badge&color=2E7D32)](https://github.com/Korg1ch/tenaya.remote/releases)
[![Build](https://img.shields.io/github/actions/workflow/status/Korg1ch/tenaya.remote/build.yml?style=for-the-badge&label=build)](https://github.com/Korg1ch/tenaya.remote/actions)
[![License](https://img.shields.io/badge/license-GPL--3.0--or--later-blue?style=for-the-badge)](LICENSE)

![Size](https://img.shields.io/badge/APK-~200%20KB-success?style=flat-square)
![Android](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Dependencies](https://img.shields.io/badge/dependencies-0-brightgreen?style=flat-square)
![Telemetry](https://img.shields.io/badge/telemetry-none-brightgreen?style=flat-square)
![Languages](https://img.shields.io/badge/languages-EN%20%7C%20RU-informational?style=flat-square)

[**Download**](https://github.com/Korg1ch/tenaya.remote/releases/latest) · [How it works](#how-to-start) · [FAQ](#faq) · [Русский](#по-русски)

</div>

---

## What is this?

Tenaya Remote turns your phone into a full remote for any Android TV or Google TV box that supports the standard Google remote protocol. It is the same protocol the official Google TV app uses, so there is nothing to install on the TV and no Developer Options to switch on.

The whole app is about 200 KB. For comparison, most remote apps weigh 30 to 100 MB because of ads, analytics and cloud services. This one has none of that.

## Why you might like it

| | |
|---|---|
| **Instant** | Finds your TV on Wi-Fi by itself. Reconnects when you come back to the app or switch networks. |
| **Touchpad** | Swipe anywhere to move, tap for OK, two fingers for Back. Smooth flick scrolling with adjustable speed. |
| **Real keyboard** | Type on your phone keyboard and text appears on the TV as you type. Works with Russian, emoji and voice input. |
| **Game controller** | Switch to gamepad mode: D-pad, A/B/X/Y and shoulder buttons with multi-touch. |
| **Feels good** | Carefully tuned vibration for every button, with a strength slider. Works on cheap phones too. |
| **Everywhere** | Home screen widget, quick settings tile, lock-screen mini remote, smart home controls panel, NFC tags. |
| **Wake your TV** | Sleep and wake with one tap. Wake-on-LAN for boxes that go fully offline. |
| **Looks native** | Material You colors from your wallpaper, light and dark themes, tablet and foldable layouts. |
| **Accessible** | Works with TalkBack, and every action has a visual and tactile signal, never sound only. |
| **Private** | Only talks to your TV over your local network. No account, no cloud, no analytics. |

## How to start

1. **Download** the APK from the [latest release](https://github.com/Korg1ch/tenaya.remote/releases/latest) and install it. Android will ask you to allow installs from your browser or file manager.
2. Make sure your phone and TV are on **the same Wi-Fi** network.
3. Open the app and pick your TV from the list. If it is not shown, add it by IP address.
4. A **pairing code** appears on the TV. Type it into the phone. You only do this once.
5. That's it. Swipe, tap, type.

> [!TIP]
> If your TV is asleep and does not wake from the app, turn on Wake-on-LAN in the device settings and enter the TV's MAC address.

## Verify your download

Every release ships with `SHA256SUMS.txt` and is signed with the same key every time. You can check the file before installing:

```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs Tenaya-Remote-<version>.apk
```

Also published: an unsigned build (for F-Droid and reproducible-build checks).

## FAQ

<details>
<summary><b>Which TVs work?</b></summary>

Android TV and Google TV devices that support the Android TV Remote protocol v2, which is nearly everything made since 2019: Sony, TCL, Xiaomi, Philips, Nvidia Shield, Chromecast with Google TV, most TV boxes. Older Android TV versions may need an update of the Android TV Remote Service from the Play Store.
</details>

<details>
<summary><b>Does it work with Apple TV, Samsung, LG or Roku?</b></summary>

No. Those use different protocols. This app speaks only the Android TV one.
</details>

<details>
<summary><b>Do I need Bluetooth or location permission?</b></summary>

No. Everything goes over Wi-Fi. The app asks for network access, vibration, microphone (only if you use voice input) and notifications (only if you enable the lock-screen remote).
</details>

<details>
<summary><b>Is it safe?</b></summary>

Pairing uses mutual TLS with a certificate generated on your phone, and the TV's certificate is pinned on first use. The code is open, the app has no third-party libraries and sends nothing anywhere except to your TV.
</details>

<details>
<summary><b>The TV is not found.</b></summary>

Check that both devices are on the same network and that guest-network or "client isolation" is off on your router. If you use a VPN on the phone, the app routes around it for local traffic, but you can also add the TV by IP address manually.
</details>

<details>
<summary><b>Phone vibrates too strongly or too weakly.</b></summary>

Open Settings and move the haptic strength slider (10 steps), or turn vibration off.
</details>

<details>
<summary><b>Why is the app so small?</b></summary>

It is written in plain Java against the raw Android SDK. No Gradle, no AndroidX, no Compose, no Protobuf library. See [ARCHITECTURE.md](ARCHITECTURE.md) for the full reasoning.
</details>

## Quick facts

| | |
|---|---|
| **APK size** | about 200 KB |
| **Android** | 5.0 and newer (API 21 to 36) |
| **Architectures** | Universal. Pure Java, runs on arm64, armv7, x86 and x86_64 |
| **Dependencies** | 0 |
| **Protocol** | Android TV Remote v2 (`_androidtvremote2._tcp`, mTLS, certificate pinning) |
| **Package** | `tenaya.korg1ch.remote` |
| **License** | GNU GPL v3.0 or later |

## Part of the Tenaya suite

Tenaya Remote works great alone, and is designed to match its siblings: **Tenaya Launcher** (the TV home screen) and **Tenaya Mount** (WebDAV file access to the box).

---

## По-русски

**Tenaya Remote** это маленький (около 200 КБ) пульт для Android TV и Google TV прямо в телефоне. Без аккаунтов, рекламы и слежки. Устанавливать на телевизор ничего не нужно.

- Скачайте APK из [последнего релиза](https://github.com/Korg1ch/tenaya.remote/releases/latest).
- Телефон и ТВ должны быть в одной Wi-Fi сети. Выберите ТВ в списке и введите код с экрана, один раз.
- Свайпы и тап по тачпаду, клавиатура телефона с русским и голосовым вводом, режим геймпада, виджет, плитка в шторке, пульт на экране блокировки, Wake-on-LAN.
- Настройки вибрации на 10 ступеней, светлая и тёмная темы, планшеты и складные телефоны, TalkBack.

Все технические подробности ниже на английском.

---

# Technical reference

For the full engineering breakdown (what, why and how for every subsystem) see [ARCHITECTURE.md](ARCHITECTURE.md).

<details>
<summary><b>Engineering rationale</b></summary>

### Why it is built this way

Modern TV remote apps routinely ship 30–100 MB of multi-framework UI toolkits, analytics SDKs, cloud accounts, and background services just to send keycodes over local Wi-Fi. **Tenaya Remote** takes the opposite engineering approach:

- **Zero framework bloat:** No Gradle, no Jetpack/AndroidX, no Compose, no Protobuf runtime jar. Everything — Protobuf wire framing, RSA-2048 X.509 certificate generation, procedural Canvas vector icons, Material 3 Expressive analytic springs, and 3-tier haptic synthesis — is written cleanly against the raw Android SDK.
- **Smaller on disk *and* faster in RAM:** Built with `aapt2 optimize`, `javac -g:none`, **R8** (`--release` tree-shaking & repackaging), and true uncompressed ZIP `STORED` (`m=0`) `classes.dex` packing so Android ART memory-maps bytecode straight from `base.apk` without duplicating it into `base.vdex`.
- **Pure Android TV Remote Protocol v2:** Deliberately skips Bluetooth HID and ADB-over-Wi-Fi — meaning zero Location/Bluetooth permissions, zero Developer Options setup on the TV, and instant compatibility with stock Android TV devices and open-source ATVR v2 daemons.
- **Zero-allocation hot paths:** `TouchpadView.onDraw()` and `HapticHelper` pre-bake/cache draw metrics, `VibrationEffect` compositions, and `VibrationAttributes` so 60–120 Hz swipes and spring animations trigger zero GC pauses.

For the full engineering breakdown — *what, why, and how* every subsystem was designed — see [ARCHITECTURE.md](ARCHITECTURE.md).

</details>

<details>
<summary><b>Full feature list</b></summary>

### Highlights

- **Android TV Remote Protocol v2 (`_androidtvremote2._tcp`)**
  - Automatic LAN discovery via `NsdManager` with serialized resolution queue, API 34+ multi-address IPv4 preference (reliable on dual-stack Nvidia Shield / Sony Bravia), plus manual IP & optional Wake-on-LAN MAC entry.
  - **Hardware-stable device identity:** tracks TVs by mDNS `bt=` MAC or TLS certificate SHA-256 fingerprint (never by display name or volatile IP), so DHCP IP changes migrate seamlessly and identically named TVs never collide.
  - Full mTLS pairing (`:6467`) and remote control (`:6466`) with anti-loop wake reconnect, TV feature-mask negotiation (`RemoteConfigure.code1` for Android 9–14 TVs), and **TOFU** certificate pinning.
  - Live TV state sync (`RemoteStart` standby indicator on Power, exact `volume_level / volume_max` & mute sync from `RemoteSetVolumeLevel`), `RemoteAppLinkLaunchRequest` (`msg 90`) URL launching, and optional **Native TV Assistant Voice Streaming** (`msg 30–32`, 8 kHz 16-bit mono PCM with automatic fallback to phone STT).
  - Automatic reconnection on app resume, Wi-Fi switch, or VPN toggle via `ConnectivityManager.NetworkCallback`.
- **Android OS Integrations & Wake-on-LAN**
  - **Material You 4×2 Home Screen Widget:** compact D-pad + quick remote widget (`Power/Wake · Device Switcher · Back · Home · D-Pad + OK · Play/Pause · Mute · Vol− / Vol+`) with per-widget TV selection and dynamic Light/Dark wallpaper theming.
  - **Android Device Controls (`API 30+`):** saved TVs appear natively in Android's Smart Home / Device Controls panel (Quick Settings & Lock Screen) with **Power/Wake**, **Play/Pause**, and a synced **Volume Slider + Mute** tile.
  - **Quick Settings Tile (`API 24+`):** one-tap launch from Android's notification shade or lock screen.
  - **Lock-Screen & Notification Mini-Remote (opt-in):** `MediaSession` + `Notification.MediaStyle` exposes `Prev / Play-Pause / Next / Mute / Vol+` in the shade, lock screen, smartwatches, and Bluetooth media controls.
  - **Share-to-TV (`ACTION_SEND`):** share any URL (YouTube, Chrome, Telegram) to Tenaya Remote to open it directly on the TV, or share plain text to type it.
  - **Headless Automation, NFC Tags, Tasker & Routines:** zero-UI `tenaya://cmd?cmd=...` deep links and `tenaya.korg1ch.remote.ACTION_CMD` broadcasts backed by an auto-idling connection dispatcher (zero background battery drain).
  - **App Shortcuts (`shortcuts.xml`) & Wake-on-LAN (`WakeOnLan`):** long-press launcher shortcuts plus VPN-bypassing UDP Magic Packets (`:9`) to wake offline TVs.
- **Material 3 Expressive Motion & UI**
  - **Dynamic Color (Auto / Light / Dark):** extracts wallpaper-derived `system_accent1` and `system_neutral2` tonal palettes on Android 12+ (`API 31+`) with instant zero-disconnect switching in Settings and curated tonal fallbacks on Android 5.0–11.
  - **Analytic Spring Physics & Shape-Morphing Buttons:** circular/pill controls squish smoothly into squircles on press and rebound with underdamped Material 3 Expressive springs (`SPRING_FAST` / `SPRING_EXPRESSIVE`); split pills morph inner seam radii; sliders glide magnetically and morph thumb width/height while dragging; sheets, dropdowns, and keyboard transitions use authentic M3 Emphasized curves.
  - **Dedicated Compact Menu Button:** icon-only `40×40 dp` Menu control beside a pixel-centered `Open keyboard` pill, swipe-down-to-dismiss bottom sheets (`Settings` & `Devices`), and optional **Keep Screen On** toggle.
  - **Dedicated Multi-Touch Digital Gamepad Mode (`GamepadView`):** 3rd switchable control mode in the header menu featuring an 8-way rolling Cross D-Pad (simultaneous diagonal combos), rolling `A / B / X / Y` diamond, `L2 / L1 / R1 / R2` shoulders, and `SELECT / HOME / START` pills built on pure ATVR v2 `START_LONG` / `END_LONG` key events (supports up to 6 simultaneous fingers with automatic stuck-key cleanup).
  - **Adaptive Across Phones, Foldables, Tablets & Display Scales:** zero-disconnect live reconfiguration (`onConfigurationChanged`) following Material 3 Window Size Classes — classic 1-column handset layout on Compact phones (`< 600 dp`, strict `24 dp` grid alignment), and a full-width two-pane two-hand grip layout on tablets, unfolded foldables (`≥ 600 dp`), and landscape screens (Touchpad on left edge, Media/Nav/Volume centered vertically on right edge), with automatic touchpad hint spacing on compact heights.
  - **Accessibility (TalkBack & Deaf-Friendly):** localized `contentDescription` on every button, `SeekBar` + `ACTION_SCROLL_FORWARD/BACKWARD` on custom sliders, `Switch` role/state on toggles, live connect/disconnect TalkBack announcements, and 100% visual + tactile cues (zero audio-only feedback).
  - 100% procedural Canvas vector icons (`VectorIcons`) — zero raster assets, razor-sharp at any DPI.
- **360° Inertial Touchpad & 8-Way Analog D-Pad**
  - Continuous 360° swipe navigation with independent X/Y axis accumulation for smooth diagonal traversal.
  - Physics-based **Fling Inertia Tail** (5 discrete stops: `Off` to `5 / 5`) and **Swipe Sensitivity** (5 discrete stops: `1 / 5` to `5 / 5`).
  - Switchable **8-way analog D-pad** with proportional repeat rate, octagonal sector gate haptics, and smooth cross-scale mode animation.
  - Two-finger tap (`Back`), two-finger accelerated scroll (`1.75×`), tap (`OK` with expanding accent pulse ring), and long-press (`Context Menu`).
- **Zero-Allocation 3-Tier Adaptive Tactile Choreography Engine**
  - Auto-detects vibration motor capabilities at startup and pre-bakes all `VibrationEffect` compositions whenever strength changes:
    - **Tier 3 — Linear Resonant Actuators (LRA, API 30/31+):** Multi-primitive `VibrationEffect.Composition` (`LOW_TICK`, `TICK`, `CLICK`, `THUD`, `QUICK_RISE`, `QUICK_FALL`, `SLOW_RISE`) with sub-15 ms acoustic spacing.
    - **Tier 2 — Amplitude-Capable Motors (API 26+):** Hand-sculpted `createWaveform()` envelopes with overdrive kickstarts and micro-silence gaps.
    - **Tier 1 — Legacy ERM Motors (no amplitude control):** Minimum spin-up pulses (`10–16 ms`), wide spin-down air gaps (`42–54 ms`), and anti-blur throttling (`30 ms`) so gestures stay crisp instead of muddy.
  - **10-step perceptual strength slider** (`0.22×` to `1.45×`, default `7 / 10 = 1.00×`) with live preview and 1-tap `Off` toggle.
  - **Blind-navigable button choreography:** cohesive **Make → Action** triggers, pre-threshold long-press anticipation tick (`135 ms`), physical **volume wall-bump** (`THUD`) when TV volume reaches `0` or `max`, and distinct signatures for Back, Home, Menu, Mic, Mute, Media Skip, Toggles, and Mode Switch.
- **Zero-Latency Live Keyboard, Clipboard Paste & Voice Input**
  - Custom `LiveRemoteEditText` intercepts `InputConnection` (`commitText`, `setComposingText`, `replaceText`, `deleteSurroundingText`, `sendKeyEvent`) and streams text straight to the TV with tracked cursor offsets (preventing stock Android TV backwards-typing bugs).
  - **1-Tap Clipboard Paste Button:** sits right beside `Switch to navigation` above the soft keyboard and reads the clipboard on click (100% compatible with Android 10+ clipboard privacy).
  - Works seamlessly with modern soft keyboards, swipe-typing, Cyrillic, and Android 14–16 `replaceText` (via an isolated API 34 subclass so `minSdk 21` remains intact).
  - Material You **accent-highlighted Microphone button** triggers Android Speech Recognition (`RU` default, configurable `Auto / RU / EN`) or optional **Native TV Assistant PCM Streaming** (`msg 30–32`).

</details>

## Controls and tactile map

| Control / Gesture | TV Action | Tactile Signature (Tier 3 LRA) |
|---|---|---|
| **Touchpad Tap** | `DPAD_CENTER` (OK) | Inward dome click (`THUD → 11ms → CLICK`) + accent pulse ring |
| **Touchpad Long-Press** | Hold `DPAD_CENTER` (Context Menu) | `135ms` anticipation `LOW_TICK` → `280ms` deep press (`QUICK_RISE → THUD`) + lift release |
| **Touchpad Swipe / Fling** | 360° D-Pad Navigation + Inertia | Pre-baked velocity-coupled `LOW_TICK` wheel (axis-weighted + exponential coasting decay) |
| **Two-Finger Tap** | `KEYCODE_BACK` | Descending unwind (`QUICK_FALL` / `TICK → LOW_TICK`) |
| **Two-Finger Swipe** | Fast Navigation (`1.75×`) | Accelerated wheel detents |
| **Menu (`☰`)** | `KEYCODE_MENU` | Light crisp double-beat (`LOW_TICK → 16ms → TICK`) |
| **Back (`←`)** | `KEYCODE_BACK` | Descending unwind (`QUICK_FALL`) |
| **Home (`⌂`)** | `KEYCODE_HOME` | Grounded center anchor (`THUD → 14ms → CLICK`) |
| **Mic (Accent Pill)** | Voice Input (`RU` / `Auto` / `EN` or TV PCM) | Rising listening chime (`QUICK_RISE → 18ms → TICK`) |
| **Mic Long-Press** | Open Live Keyboard | `135ms` anticipation tick → drawer slide-in (`LOW_TICK → 24ms → TICK`) |
| **Vol+ / Vol−** (+ Phone Hardware Keys) | `VOLUME_UP` / `VOLUME_DOWN` | Directional pitch (`Vol+` bright `TICK` vs `Vol−` deep `LOW_TICK`) + cushioned `THUD` wall-bump at `0` / `max` |
| **Mute (`🔇`)** | `VOLUME_MUTE` | Hard mechanical latch (`CLICK → 16ms → THUD`) |
| **Prev / Play-Pause / Next** | Media Transport (Hold = Rewind / FF) | Directional two-beat skip (`◄··` / `··►`) & crisp transport snap |
| **Power (Top-Right)** | Tap = Sleep/Wake (or WoL) · Hold = Power Menu | Heavy switch tap · `135ms` anticipation → `SLOW_RISE → THUD` ignition drop on hold |

---

## Project structure

```text
tenaya-remote/
├── AndroidManifest.xml                   # Package tenaya.korg1ch.remote (minSdk 21, targetSdk 35)
├── proguard-rules.pro                    # R8 shrink / optimize / repackage rules
├── build.sh                              # Standalone POSIX Linux/macOS build script (F-Droid & CI)
├── build.ps1                             # Standalone Windows PowerShell build script
├── README.md                             # Project overview, controls & quickstart
├── ARCHITECTURE.md                       # Engineering decisions ("what, why, how") & protocol deep dive
├── LICENSE                               # GNU GPL v3.0
├── .github/workflows/build.yml           # GitHub Actions CI build & release workflow
├── fastlane/metadata/android/            # F-Droid store metadata & changelogs (en-US, ru-RU)
├── res/
│   ├── drawable/                         # Adaptive icon layers, QS tile, notification & 4×2 widget vectors
│   ├── layout/                           # 4×2 Material You RemoteWidgetProvider layout
│   ├── mipmap-anydpi-v21/                # Legacy API 21–25 launcher icon fallback
│   ├── mipmap-anydpi-v26/                # Adaptive launcher icon definition (with monochrome layer)
│   ├── values/ & values-night/           # English strings, dark/light themes & fallback widget colors
│   ├── values-v31/ & values-night-v31/   # Material You dynamic wallpaper colors for widget (API 31+)
│   ├── values-ru/                        # Russian localization
│   └── xml/                              # App shortcuts & 4×2 widget provider metadata
└── src/tenaya/korg1ch/remote/
    ├── MainActivity.java                 # Activity lifecycle, M3 Expressive layout, dialogs, share/voice routing
    ├── RemoteTileService.java            # Android Quick Settings Tile (API 24+)
    ├── RemoteWidgetProvider.java         # Material You 4×2 Home Screen D-Pad Widget with per-widget TV switcher
    ├── TvControlsService.java            # Android Device Controls provider (API 30+: Power, Play/Pause, Volume slider)
    ├── TvMediaNotification.java          # Optional MediaSession + Notification.MediaStyle mini-remote
    ├── RemoteCommandActivity.java        # Zero-UI trampoline for NFC tags, QR codes & tenaya:// deep links
    ├── RemoteCommandReceiver.java        # Headless BroadcastReceiver for Tasker, MacroDroid & ADB
    ├── protocol/
    │   ├── ProtoCodec.java               # Zero-dependency Protobuf wire encoder/decoder (varint framing)
    │   ├── AtvCertManager.java           # RSA-2048 X.509 v3 cert generation, mTLS & stable-ID TOFU pinning
    │   ├── DiscoveryManager.java         # mDNS _androidtvremote2._tcp discovery, API 34+ IPv4/IPv6 & DHCP migration
    │   ├── WakeOnLan.java                # VPN-safe IEEE 802.3 UDP Magic Packet sender
    │   ├── VoiceStreamer.java            # 8 kHz 16-bit mono PCM AudioRecord streamer for ATVR v2 msg 30-32
    │   ├── RemoteActionDispatcher.java   # Auto-idling headless command engine shared by all OS integrations
    │   └── AtvRemoteClient.java          # Protocol v2 client (:6467/:6466, OEM negotiation, IME, voice, TV state)
    ├── haptic/
    │   └── HapticHelper.java             # Zero-allocation 3-tier adaptive tactile engine & 10-step perceptual curve
    └── ui/
        ├── DynamicTheme.java             # Material You tonal palette resolver (Auto / Light / Dark)
        ├── UiDrawables.java              # M3 Expressive analytic springs, corner-morphing & transition helpers
        ├── VectorIcons.java              # Procedural Canvas icon renderer
        ├── TouchpadView.java             # Zero-allocation 360° inertial touchpad & 8-way analog D-pad
        ├── GamepadView.java              # 6-finger multi-touch Material 3 digital gamepad (D-Pad, ABXY, L1/L2/R1/R2)
        ├── M3SliderView.java             # Material 3 Expressive spring-gliding discrete slider
        └── LiveRemoteEditText.java       # Zero-latency InputConnection live keyboard bridge (API 21–36)
```

---

## Automation, NFC and external control

Tenaya Remote exposes a zero-UI background command interface for **Tasker**, **MacroDroid**, **Automate**, **NFC tags**, **QR codes**, and **Assistant Routines**:

### Deep-Link URIs (NFC Tags / QR / Routines)
```text
tenaya://cmd?cmd=play_pause
tenaya://cmd?cmd=wake
tenaya://cmd?cmd=mute
tenaya://cmd?cmd=vol_up
tenaya://cmd?cmd=link&url=https://youtu.be/dQw4w9WgXcQ
tenaya://cmd?cmd=text&text=hello
```

### Broadcast Intent (Tasker / MacroDroid / ADB)
```bash
adb shell am broadcast -a tenaya.korg1ch.remote.ACTION_CMD \
  -n tenaya.korg1ch.remote/.RemoteCommandReceiver \
  --es cmd play_pause
```
Supported `cmd` values: `play_pause`, `play`, `pause`, `next`, `prev`, `rewind`, `ff`, `vol_up`, `vol_down`, `mute`, `power`, `wake`, `home`, `back`, `ok`, `up`, `down`, `left`, `right`, `menu`, `search`, `enter`, `text` (`--es text ...`), `link` (`--es url ...`), `key` (`--ei keycode ...`). Optional `--es device <id-or-ip>` targets a specific saved TV.

---

## Building from source

### Prerequisites
- **JDK 11+** (`javac`, `jar`, `keytool`)
- **Android SDK** (`ANDROID_HOME` or `ANDROID_SDK_ROOT`) with `build-tools` (`aapt2`, `lib/d8.jar` with R8, `zipalign`, `apksigner`) and `platforms/android-35`+

### Linux / macOS (F-Droid & GitHub Actions)
```bash
chmod +x ./build.sh
./build.sh                 # Builds, R8-shrinks & signs out/tenaya-remote.apk
./build.sh --unsigned      # Builds aligned unsigned out/tenaya-remote-unsigned.apk (F-Droid)
```

### Windows (PowerShell)
```powershell
powershell -ExecutionPolicy Bypass -File .\build.ps1
```
Output APK: `out\tenaya-remote.apk` (automatically signed with `~/.android/debug.keystore`, or pass `-Keystore`, `-KsPass`, `-KeyPass`, `-KeyAlias` for release signing).

### Install via ADB
```bash
adb install -r ./out/tenaya-remote.apk
```

---

## Compatibility

- **Phone:** Android 5.0 (`API 21`) through Android 17 (`API 36+`, `targetSdk 35`). Material You dynamic Light/Dark colors activate automatically on Android 12+ (`API 31+`); primitive-based tactile choreography activates on Android 11/12+ (`API 30/31+`) with graceful waveform and ERM fallbacks down to Android 5.0.
- **TV:** Any Android TV device supporting Remote Service Protocol v2 (`_androidtvremote2._tcp`), as well as compatible open-source daemons.

---

## License and disclaimer

Released under the **GNU General Public License v3.0 or later** — see [LICENSE](LICENSE).

*Tenaya Remote is an independent open-source project. It is not affiliated with, endorsed by, or sponsored by Google LLC or any other device manufacturer. Android and Android TV are trademarks of Google LLC.*
