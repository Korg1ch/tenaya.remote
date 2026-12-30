# Tenaya Remote — Architecture & Engineering Guide

This document explains **what** every subsystem in **Tenaya Remote** (`tenaya.korg1ch.remote`) does, **how** it works under the hood, and **why** each architectural decision was made instead of conventional heavyweight alternatives.

---

## 1. Engineering Philosophy & Design Decisions ("Why This Way?")

Every technical choice in Tenaya Remote optimizes for four invariants: **minimal binary & storage footprint**, **zero telemetry / zero third-party runtime dependencies**, **sub-frame tactile & visual responsiveness**, and **100% deterministic F-Droid / CI builds**.

### 1.1 Why Pure Java + Raw Android SDK (No Gradle, AndroidX, Compose, or Kotlin Stdlib)?
Pulling in Jetpack Compose, Material Components, AppCompat, Kotlin stdlib, and Protobuf-lite adds **15–40 MB** of AAR bytecode and resources, requires multi-gigabyte Gradle daemon caches, and breaks reproducible builds whenever upstream transitive dependencies churn.
- Compiling pure Java 8 directly against `android.jar` with `aapt2` + `javac` + `R8` produces a **~226 KB universal APK** (`~177 KB` uncompressed `STORED` `classes.dex` after R8), compiles cleanly from scratch in ~10 seconds on any machine with JDK + Android SDK, and carries zero hidden background initializers (WorkManager, Jetpack Startup, Analytics).

### 1.2 Why `R8` + `aapt2 optimize` + Uncompressed `m=0 STORED` `classes.dex`?
Android's **Settings -> Storage -> App size** is not just the APK file size — it equals:
```text
App size = base.apk + oat/arm64/base.odex + oat/arm64/base.vdex + oat/arm64/base.art
```
1. **R8 (`--release`, `-repackageclasses ''`, `-overloadaggressively`, `javac -g:none`):** strips all debug line/variable tables, removes `Log.v/d/i`, dead-strips unused methods and `R$*` constants, merges anonymous/lambda classes, and shrinks `classes.dex` — which simultaneously shrinks ART's ahead-of-time compiled `base.odex`.
2. **`aapt2 optimize --collapse-resource-names --shorten-resource-paths`:** collapses verbose resource entry names in `resources.arsc` and shortens ZIP paths while keeping integer resource IDs (`0x7f...`) untouched.
3. **True `ZIP_STORED` (`m=0`, 4-byte aligned) for `classes.dex`:** On Android 9+ (`API 28+`), if `classes.dex` is stored uncompressed (`method=0`) and 4-byte aligned (`zipalign -p 4`), ART memory-maps `classes.dex` **directly out of `base.apk`** instead of extracting a duplicate uncompressed copy into `base.vdex`.
   - *Subtle Windows pitfall avoided:* `.NET Framework 4.x`'s `CompressionLevel.NoCompression` in PowerShell 5.1 writes ZIP `method=8` (Deflate stored blocks) instead of `method=0` (`STORED`), causing a large APK *and* a duplicate `base.vdex` copy. Using JDK's `jar ufM0` on Windows (and `zip -q -0` on Linux) guarantees genuine `method=0`, cutting installed `App size` by **>2x** and eliminating cold-start decompression overhead.

### 1.3 Why Pure Android TV Remote Protocol v2 (No Bluetooth HID / No ADB)?
- **Bluetooth HID** requires `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` / `ACCESS_FINE_LOCATION` (API < 31), suffers from broken OEM HID-device stacks on budget phones, and cannot receive live TV state (volume, mute, standby, IME focus).
- **ADB-over-Wi-Fi** requires enabling Developer Options on the TV, breaks after reboots on non-rooted boxes, and cannot pass Unicode/Cyrillic reliably via `input text`.
- **Android TV Remote Protocol v2 (`_androidtvremote2._tcp`)** works out of the box on every modern Android TV with zero TV setup, supports mutual TLS encryption, live state sync, native Unicode IME, App Link launching (`msg 90`), and PCM voice streaming (`msg 30–32`).

### 1.4 Why Hardware-Stable Device Identity (`bt:` / `cert:`) Instead of IP or Display Name?
Routers reassign DHCP leases (`192.168.x.y`), and households often own multiple identically named devices. `DiscoveryManager` keys every saved TV by:
1. `bt:<normalized-mac>` from the mDNS `bt=` TXT record (kept strictly separate from LAN/Wi-Fi Wake-on-LAN MACs), or
2. `cert:<sha256-prefix>` from the TV's TLS certificate fingerprint (migrated automatically on first pairing).
When a TV's IP changes, its saved name, TOFU certificate pin, Wake-on-LAN MAC, and widget binding migrate automatically without re-pairing.

