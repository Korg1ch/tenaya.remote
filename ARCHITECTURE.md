# Tenaya Remote — Architecture & Engineering Guide

This document explains **what** every subsystem in **Tenaya Remote** (`tenaya.korg1ch.remote`) does, **how** it works under the hood, and **why** each architectural decision was made instead of conventional heavyweight alternatives.

---

## 1. Engineering Philosophy & Design Decisions ("Why This Way?")

Every technical choice in Tenaya Remote optimizes for four invariants: **minimal binary & storage footprint**, **zero telemetry / zero third-party runtime dependencies**, **sub-frame tactile & visual responsiveness**, and **100% deterministic F-Droid / CI builds**.

### 1.1 Why Pure Java + Raw Android SDK (No Gradle, AndroidX, Compose, or Kotlin Stdlib)?
Pulling in Jetpack Compose, Material Components, AppCompat, Kotlin stdlib, and Protobuf-lite adds **15–40 MB** of AAR bytecode and resources, requires multi-gigabyte Gradle daemon caches, and breaks reproducible builds whenever upstream transitive dependencies churn.
- Compiling pure Java 8 directly against `android.jar` with `aapt2` + `javac` + `R8` produces a **~186 KB APK** (`71 KB` of actual Dalvik instructions after R8), compiles cleanly from scratch in ~10 seconds on any machine with JDK + Android SDK, and carries zero hidden background initializers (`ContentProvider`s, WorkManager, Startup).

### 1.2 Why `R8` + `aapt2 optimize` + Uncompressed `m=0 STORED` `classes.dex`?
Android's **Settings → Storage → App size** is not just the APK file size — it equals:
```text
App size = base.apk + oat/arm64/base.odex + oat/arm64/base.vdex + oat/arm64/base.art
```
1. **R8 (`--release`, `-repackageclasses ''`, `javac -g:none`):** strips all debug line/variable tables, removes `Log.v/d/i`, dead-strips unused methods and `R$*` constants, merges anonymous/lambda classes, and shrinks `classes.dex` by ~35% — which simultaneously shrinks ART's ahead-of-time compiled `base.odex`.
2. **`aapt2 optimize --collapse-resource-names --shorten-resource-paths`:** collapses verbose resource entry names in `resources.arsc` and shortens ZIP paths while keeping integer resource IDs (`0x7f...`) untouched.
3. **True `ZIP_STORED` (`m=0`, 4-byte aligned) for `classes.dex`:** On Android 9+ (`API 28+`), if `classes.dex` is stored uncompressed (`method=0`) and 4-byte aligned (`zipalign -p 4`), ART memory-maps `classes.dex` **directly out of `base.apk`** instead of extracting a duplicate uncompressed copy into `base.vdex`.
   - *Subtle Windows pitfall avoided:* `.NET Framework 4.x`'s `CompressionLevel.NoCompression` in PowerShell 5.1 writes ZIP `method=8` (Deflate stored blocks) instead of `method=0` (`STORED`), causing the worst of both worlds (large APK *and* a duplicate `base.vdex` copy!). Using JDK's `jar ufM0` on Windows (and `zip -q -0` on Linux) guarantees genuine `method=0`, cutting installed `App size` by **>2×** and eliminating cold-start decompression overhead.

### 1.3 Why Pure Android TV Remote Protocol v2 (No Bluetooth HID / No ADB)?
- **Bluetooth HID** requires `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` / `ACCESS_FINE_LOCATION` (API < 31), suffers from broken OEM HID-device stacks on budget phones, and cannot receive live TV state (volume, mute, standby, IME focus).
- **ADB-over-Wi-Fi** requires enabling Developer Options on the TV, breaks after reboots on non-rooted boxes, and cannot pass Unicode/Cyrillic reliably via `input text`.
- **Android TV Remote Protocol v2 (`_androidtvremote2._tcp`)** works out of the box on every modern Android TV with zero TV setup, supports mutual TLS encryption, live state sync, native Unicode IME, App Link launching (`msg 90`), and PCM voice streaming (`msg 30–32`).

### 1.4 Why Hardware-Stable Device Identity (`bt:` / `cert:`) Instead of IP or Display Name?
Routers reassign DHCP leases (`192.168.x.y`), and households often own multiple identically named devices (e.g., two `"Chromecast"` or `"Android TV"` boxes). `DiscoveryManager` keys every saved TV by:
1. `bt:<normalized-mac>` from the mDNS `bt=` TXT record (available before pairing), or
2. `cert:<sha256-prefix>` from the TV's TLS certificate fingerprint (migrated automatically on first pairing).
When a TV's IP changes, its saved name, TOFU certificate pin, Wake-on-LAN MAC, and widget binding migrate automatically without re-pairing.

