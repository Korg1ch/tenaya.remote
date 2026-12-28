# Instructions for Coding Agents (`FOR_AGENTS.md`)

Read this file before modifying anything in this repository.

## Hard Invariants (Never Violate)

1. **Zero external dependencies:** Pure Java 8 (`--release 8`) against raw `android.jar` (`minSdk 21`, `targetSdk 35`). Do **not** add Gradle, Maven, AndroidX, Jetpack, Compose, Kotlin, Protobuf-lite, or any third-party JAR/AAR.
2. **Build pipeline:** Everything must build cleanly with `./build.sh`, `./build.sh --unsigned`, and `build.ps1` (`aapt2 compile/link/optimize` -> `javac --release 8 -g:none` -> `R8 --release` -> uncompressed `STORED (m=0)` `classes.dex` -> `zipalign -p 4` -> `apksigner`). Keep `build.sh` with LF line endings.
3. **Zero bloat / zero junk inside the APK:** No ads, no analytics, no telemetry, no accounts, no donation buttons or sponsor banners inside the app UI.
4. **Strict protocol scope (no transport bloat):** Pure Android TV Remote Protocol v2 (`_androidtvremote2._tcp`) over local Wi-Fi (mTLS + TOFU) only. Do **not** add Bluetooth HID, IR blaster support, ADB-over-Wi-Fi, proprietary TV companion servers, or other non-ATVR v2 transports. Focus strictly on refining and polishing the app itself.
5. **Haptics (`HapticHelper.java`):** Modifying haptics is allowed for verified fixes or improvements, **only** if tested and approved by the maintainer personally on real hardware before merge. Keep runtime hot paths zero-allocation and off the UI thread (`HandlerThread`).
6. **API-level safety (`minSdk 21`):** Guard all API 23+/26+/30+/31+/33+/34+ calls with `Build.VERSION.SDK_INT` checks. Keep API 34+ classes (like `Api34RemoteInputConnection`) isolated in subclasses and preserved in `proguard-rules.pro`.
7. **Branding & legal:** Never claim affiliation with Google or other TV/remote manufacturers. Do not reference third-party trademarked hardware products in code, comments, or UI.
8. **Code hygiene:**
   - English comments and identifiers in `src/`.
   - Localize every user-facing string in both `res/values/strings.xml` and `res/values-ru/strings.xml`.
   - Never commit keystores, passwords, debug dumps, or build outputs (`build/`, `out/`, `*.apk`).

## Verification Before Submitting

- Run `./build.sh` and `./build.sh --unsigned` (or `build.ps1` on Windows) and verify exit code `0` and minimal APK size.
- Verify no new permissions were added to `AndroidManifest.xml` without justification.
- Keep diffs focused: one bug fix or feature per PR, no unrelated reformatting.