### 1.5 Why `sendText()` + Tracked Cursor Instead of `sendImeEdit(0, 0, delta)`?
Stock Android TV Remote Service treats `RemoteImeBatchEdit` fields `(start, end)` as absolute cursor offsets. Sending `(0, 0, "abc")` repeatedly inserts each character at index `0`, causing text to appear **backwards** (`"cba"`). `AtvRemoteClient` tracks the live IME cursor offset from `RemoteImeShowRequest` / `RemoteImeBatchEdit` and appends via `sendText()` (updating local cursor position on inserts and `KEYCODE_DEL` / `ENTER`).

### 1.6 Why an Isolated `Api34RemoteInputConnection` Subclass?
Android 14 (`API 34`) added `InputConnection.replaceText(...)`, used heavily by modern swipe keyboards. Isolating it in a nested `Api34RemoteInputConnection` subclass loaded only inside `if (Build.VERSION.SDK_INT >= 34)` (and explicitly kept in `proguard-rules.pro`) gives full Android 14–16 keyboard support while keeping `minSdk 21` ART verification clean.

### 1.7 Why Off-UI-Thread Pre-Baked Haptics + 10-Step Perceptual Gain?
- Calling `VibrationEffect.startComposition().addPrimitive(...).compose()` and `VibrationAttributes.createForUsage(...)` inside 60–120 Hz swipe/fling loops allocates objects on the UI thread and stalls on binder IPC to `vibrator` HAL. `HapticHelper` pre-bakes every composition and quantized swipe/fling/volume table once in `rebuildCache()` and dispatches them asynchronously on a dedicated `HandlerThread` (`tenaya_haptic`) with coalescing for continuous ticks (`MSG_CONT`) and guaranteed priority for discrete clicks (`MSG_DISCRETE`).
- A perceptual gain table (`0.22x .. 1.45x`, default stop `7/10 = 1.00x`) with soft-knee saturation above `0.85` preserves contrast between medium and strong effects on boost stops (`8–10`).

### 1.8 Why a Custom 25-Line `UpdateFileProvider` Instead of `androidx.core.content.FileProvider`?
Pulling in `androidx.core` just to share a single cached APK URI with Android's PackageInstaller would add hundreds of KB of unrelated bytecode. `UpdateFileProvider` extends `ContentProvider` directly (`exported=false`, `grantUriPermissions=true`), exposes **strictly** `cacheDir/updates/tenaya-remote-update.apk` in read-only mode, and weighs `< 800 bytes` in DEX.

### 1.9 Why an Auto-Idling Queued Dispatcher (`RemoteActionDispatcher`)?
Widgets, Device Controls, Notification Media Controls, NFC `tenaya://` deep links, and Tasker broadcasts all need to fire commands when `MainActivity` is closed — without a permanent foreground service draining battery. `RemoteActionDispatcher` maintains a thread-safe `ArrayDeque` (up to 8 pending commands so bursts never drop or leave `goAsync()` hanging), caches `DiscoveryManager`, reuses one `AtvRemoteClient` across bursts, and closes the socket after **8 seconds** of inactivity.

---

## 2. Package & Component Architecture