### 1.5 Why `sendText()` + Tracked Cursor Instead of `sendImeEdit(0, 0, delta)`?
Stock Android TV Remote Service treats `RemoteImeBatchEdit` fields `(start, end)` as absolute cursor offsets. Sending `(0, 0, "abc")` repeatedly inserts each character at index `0`, causing text to appear **backwards** (`"cba"`) on stock Android TV devices. `AtvRemoteClient` tracks the live IME cursor offset from `RemoteImeShowRequest` / `RemoteImeBatchEdit` and appends via `sendText()` (updating local cursor position on text inserts and `KEYCODE_DEL` / `ENTER`), fixing backwards typing across all Android TV implementations.

### 1.6 Why an Isolated `Api34RemoteInputConnection` Subclass?
Android 14 (`API 34`) added `InputConnection.replaceText(...)`, used heavily by modern swipe keyboards. Declaring `replaceText` directly on a class instantiated on Android 5.0–13 (`minSdk 21`) can trigger ART class-verification warnings or `NoSuchMethodError` on older ROMs. Isolating it in a nested `Api34RemoteInputConnection` subclass that is only loaded inside `if (Build.VERSION.SDK_INT >= 34)` (and explicitly preserved by `proguard-rules.pro`) gives full Android 14–17 keyboard support while keeping `minSdk 21` rock-solid.

### 1.7 Why an Explicit Paste Button Instead of Auto-Reading Clipboard?
Since Android 10 (`API 29`), the OS silently blocks `ClipboardManager.getPrimaryClip()` calls made before the Activity window has full input focus (or when switching views). Reading the clipboard synchronously inside an explicit **Paste** button's `onClick` handler guarantees focus is held and avoids unsolicited "pasted from clipboard" privacy toasts on Android 12+.

### 1.8 Why Zero-Allocation Pre-Baked Haptics + 10-Step Perceptual Gain?
- Calling `VibrationEffect.startComposition().addPrimitive(...).compose()` and `VibrationAttributes.createForUsage(...)` inside 60–120 Hz swipe/fling loops allocates dozens of short-lived objects per second on the UI thread. `HapticHelper` pre-bakes every fixed composition and quantized swipe/fling/volume table once in `rebuildCache()` (at startup and when the strength slider changes), making runtime triggers **100% allocation-free**.
- Linear gain scaling clips high-amplitude LRA primitives (`0.85–0.96`) against `1.0` halfway across a slider. A perceptual lookup table (`0.22× .. 1.45×`, stop `7/10 = 1.00×`) gives fine quiet control on stops `1–6` while gently boosting micro-textures on stops `8–10`.
- Legacy ERM motors (no amplitude control) blur into an unpleasant buzz if pulsed faster than `~30 ms` or with gaps `< 42 ms` because the eccentric weight needs physical spin-up and spin-down time. Tier 1 enforces `30 ms` continuous throttling and `42–54 ms` air gaps.

### 1.9 Why Custom Analytic Springs & `GradientDrawable` Morphing (`UiDrawables`)?
Material 3 Expressive's signature feel comes from two things: **underdamped spring rebounds** (lively ~3.5–7% settle overshoot instead of dead decelerate curves) and **container corner morphing** (circles/pills squishing softly into squircles on press). Implementing the exact closed-form damped harmonic oscillator equation in ~20 lines of `UiDrawables.java` and animating `GradientDrawable.setCornerRadius()` / `setCornerRadii()` delivers authentic M3 Expressive motion with **0 KB** of external animation libraries.

### 1.10 Why an Auto-Idling Headless Dispatcher (`RemoteActionDispatcher`)?
Home Screen Widgets, Android Device Controls, Notification Media Controls, NFC `tenaya://` deep links, and Tasker broadcasts all need to fire TV commands when `MainActivity` is closed — without keeping a permanent foreground service draining battery. `RemoteActionDispatcher` holds a single shared `AtvRemoteClient` connection, dispatches queued commands immediately once connected (or triggers Wake-on-LAN if offline), and automatically closes the TLS socket after **25 seconds of inactivity**.

---

## 2. Package & Component Architecture

