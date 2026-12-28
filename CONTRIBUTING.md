# Contributing to Tenaya Remote

Thanks for considering a contribution. This project is intentionally small, dependency-free, and strict about code quality.

## Before Opening a PR

1. **Respect the zero-dependency rule:** Plain Java 8 + raw Android SDK (`android.jar`) only. PRs introducing Gradle, AndroidX, Compose, Kotlin, or third-party libraries will be closed.
2. **One change per PR:** Keep pull requests focused on a single bug fix or feature. Do not mix formatting sweeps with logic changes.
3. **No unreviewed drive-by dumps:** Explain *what* the problem is, *why* your approach is the right fix, and *how* you tested it on a real device.
4. **Build must pass cleanly:** Verify both `./build.sh` and `./build.sh --unsigned` (or `build.ps1` on Windows) with zero errors and no broken R8 shrinking rules.
5. **Strict protocol scope:** Pure Android TV Remote Protocol v2 over local Wi-Fi only. Do not propose or implement Bluetooth HID, IR blaster, ADB-over-Wi-Fi, or custom TV-side companion transports — keep PRs focused on polishing the remote itself.
6. **Localization & accessibility:** Add new strings to both `res/values/strings.xml` and `res/values-ru/strings.xml`, and include `contentDescription` / clickable semantics on interactive views.
7. **Haptics:** Haptic changes are welcome if they fix a real issue or measurably improve feel, but any recipe or timing change requires hands-on verification by the maintainer on real hardware.
8. **License:** All contributions are licensed under **GNU GPL v3.0 or later** (`GPL-3.0-or-later`). Include the SPDX header on new source files.

If you are using an AI coding agent, make sure it reads [FOR_AGENTS.md](FOR_AGENTS.md) first.