```mermaid
flowchart TB
    MA["<b>MainActivity</b><br/>M3 UI, Keyboard, Voice, Dialogs"]
    OS["<b>OS Entry Points</b><br/>Widget 4x2, Controls, QS Tile<br/>Media Notif, NFC, Tasker"]

    subgraph core["App & Updater (tenaya.korg1ch.remote)"]
        UM["<b>UpdateManager</b><br/>24h GitHub Releases Check<br/>APK Cache & Install Flow"]
        UFP["<b>UpdateFileProvider</b><br/>Zero-Dep ContentProvider"]
        RCA["<b>RemoteCommandActivity</b><br/>Sanitized tenaya:// Deep Links"]
        RCR["<b>RemoteCommandReceiver</b><br/>goAsync() Broadcast Entry"]
        TMN["<b>TvMediaNotification</b><br/>Lock-Screen MediaSession"]
    end

    subgraph proto["Protocol Layer (protocol/)"]
        RAD["<b>RemoteActionDispatcher</b><br/>Queued Headless Engine (8s Idle)"]
        DM["<b>DiscoveryManager</b><br/>mDNS + Stable Hardware ID"]
        ARC["<b>AtvRemoteClient</b><br/>:6467 Pair & :6466 mTLS<br/>TCP_NODELAY + IPTOS_LOWDELAY"]
        ACM["<b>AtvCertManager</b><br/>RSA-2048 X.509 & TOFU Pin"]
        PC["<b>ProtoCodec</b><br/>Varint Protobuf Codec"]
        WOL["<b>WakeOnLan</b><br/>VPN-Safe LAN Magic Packet"]
        VS["<b>VoiceStreamer</b><br/>8 kHz PCM -> msg 30-32"]
    end

    subgraph ui["UI & Haptics (ui/ & haptic/)"]
        DT["<b>DynamicTheme</b><br/>Material You accent1 & accent3"]
        UD["<b>UiDrawables</b><br/>Analytic Springs & Shape Morph"]
        TP["<b>TouchpadView</b><br/>360° Inertial Pad & 8-Way D-Pad"]
        GP["<b>GamepadView</b><br/>6-Finger Portrait & Landscape"]
        KB["<b>LiveRemoteEditText</b><br/>Zero-Latency IME Bridge"]
        SL["<b>M3SliderView & M3SwitchView</b><br/>Spring-Morphed M3 Controls"]
        VI["<b>VectorIcons</b><br/>100% Procedural Canvas Icons"]
        HH["<b>HapticHelper</b><br/>3-Tier Off-UI Tactile Engine"]
    end

    MA --> DM & ARC & WOL & VS & UM & TMN
    MA --> DT & UD & TP & GP & KB & SL & VI & HH
    UM --> UFP
    OS --> RCA & RCR & RAD
    RCA & RCR --> RAD
    RAD --> DM & ARC & WOL
    ARC --> ACM & PC
    TP & GP & SL --> HH & UD
    KB --> ARC & HH
```

---

## 3. Android TV Remote Protocol v2 (`protocol/`)

### 3.1 Wire Framing & Low-Latency Socket Tuning (`ProtoCodec`, `AtvRemoteClient`)
- Every packet over TLS (`:6467` and `:6466`) is prefixed with an unsigned base-128 **varint** byte length, followed by standard Protobuf binary fields (wire types `0` varint, `2` length-delimited).
- Both the raw TCP socket and wrapped `SSLSocket` set `TCP_NODELAY = true` (disabling Nagle buffering) and `IPTOS_LOWDELAY (0x10)` (Wi-Fi WMM interactive traffic priority) for minimal swipe/button jitter.
- All UI callbacks check monotonic `sessionGen` to drop stale events from closed sockets. In `submitPin()`, `onPaired` is dispatched **before** `connect()` increments `sessionGen` so the pairing dialog always closes, pins the certificate, and fires confirmation haptics cleanly.

### 3.2 Cryptography & TOFU Pinning (`AtvCertManager`)
- Generates a persistent **RSA-2048** keypair and self-signed **X.509 v3** DER certificate on first run (`filesDir/atvr_client.key` & `atvr_client.der`, `CN=tenaya-remote`).
- Implements **TOFU (Trust On First Use)** keyed by stable device ID (with host fallback & seamless DHCP pin migration): pins the TV's SHA-256 certificate digest upon pairing and verifies it on every subsequent remote session.
- **PIN Secret Calculation:**
  ```text
  alpha = SHA-256(clientModulus || clientExponent || serverModulus || serverExponent || hexDecode(pin[2..6]))
  ```
  Verifies `alpha[0] == hexDecode(pin[0..2])` locally before transmitting the 32-byte digest. The PIN dialog auto-focuses with keyboard visible, filters input strictly to hex `[0-9A-F]`, and auto-submits on the 6th character.

### 3.3 Pairing & Remote Session Lifecycle