```mermaid
flowchart TD
    MA["MainActivity\n(M3 Expressive UI, Touchpad, Live KB, Voice, Dialogs)"]
    OS["Android OS Entry Points\nWidget 4x2 · Device Controls · QS Tile · Media Notif · NFC/Tasker"]

    subgraph protocol["tenaya.korg1ch.remote.protocol"]
        RAD["RemoteActionDispatcher\n(Auto-Idling Headless Command Engine)"]
        DM["DiscoveryManager\n(mDNS + API 34 IPv4 + Stable ID Registry)"]
        ARC["AtvRemoteClient\n(:6467 Pairing & :6466 mTLS Remote)"]
        ACM["AtvCertManager\n(RSA-2048 X.509, mTLS, SHA-256 PIN, TOFU)"]
        PC["ProtoCodec\n(Varint-Delimited Protobuf Wire Codec)"]
        WOL["WakeOnLan\n(VPN-Safe LAN UDP Magic Packet)"]
        VS["VoiceStreamer\n(8 kHz PCM AudioRecord -> msg 30-32)"]
    end

    subgraph haptic["tenaya.korg1ch.remote.haptic"]
        HH["HapticHelper\n(Zero-Alloc Pre-Baked 3-Tier LRA/AMP/ERM Engine)"]
    end

    subgraph ui["tenaya.korg1ch.remote.ui"]
        DT["DynamicTheme\n(Material You Auto/Light/Dark + Fallbacks)"]
        UD["UiDrawables\n(M3 Expressive Springs, Shape Morph & Transitions)"]
        TP["TouchpadView\n(Zero-Alloc 360° Inertial Pad & 8-Way D-Pad)"]
        KB["LiveRemoteEditText\n(InputConnection Bridge + Isolated API 34 Subclass)"]
        SL["M3SliderView\n(Spring-Gliding Morphing Discrete Slider)"]
        VI["VectorIcons\n(Procedural Canvas Vector Icons)"]
    end

    MA --> DM
    MA --> ARC
    MA --> RAD
    MA --> WOL
    MA --> VS
    MA --> HH
    MA --> DT
    MA --> UD
    MA --> TP
    MA --> KB
    MA --> SL
    MA --> VI

    OS --> RAD
    RAD --> DM
    RAD --> ARC
    RAD --> WOL
    ARC --> ACM
    ARC --> PC
    TP --> HH
    TP --> UD
    TP --> VI
    KB --> ARC
    KB --> HH
    SL --> HH
    SL --> UD
```

---

## 3. Android TV Remote Protocol v2 (`protocol/`)

### 3.1 Wire Framing (`ProtoCodec`)
Every packet over TLS (`:6467` and `:6466`) is prefixed with an unsigned base-128 **varint** byte length, followed by standard Protobuf binary fields (wire types `0` varint, `2` length-delimited). `ProtoCodec` implements a tiny self-contained `Writer` and `Reader` with zero external runtime.

### 3.2 Cryptography & TOFU Pinning (`AtvCertManager`)
- Generates a persistent **RSA-2048** keypair and self-signed **X.509 v3** DER certificate on first run (`filesDir/atvr_client.key` & `atvr_client.der`, `CN=tenaya-remote`).
- Builds a mutual-TLS (`mTLS`) `SSLContext` presenting the client certificate.
- Implements **TOFU (Trust On First Use)** keyed by stable device ID (with host fallback & seamless DHCP pin migration): pins the TV's SHA-256 certificate digest upon pairing and verifies it on every subsequent remote session.
- **PIN Secret Calculation:**
  ```text
  alpha = SHA-256(clientModulus || clientExponent || serverModulus || serverExponent || hexDecode(pin[2..6]))
  ```
  Verifies `alpha[0] == hexDecode(pin[0..2])` locally before transmitting the 32-byte digest.

### 3.3 Pairing & Remote Session Lifecycle (`AtvRemoteClient`)

