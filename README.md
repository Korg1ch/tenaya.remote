# Tenaya Remote

<img src="docs/media/icon.svg" width="96" height="96" alt="Tenaya Remote" align="right" />

**English** · [Русский](README.ru.md)

Remote control for Android TV and Google TV over local Wi-Fi. Speaks the standard Android TV Remote v2 protocol (`_androidtvremote2._tcp`), so nothing needs to be installed on the TV and no Developer Options or Bluetooth permissions are required.

[![Release](https://img.shields.io/github/v/release/Korg1ch/tenaya.remote?style=flat-square&label=release&labelColor=1D1B20&color=73DC91)](https://github.com/Korg1ch/tenaya.remote/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/Korg1ch/tenaya.remote/build.yml?style=flat-square&label=build&labelColor=1D1B20)](https://github.com/Korg1ch/tenaya.remote/actions)
[![Android](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=flat-square&labelColor=1D1B20)](https://github.com/Korg1ch/tenaya.remote/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0-CCC2DC?style=flat-square&labelColor=1D1B20)](LICENSE)

<p align="center">
  <img src="docs/media/touchpad.png" width="23%" alt="Touchpad" />
  <img src="docs/media/keyboard.png" width="23%" alt="Live keyboard" />
  <img src="docs/media/gamepad.png" width="23%" alt="Gamepad mode" />
  <img src="docs/media/settings.png" width="23%" alt="Settings" />
</p>

## Download & Install

<a href="https://github.com/Korg1ch/tenaya.remote/releases/latest">
  <img src="https://img.shields.io/badge/Download_APK-GitHub_Releases-73DC91?style=for-the-badge&logo=github&logoColor=white&labelColor=1D1B20" alt="Download APK from GitHub Releases" height="36" />
</a>

New to GitHub?
1. Tap **Download APK** above, scroll down to **Assets**, and download `Tenaya-Remote-x.x.x.apk` (not `-unsigned.apk`).
2. Open the downloaded file on your phone and confirm installation.
3. Make sure your phone and TV are on the **same Wi-Fi**, open the app, pick your TV, and enter the 6-character code shown on the TV screen once.

> [!NOTE]
> The APK is universal (pure Java, no native `.so` libraries) — it runs on `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.

## What it focuses on

- **Real inertial touchpad control**: not a stiff grid of arrows — a fluid 360° glass-like swipe surface with flick inertia, adjustable sensitivity, elastic touch aura, and instant zero-lag OK hold delegation. Switch to an 8-way D-pad or a 6-finger digital gamepad whenever you want.
- **Ridiculously tiny & fast**: ~226 KB APK (smaller than a single phone photo), ~1.2 MB Java heap, ~350 ms cold start, **0 external dependencies**. No Gradle, no AndroidX, no Compose, no Protobuf runtime — just plain Java 8 directly on top of `android.jar`.
- **Procedural hardware haptics**: 3-tier vibration engine (3-phase LRA mechanical dome clicks, inertial click-wheel encoder modulation on fast swipes, tactile parking detent at fling end, and 5-step volume markers) running off the UI thread with a 10-step strength slider.
- **Zero-latency live keyboard & voice**: streams keystrokes to the TV as you type (Unicode, Cyrillic, swipe-typing, 1-tap clipboard paste), plus phone speech-to-text or native TV Assistant PCM voice streaming.
- **Deep Android integration & built-in updater**: 4×2 Material You home widget with per-widget TV switcher, Quick Settings tile, Android Device Controls (Power, Play/Pause, Volume slider), optional lock-screen media remote, Share-to-TV (URLs & text), `tenaya://` / Broadcast automation, and a daily GitHub Releases updater with cached APK installs.
- **Adaptive Material 3 Expressive & zero junk**: wallpaper dynamic colors (Auto / Light / Dark), M3 segmented settings with spring-morphed switches, two-pane layouts for tablets/foldables/landscape, TalkBack accessibility, zero accounts, zero ads, zero trackers.

## FAQ

<details>
<summary><b>Which TVs are supported?</b></summary>

Any Android TV or Google TV device running Android TV Remote Service v2 (most Sony, Xiaomi, TCL, Philips, Nvidia Shield, Chromecast with Google TV, and Android TV boxes), as well as compatible open-source ATVR v2 daemons. Proprietary non-Android platforms (LG webOS, Samsung Tizen, Roku, etc.) are not supported.
</details>

<details>
<summary><b>Can it turn on a completely powered-off TV?</b></summary>

From sleep/standby — yes, one tap on Power wakes the TV. If the TV is **fully powered off** and cuts power to its Wi-Fi/Ethernet chip without Wake-on-LAN / WoWLAN, no Wi-Fi remote (including the official Google TV app) can turn it on. For boxes that do support Wake-on-LAN, add the TV's LAN/Wi-Fi MAC address in *Add TV by IP*.
</details>

<details>
<summary><b>TV is not showing up in the list</b></summary>

Check that both devices are on the same Wi-Fi network and that router AP/client isolation is disabled. You can also add the TV manually by IP address (*Select device -> Add TV by IP*).
</details>

<details>
<summary><b>Why doesn't it ask for Bluetooth or Location?</b></summary>

Everything runs over local Wi-Fi (mDNS + mTLS TCP `:6466`/`:6467`). Microphone permission is requested only if you enable native TV PCM voice streaming; notification permission only if you enable the lock-screen mini-remote.
</details>

## Under the hood

| Subsystem | Implementation |
|---|---|
| **Stack & deps** | Pure Java 8 + `android.jar` (`minSdk 21`, `targetSdk 35`), **0 external libraries** |
| **Build pipeline** | `aapt2 optimize` -> `javac --release 8 -g:none` -> `R8 --release` -> `STORED (m=0)` `classes.dex` (direct ART mmap, minimal `vdex`) -> `zipalign` -> `apksigner` |
| **Protocol & security** | Pure Android TV Remote v2 (hand-written Protobuf wire codec, RSA-2048 X.509 mTLS, TOFU cert pinning, stable hardware ID across DHCP IP changes) |
| **UI & motion** | 100% procedural Canvas vector icons (0 raster assets), analytic underdamped springs, zero-allocation `TouchpadView.onDraw()` |
| **Haptics** | Pre-baked `VibrationEffect` cache dispatched on a dedicated `HandlerThread` with coalescing for continuous gestures |
| **Signing cert SHA-256** | `F8:34:5F:C4:47:63:EF:D2:B2:59:90:D5:B7:E8:08:CA:77:28:9B:19:C7:A9:5C:7B:6A:15:AE:79:AA:D1:86:D8` |

For the full engineering breakdown (what, why, and how every subsystem was built), see [ARCHITECTURE.md](ARCHITECTURE.md).

<details>
<summary><b>Controls & gestures</b></summary>

| Control / Gesture | TV Action |
|---|---|
| Touchpad tap / long-press | `OK` / hold `OK` (context menu, 150ms threshold) |
| Touchpad swipe / flick | 360° D-pad navigation with inertia tail |
| D-pad center press / hold | Direct `OK` down/up (native TV hold timing) |
| Menu / Back / Home | `KEYCODE_MENU` / `KEYCODE_BACK` / `KEYCODE_HOME` |
| Mic tap / hold | Voice input (`RU` / `Auto` / `EN` or TV PCM) / open live keyboard |
| Prev / Play-Pause / Next | Media transport (hold Prev/Next to rewind/fast-forward) |
| Vol- / Vol+ (and phone hardware keys) | Volume step with boundary thud at `0` / `max` |
| Power tap / hold | Sleep or wake (or WoL) / hold for TV power menu |

</details>

<details>
<summary><b>Automation (Tasker, MacroDroid, NFC, ADB)</b></summary>

Deep links (`tenaya://cmd?cmd=...`):
```text
tenaya://cmd?cmd=play_pause
tenaya://cmd?cmd=wake
tenaya://cmd?cmd=mute
tenaya://cmd?cmd=link&url=https://youtu.be/dQw4w9WgXcQ
tenaya://cmd?cmd=text&text=hello
```

Broadcast intent:
```bash
adb shell am broadcast -a tenaya.korg1ch.remote.ACTION_CMD \
  -n tenaya.korg1ch.remote/.RemoteCommandReceiver \
  --es cmd play_pause
```
Supported `cmd` values: `play_pause`, `play`, `pause`, `next`, `prev`, `rewind`, `ff`, `vol_up`, `vol_down`, `mute`, `power`, `wake`, `home`, `back`, `ok`, `up`, `down`, `left`, `right`, `menu`, `search`, `enter`, `text` (`--es text ...`), `link` (`--es url ...`), `key` (`--ei keycode ...`). Optional `--es device <id-or-ip>`.
</details>

<details>
<summary><b>Build from source & verify release</b></summary>

Requires JDK 11+ and Android SDK (`build-tools` with `aapt2`/`d8.jar`/`zipalign`/`apksigner` and `platforms/android-35`+).

```bash
# Linux / macOS (F-Droid & CI)
chmod +x ./build.sh
./build.sh                 # signed out/tenaya-remote.apk
./build.sh --unsigned      # aligned unsigned out/tenaya-remote-unsigned.apk
```

```powershell
# Windows
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

Verify a downloaded release:
```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs Tenaya-Remote-<version>.apk
```
</details>

---

Released under **GNU GPL v3.0 or later** ([LICENSE](LICENSE)). Free and open source — no ads, no trackers, and no donation prompts inside the app.

*Independent open-source project; not affiliated with Google LLC. Android and Android TV are trademarks of Google LLC.*