```mermaid
sequenceDiagram
    participant Phone as Tenaya Remote
    participant TV as Android TV (:6467 / :6466)

    Note over Phone,TV: Phase 1 — Discovery (mDNS _androidtvremote2._tcp)
    Phone->>TV: NsdManager discover & resolve (API 34+ IPv4, bt= MAC)

    Note over Phone,TV: Phase 2 — Pairing (:6467 mTLS, first time only)
    Phone->>TV: PairingRequest + PairingOption + PairingConfiguration
    TV-->>Phone: Displays 6-HEX PIN on TV
    Phone->>TV: PairingSecret (auto-submitted on 6th hex digit)
    TV-->>Phone: PairingSecretAck (status=200, SHA-256 cert pinned)

    Note over Phone,TV: Phase 3 — Remote Session (:6466 mTLS)
    TV-->>Phone: RemoteConfigure (TV feature mask)
    Phone->>TV: RemoteConfigure (code1 = tvMask & OUR_CAPS)
    TV-->>Phone: RemoteSetActive
    Phone->>TV: RemoteSetActive
    loop Active Session
        TV-->>Phone: RemotePingRequest / RemoteStart (awake) / Volume
        Phone->>TV: RemotePingResponse
        Phone->>TV: RemoteKeyInject (SHORT / START_LONG / END_LONG)
        Phone->>TV: RemoteImeBatchEdit (cursor-tracked UTF-8 text)
        Phone->>TV: RemoteAppLinkLaunchRequest (msg 90 URL)
        Phone->>TV: RemoteVoiceBegin / Payload / End (8 kHz PCM)
    end
```

### 3.4 OEM Hardening & Resilience
- **Feature-Mask Negotiation (`RemoteConfigure.code1`):** Intersects our supported capabilities with the TV's advertised mask (avoiding disconnects on older Android 9–11 TVs).
- **Standby Detection (`RemoteStart`):** Reads Protobuf3 `RemoteStart` awake flag accurately so the Power icon reflects real TV sleep state.
- **Anti-Loop Wake Reconnect & WoL Grace:** Retries `:6466` instead of falsely forcing `:6467` re-pair when a waking TV drops the initial handshake; holds a 30 s silent wake grace window after Wake-on-LAN.
- **VPN-Bypassing Wake-on-LAN (`WakeOnLan`):** Enumerates active non-loopback IPv4 LAN `NetworkInterface` broadcast addresses and sends 3x IEEE 802.3 Magic Packets (`6x0xFF + 16xMAC`) to UDP `:9` and `:7` (strictly using LAN/Wi-Fi MAC, never mDNS `bt=` MAC).

---

## 4. Material 3 Expressive UI, Touchpad & Gamepad (`ui/`)

### 4.1 Dynamic Color & Spring Physics (`DynamicTheme`, `UiDrawables`)
- **Material You (`API 31+`):** Resolves wallpaper-tinted `neutral1`/`neutral2` surfaces, primary `system_accent1` (`accent` / `onAccent`), and complementary tertiary `system_accent3` (`accent2` / `onAccent2`, used for the Settings update indicator badge), with curated light/dark fallbacks on API 21–30.
- **Analytic Springs:** `SPRING_FAST` (`zeta = 0.64, omega = 14.5`) and `SPRING_EXPRESSIVE` (`zeta = 0.56, omega = 13.5`) evaluate the closed-form damped harmonic oscillator with zero external libraries.
- **M3 Expressive Segmented Settings (`M3SliderView`, `M3SwitchView`):**
  - Settings toggles and the Updates row form a unified M3 Expressive Segmented List Group (`2dp` gap, outer corners `22dp`, inner seams `6dp`).
  - `M3SwitchView` is a standalone zero-allocation `View` (`52x32dp` track, spring-morphed `16dp <-> 24dp` thumb, cancels in-flight animators on rapid taps, cleans up in `onDetachedFromWindow()`).
  - `MainActivity` caches `TF_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL)` once instead of hitting native font lookup on every sheet/dialog build.

### 4.2 360° Inertial Touchpad & 8-Way Analog D-Pad (`TouchpadView`)
- **Zero-Allocation `onDraw()`:** Text metrics and diagonal unit vectors are pre-computed once.
- **Clean Single-Finger Touchpad:** Independent X/Y accumulators (`STEP_DP = [68, 56, 46, 36, 26] dp`) with 2D diagonal fling inertia (`> 1050 dp/s`, `0 / 2 / 4 / 6 / 9` ticks). Two-finger gestures and click ripple rings were deliberately removed to prevent accidental `Back` triggers and visual clutter.
- **Native Hold Timing:**
  - **D-Pad center (`OK`):** Sends `DIR_START_LONG` immediately on `ACTION_DOWN` and `DIR_END_LONG` on release (or thumb slide-out) — zero artificial delay, Android TV decides short vs long press natively.
  - **Touchpad surface:** Short tap sends `DIR_SHORT` immediately on `ACTION_UP`; holding stationary for `220 ms` (`LONG_PRESS_MS`) sends `DIR_START_LONG` so the TV handles native long-press without double delay.