```mermaid
sequenceDiagram
    participant Phone as Tenaya Remote (Phone)
    participant TV as Android TV (:6467 / :6466)

    Note over Phone,TV: Phase 1 — Discovery (mDNS _androidtvremote2._tcp)
    Phone->>TV: NsdManager discover & resolve (API 34+ IPv4 preference, bt= MAC)

    Note over Phone,TV: Phase 2 — Pairing (:6467 mTLS, first time only)
    Phone->>TV: PairingRequest (tenaya.korg1ch.remote, Tenaya Remote)
    TV-->>Phone: PairingRequestAck (status=200)
    Phone->>TV: PairingOption (INPUT, HEX len=6)
    TV-->>Phone: PairingOption (OUTPUT, HEX len=6)
    Phone->>TV: PairingConfiguration (INPUT, HEX len=6)
    TV-->>Phone: PairingConfigurationAck (displays 6-HEX PIN on TV)
    Phone->>TV: PairingSecret (32-byte SHA-256 alpha)
    TV-->>Phone: PairingSecretAck (status=200, SHA-256 cert pinned)

    Note over Phone,TV: Phase 3 — Remote Session (:6466 mTLS)
    TV-->>Phone: RemoteConfigure (TV feature mask code1)
    Phone->>TV: RemoteConfigure (code1 = tvMask & OUR_CAPS)
    TV-->>Phone: RemoteSetActive
    Phone->>TV: RemoteSetActive
    loop Active Session
        TV-->>Phone: RemotePingRequest (id) / RemoteStart (awake) / RemoteSetVolumeLevel
        Phone->>TV: RemotePingResponse (id)
        Phone->>TV: RemoteKeyInject (SHORT / START_LONG / END_LONG)
        Phone->>TV: RemoteImeBatchEdit (cursor-tracked UTF-8 text)
        Phone->>TV: RemoteAppLinkLaunchRequest (msg 90 URL)
        Phone->>TV: RemoteVoiceBegin / Payload / End (msg 30-32, 8 kHz PCM)
    end
```