### 4.3 6-Finger Digital Gamepad (`GamepadView`)
- Full multi-touch digital controller supporting simultaneous D-pad + ABXY + `L1/L2/R1/R2` + `SELECT/HOME/START` (`DIR_START_LONG` / `DIR_END_LONG` per pointer).
- **Ergonomic Portrait Handheld Layout:** Places `L2/L1` and `R1/R2` directly above the left/right thumb clusters and anchors `SELECT/HOME/START` cleanly below the D-pad and ABXY in natural thumb reach.
- **Landscape Layout:** Wide controller layout with top shoulder bar and spacious side thumb clusters.

---

## 5. Zero-Latency Live Keyboard (`ui/LiveRemoteEditText.java`)

1. Wraps `InputConnection` in `BaseRemoteInputConnection` (API 21–33) or isolated `Api34RemoteInputConnection` (API 34+ adding `replaceText`).
2. Tracks only the active IME `composing` buffer locally — nothing echoes on the phone screen.
3. Computes longest common prefix on composing/commit deltas, emits `prev.length() - prefix` x `KEYCODE_DEL`, and sends the UTF-8 delta via `client.sendText(...)`.
4. Explicit **Paste** button reads `ClipboardManager` inside a focused click handler (Android 10+ compliant, no unsolicited privacy toasts).

---

## 6. Zero-Allocation 3-Tier Procedural Tactile Engine (`haptic/HapticHelper.java`)

### 6.1 Hardware Probing, Off-UI Dispatch & Cache
At startup, `HapticHelper` probes `Vibrator` / `VibratorManager`, caches `VibrationAttributes.USAGE_TOUCH` (API 33+), adapts `continuousMinGapMs` from `getPrimitiveDurations()` (API 31+), and pre-bakes all fixed `VibrationEffect` compositions plus **8-bucket** swipe/encoder/fling tables and 9-step volume repeat tables. All vibrations run on a dedicated `HandlerThread` (`tenaya_haptic`) with continuous-tick coalescing.

| Tier | Detection Criteria | Synthesis Strategy | Continuous Min Gap |
|---|---|---|---|
| **Tier 3 (`LRA_PRIM`)** | API 30+ with LRA primitives (`TICK`/`CLICK`/`LOW_TICK`/`THUD`/`QUICK_RISE`/`QUICK_FALL`) | Pre-baked 1/2/3-primitive `VibrationEffect.Composition` | Adaptive (`12–28 ms`) |
| **Tier 2 (`AMP_WAVE`)** | API 26+ with `hasAmplitudeControl()` | Pre-baked multi-stage `createWaveform()` envelopes | `14 ms` |
| **Tier 1 (`ERM_LEGACY`)** | API 21–25 or no amplitude control | Minimum spin-up pulses + `42–54 ms` spin-down air gaps | `30 ms` |

### 6.2 Procedural Motion Algorithms & Recipes (Tier 3 LRA)
- **3-Phase Mechanical Dome (`okForceClick`):** `LOW_TICK (0.30)` -> `+7ms` -> `CLICK (0.92)` -> `+18ms` -> `TICK (0.24)` (pre-tension -> dome collapse -> membrane rebound).
- **Inertial Click-Wheel Encoder (`navSwipe`):**
  - First step from rest (`dt > 240ms`) fires `fxSwipeBreakout` (`LOW_TICK 0.40 -> +8ms -> TICK 0.56`), simulating detent breakout.
  - Rapid streaks (`dt < 85ms`, `swipeStreak >= 2`) switch to alternating crisp encoder buckets (`fxSwipeCrisp` / `fxSwipeCrispAlt`, odd/even micro-modulation) for a metallic scroll-wheel feel without monotone buzz.
- **Parking Detent (`flingTick`):** Exponentially decaying buckets ending with a soft two-beat parking latch (`fxFlingFinal`: `LOW_TICK 0.22 -> +14ms -> TICK 0.14`).
- **Directional & Scale Signatures:**
  - `backStep()`: `TICK (0.64) -> +9ms -> QUICK_FALL (0.56) -> +22ms -> LOW_TICK (0.26)`
  - `homeAnchor()`: `THUD (0.68) -> +12ms -> CLICK (0.84) -> +25ms -> LOW_TICK (0.28)`
  - `forceDeepPress()`: `QUICK_RISE (0.48) -> +10ms -> THUD (0.96) -> +24ms -> LOW_TICK (0.34)`
  - `volumeStep(up, r)`: Blind-distinguishable `TICK` (up) vs `LOW_TICK` (down) with tactile scale markers on every 5th repeat (`r == 4 || r == 8`) and `volumeBoundary()` thud at `0` / `max`.