### 3.4 OEM Hardening & Resilience
- **Feature-Mask Negotiation (`RemoteConfigure.code1`):** Intersects our supported capabilities with the TV's advertised mask (avoiding disconnects on older Android 9–11 TVs that reject unknown feature bits).
- **Anti-Loop Wake Reconnect:** When a waking TV drops the first TLS handshake with `EOFException` while waking its network stack, `AtvRemoteClient` retries `:6466` instead of falsely forcing a `:6467` PIN re-pair whenever a TOFU pin already exists.
- **Network Watcher:** `ConnectivityManager.NetworkCallback` restarts mDNS discovery and schedules exponential-backoff reconnects (`1.5s..6.0s`) on Wi-Fi switches or VPN toggles.
- **VPN-Bypassing Wake-on-LAN (`WakeOnLan`):** Enumerates active non-loopback IPv4 LAN `NetworkInterface` broadcast addresses (plus subnet-directed broadcast from the TV's last IP) and sends 3× IEEE 802.3 Magic Packets (`6×0xFF + 16×MAC`) to UDP `:9` and `:7`.

---

## 4. Material 3 Expressive Motion & Navigation Surface (`ui/`)

### 4.1 Spring Physics & Shape Morphing (`UiDrawables.java`)
- **`EMPHASIZED_DECEL`** (`PathInterpolator(0.05, 0.7, 0.1, 1.0)`) and **`EMPHASIZED_ACCEL`** (`PathInterpolator(0.3, 0.0, 0.8, 0.15)`) drive panel crossfades, bottom sheets, dropdown menus, and press-down transitions.
- **`SPRING_FAST`** (`ζ = 0.64, ω = 14.5`) and **`SPRING_EXPRESSIVE`** (`ζ = 0.56, ω = 13.5`) evaluate the normalized underdamped harmonic oscillator:
  $$f(t) = \frac{1 - e^{-\zeta \omega t}\left(\cos(\omega_d t) + \frac{\zeta}{\sqrt{1-\zeta^2}}\sin(\omega_d t)\right)}{f_{\text{end}}}$$
- **`attachExpressivePress()` & `animateSplitPress()`:** On `ACTION_DOWN`, buttons scale down with `EMPHASIZED_DECEL` while morphing `GradientDrawable` corner radii (circles/pills → squircles; split-pill inner seams `8dp → 18dp`). On release, both scale and corners rebound with `SPRING_FAST`. `isTouchInside()` cancels taps cleanly if the finger slides off the control.
- **`M3SliderView`:** Glides magnetically between discrete stops with `SPRING_FAST`, narrows its vertical pill thumb (`4dp → 2.5dp`) and stretches taller (`28dp → 33dp`) while expanding track thickness (`12dp → 14dp`) during drag.

### 4.2 360° Inertial Touchpad & 8-Way Analog D-Pad (`TouchpadView.java`)
- **Zero-Allocation `onDraw()`:** Text metrics (`FontMetrics`, `measureText`) and diagonal sector unit vectors are pre-computed once; zero heap allocations occur during 60–120 Hz frames.
- **360° Swipe Mode:** Independent X/Y accumulators (`STEP_DP = [68, 56, 46, 36, 26] dp`) allow natural diagonal traversal. Flings `> 1050 dp/s` drive an exponential-decay `postOnAnimation` tail (`0 / 2 / 4 / 6 / 9` ticks) preserving 2D diagonals when the minor axis is `≥ 35%` of the dominant axis.
- **Elastic Center Indicator & Visual Feedback:** Pulls radially up to `36 dp`, rebounds via `SPRING_EXPRESSIVE`, animates touch aura and dot color/scale smoothly, and emits an expanding accent pulse ring on Tap-to-OK, 2-finger Back, and Long-Press.
- **8-Way Analog D-Pad:** 8 `45°` sectors with alternating cardinal ticks on diagonals (`stickDiagPhase`), deflection-scaled repeat rate (`155 ms → 65 ms`), and smooth scale+fade transition when toggling modes.

---

## 5. Zero-Latency Live Keyboard (`ui/LiveRemoteEditText.java`)

1. Wraps `InputConnection` in `BaseRemoteInputConnection` (API 21–33) or isolated `Api34RemoteInputConnection` (API 34+ adding `replaceText`).
2. Tracks only the active IME `composing` buffer locally — nothing echoes on the phone screen.
3. On composing/commit deltas, computes longest common prefix, sends `prev.length() - prefix` × `KEYCODE_DEL`, and transmits the added UTF-8 delta through `client.sendText(...)`.
4. `getTextBeforeCursor(n, flags)` returns `" "` when `composing` is empty so soft keyboards keep Backspace enabled for erasing pre-existing text on the TV.

---

## 6. Zero-Allocation 3-Tier Tactile Engine (`haptic/HapticHelper.java`)

### 6.1 Runtime Hardware Probing & Pre-Baked Cache
At startup, `HapticHelper` probes `Vibrator` / `VibratorManager`, caches `VibrationAttributes.USAGE_TOUCH` (API 33+), selects one of three synthesis tiers, and pre-bakes all fixed `VibrationEffect` compositions plus 6-bucket swipe/fling tables and 9-step volume repeat tables:

| Tier | Detection Criteria | Synthesis Strategy | Continuous Rate Limit |
|---|---|---|---|
| **Tier 3 (`LRA_PRIM`)** | API 30+ and `areAllPrimitivesSupported()` for `TICK`/`CLICK`/`LOW_TICK` | Pre-baked multi-primitive `VibrationEffect.Composition` (`11–36 ms` spacing) | `14 ms` |
| **Tier 2 (`AMP_WAVE`)** | API 26+ and `hasAmplitudeControl() == true` | Pre-baked multi-stage `createWaveform(timings, amplitudes)` envelopes | `14 ms` |
| **Tier 1 (`ERM_LEGACY`)** | API 21–25 or motors without amplitude control | Minimum spin-up pulses (`10–16 ms`) + wide spin-down gaps (`42–54 ms`) | `30 ms` |

### 6.2 Perceptual 10-Step Gain Curve
```text
Stop:   1     2     3     4     5     6     7*    8     9     10
Gain: 0.22  0.34  0.46  0.58  0.72  0.86  1.00  1.14  1.28  1.45
```
*Default stop is `7 / 10` (`1.00×`). Changing the slider rebuilds the effect cache once.*

### 6.3 Acoustic / Mechanical Recipes (Tier 3 LRA)

| Method | Composition Recipe | Perceptual Role |
|---|---|---|
| `touchContact()` | `LOW_TICK (0.16)` | Whisper glass contact on touchpad (LRA only) |
| `buttonDown()` / `buttonRelease()` | `LOW_TICK (0.26)` / `TICK (0.24)` | Mechanical Make / Break pair |
| `longPressHint()` | `LOW_TICK (0.21)` at `135 ms` | Pre-threshold anticipation halfway to `280 ms` hold |
| `okForceClick()` | `THUD (0.46)` → `11ms` → `CLICK (0.90)` | Inward Z-axis dome collapse |
| `forceDeepPress()` | `QUICK_RISE (0.54)` → `12ms` → `THUD (0.96)` | Deep 2nd-layer tactile detent |
| `backStep()` | `QUICK_FALL (0.68)` or `TICK → 22ms → LOW_TICK` | Descending unwind |
| `homeAnchor()` | `THUD (0.70)` → `14ms` → `CLICK (0.76)` | Grounded center anchor |
| `menuOpen()` | `LOW_TICK (0.34)` → `16ms` → `TICK (0.60)` | Crisp light menu double-beat |
| `voiceAwake()` | `QUICK_RISE (0.66)` → `18ms` → `TICK (0.74)` | Rising listening chime |
| `volumeStep(up, r)` | `up`: `TICK (0.54 + 0.03r)` · `down`: `LOW_TICK (0.58 − 0.025r)` | Blind-distinguishable `+` vs `−` pitch |
| `volumeBoundary()` | `THUD (0.52)` | Cushioned physical wall-bump at TV volume `0` or `max` |
| `muteLatch()` | `CLICK (0.88)` → `16ms` → `THUD (0.60)` | Mechanical switch latch + dead stop |
| `toggleSwitch(on)` | `on`: `LOW_TICK → 14ms → TICK` · `off`: `TICK → 14ms → LOW_TICK` | Directional M3 switch feedback |
| `modeSwitch(dpad)` | `dpad`: `LOW_TICK → 18ms → CLICK` · `swipe`: `TICK → 20ms → LOW_TICK` | Tactile shift between D-pad and Swipe modes |
| `powerMenuCharge()` | `SLOW_RISE (0.70)` → `22ms` → `THUD (1.00)` | High-authority charge-up & ignition drop |
| `confirm()` | `LOW_TICK (0.38)` → `30ms` → `TICK (0.62)` → `36ms` → `CLICK (0.90)` | 3-beat harmonic lock-in chord |
| `reject()` | `THUD (0.58)` → `52ms` → `THUD (0.42)` | Soft rubbery double-bump error |

---

## 7. Headless Android OS Integrations

All non-Activity integrations share `RemoteActionDispatcher` (singleton, 25 s idle auto-disconnect):
- **`RemoteWidgetProvider` (`4×2` Widget):** Stores per-`appWidgetId` target device ID in `SharedPreferences`; tapping the TV name pill cycles saved devices directly on the Home Screen.
- **`TvControlsService` (`API 30+`):** Publishes `Power/Wake` (`ControlTemplate.ToggleTemplate`), `Play/Pause` (`StatelessTemplate`), and live-synced `Volume + Mute` (`ToggleRangeTemplate`) per saved TV.
- **`TvMediaNotification`:** Opt-in `MediaSession` + `Notification.MediaStyle` exposing 5 compact/expanded actions routed to `RemoteCommandReceiver`.
- **`RemoteTileService` (`API 24+`):** Quick Settings tile using API 34+ `startActivityAndCollapse(PendingIntent)` with legacy fallback.
- **`RemoteCommandActivity` & `RemoteCommandReceiver`:** Zero-UI `tenaya://cmd?...` deep links and `tenaya.korg1ch.remote.ACTION_CMD` broadcasts for NFC, QR, Tasker, MacroDroid, and ADB.

---

## 8. Deterministic Build & Shrink Pipeline (`build.sh` & `build.ps1`)

Both `build.sh` (Linux/macOS, F-Droid & GitHub Actions) and `build.ps1` (Windows) execute the exact same 5 reproducible stages:

1. **`aapt2 compile` + `aapt2 link --proguard` + `aapt2 optimize`** — compiles `res/`, generates `R.java` and manifest keep rules (`aapt_rules.pro`), then collapses resource names & shortens internal APK paths.
2. **`javac --release 8 -g:none`** — compiles all Java sources with debug line/variable tables stripped.
3. **`R8 --release --min-api 21`** (invoked directly from `$BUILD_TOOLS/lib/d8.jar` with `aapt_rules.pro` + `proguard-rules.pro`, graceful fallback to `d8 --release`) — tree-shakes dead code, strips `Log.v/d/i`, inlines helpers, repackages internal classes, and emits a single compact `classes.dex`.
4. **True `STORED` (`m=0`) DEX pack + `zipalign -p 4`** — injects `classes.dex` uncompressed via `jar ufM0` (Windows) or `zip -q -0` (Linux) and 4-byte aligns all uncompressed entries for direct ART mmap.
5. **`apksigner sign`** — signs `out/tenaya-remote.apk` (skipped with `--unsigned` in `build.sh` for F-Droid).