---

## 7. Built-In GitHub Releases Updater (`UpdateManager` & `UpdateFileProvider`)

- **Zero Cold-Start Impact:** Initialized inside `rootView.post(...)` after the first frame renders.
- **Daily Background Check:** Throttled to once per **24 hours** (`CHECK_INTERVAL_MS`); queries `https://api.github.com/repos/Korg1ch/tenaya.remote/releases/latest` using `HttpURLConnection` + built-in `org.json`, selects only signed `*.apk` assets (excluding `-unsigned.apk`), and compares semver (`major.minor.patch`).
- **Subtle Visual Indicator:** When a newer release is available, `updateSettingsBadge()` tints the top-bar Settings button in the secondary Material You accent (`theme.accent2` / `system_accent3`).
- **Cached Download & Safe Install:**
  - Downloads into `cacheDir/updates/tenaya-remote-update.apk.part`, verifies ZIP/APK magic bytes (`PK`) and size (`> 50 KB`), and atomically renames to `tenaya-remote-update.apk`. Re-tapping installs from cache without re-downloading.
  - On API 26+, checks `canRequestPackageInstalls()`. If missing, redirects to `ACTION_MANAGE_UNKNOWN_APP_SOURCES` and automatically launches the installer when returning via `onResume()`.
  - On startup (`cleanupInstalledCache()`), automatically deletes the cached APK once `installedVersion >= cachedVersion`.

---

## 8. Headless Android OS Integrations & Security Hardening

All non-Activity integrations share `RemoteActionDispatcher` (singleton, queued `ArrayDeque`, 8 s idle auto-disconnect):
- **`RemoteWidgetProvider` (`4x2` Widget):** Stores per-`appWidgetId` target device ID; tapping the TV pill cycles saved devices directly on the Home Screen.
- **`TvControlsService` (`API 30+`):** Publishes `Power/Wake`, `Play/Pause`, and live-synced `Volume + Mute` per saved TV.
- **`TvMediaNotification`:** Opt-in `MediaSession` + `Notification.MediaStyle` exposing 5 actions routed to `RemoteCommandReceiver`.
- **`RemoteTileService` (`API 24+`):** Quick Settings tile using API 34+ `startActivityAndCollapse(PendingIntent)` with legacy fallback.
- **`RemoteCommandActivity` & `RemoteCommandReceiver`:**
  - `RemoteCommandReceiver` uses `goAsync()` with a 6.5 s safety cap so Android 12+ Cached Apps Freezer cannot freeze the process mid-TLS handshake.
  - `RemoteCommandActivity` sanitizes untrusted `BROWSABLE` `tenaya://` deep links: restricts `link`/`open`/`url` strictly to `http://` and `https://` (blocking `file://`, `javascript:`, `intent:`, `content://`), caps payload length at `2048` chars, and blocks raw `keycode` injection over public deep links.

---

## 9. Deterministic Build & Shrink Pipeline (`build.sh` & `build.ps1`)

Both `build.sh` (Linux/macOS, F-Droid & GitHub Actions) and `build.ps1` (Windows) execute the exact same 5 reproducible stages:

1. **`aapt2 compile` + `aapt2 link --proguard` + `aapt2 optimize`** — compiles `res/`, generates `R.java` and manifest keep rules (`aapt_rules.pro`), then collapses resource names & shortens internal APK paths.
2. **`javac --release 8 -g:none`** — compiles all Java sources with debug line/variable tables stripped.
3. **`R8 --release --min-api 21`** (invoked directly from `$BUILD_TOOLS/lib/d8.jar` with `aapt_rules.pro` + `proguard-rules.pro`) — tree-shakes dead code, strips `Log.v/d/i`, inlines helpers, repackages internal classes, and emits a single compact `classes.dex`.
4. **True `STORED` (`m=0`) DEX pack + `zipalign -p 4`** — injects `classes.dex` uncompressed via `jar ufM0` (Windows) or `zip -q -0` (Linux) and 4-byte aligns all uncompressed entries for direct ART mmap.
5. **`apksigner sign`** — signs `out/tenaya-remote.apk` (skipped with `--unsigned` in `build.sh` for F-Droid).
