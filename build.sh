#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Standalone Linux/macOS build script for Tenaya Remote (F-Droid & CI compatible).
# Usage:
#   ./build.sh                  # Builds & signs out/tenaya-remote.apk (debug or custom keystore)
#   ./build.sh --unsigned       # Builds aligned unsigned out/tenaya-remote-unsigned.apk (for F-Droid)
#
# Environment variables (optional):
#   ANDROID_HOME / ANDROID_SDK_ROOT  Path to Android SDK
#   KEYSTORE                         Path to signing keystore (default: ~/.android/debug.keystore)
#   KS_PASS                          Keystore password (default: pass:android)
#   KEY_PASS                         Key password (default: pass:android)
#   KEY_ALIAS                        Optional key alias

set -euo pipefail

UNSIGNED=0
for arg in "$@"; do
    case "$arg" in
        --unsigned) UNSIGNED=1 ;;
        -h|--help)
            sed -n '2,12p' "$0"
            exit 0
            ;;
        *)
            echo "Unknown argument: $arg" >&2
            exit 1
            ;;
    esac
done

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_ROOT" ]]; then
    for candidate in "$HOME/Android/Sdk" "/opt/android-sdk" "/usr/lib/android-sdk"; do
        if [[ -d "$candidate/build-tools" ]]; then
            SDK_ROOT="$candidate"
            break
        fi
    done
fi
if [[ -z "$SDK_ROOT" || ! -d "$SDK_ROOT/build-tools" ]]; then
    echo "Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2
    exit 1
fi

# Pick latest installed build-tools containing aapt2
BUILD_TOOLS="$(find "$SDK_ROOT/build-tools" -mindepth 1 -maxdepth 1 -type d | grep -E '/[0-9.]+$' | sort -V | while read -r d; do
    [[ -x "$d/aapt2" ]] && echo "$d"
done | tail -n 1)"
if [[ -z "$BUILD_TOOLS" ]]; then
    echo "No build-tools with aapt2 found in $SDK_ROOT/build-tools" >&2
    exit 1
fi

# Pick latest installed Android platform android.jar
PLATFORM_DIR="$(find "$SDK_ROOT/platforms" -mindepth 1 -maxdepth 1 -type d -name 'android-*' | grep -E '/android-[0-9]+$' | sort -V | while read -r d; do
    [[ -f "$d/android.jar" ]] && echo "$d"
done | tail -n 1)"
if [[ -z "$PLATFORM_DIR" ]]; then
    echo "No android.jar found in $SDK_ROOT/platforms" >&2
    exit 1
fi
PLATFORM_JAR="$PLATFORM_DIR/android.jar"
API_NUM="$(basename "$PLATFORM_DIR" | sed 's/^android-//')"
TARGET_SDK=$(( API_NUM > 35 ? 35 : API_NUM ))

BUILD="$ROOT/build"
OUT_DIR="$ROOT/out"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$OUT_DIR"

echo "SDK: $SDK_ROOT | BuildTools: $(basename "$BUILD_TOOLS") | Platform: $(basename "$PLATFORM_DIR")"

echo "[1/5] Compiling, linking, and optimizing resources with aapt2..."
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"
"$BUILD_TOOLS/aapt2" link \
    -o "$BUILD/linked.apk" \
    -I "$PLATFORM_JAR" \
    --manifest "$ROOT/AndroidManifest.xml" \
    --java "$BUILD/gen" \
    --proguard "$BUILD/aapt_rules.pro" \
    --min-sdk-version 21 \
    --target-sdk-version "$TARGET_SDK" \
    "$BUILD/res.zip"
"$BUILD_TOOLS/aapt2" optimize \
    --collapse-resource-names \
    --shorten-resource-paths \
    -o "$BUILD/unsigned.apk" \
    "$BUILD/linked.apk"

echo "[2/5] Compiling Java sources (release, stripped debug tables)..."
mapfile -t JAVA_FILES < <(find "$BUILD/gen" "$ROOT/src" -type f -name '*.java' | sort)
javac --release 8 -g:none -encoding UTF-8 -cp "$PLATFORM_JAR" -d "$BUILD/classes" "${JAVA_FILES[@]}"

echo "[3/5] Shrinking and optimizing bytecode to DEX with R8..."
mapfile -t CLASS_FILES < <(find "$BUILD/classes" -type f -name '*.class' | sort)
if [[ -f "$BUILD_TOOLS/lib/d8.jar" && -f "$ROOT/proguard-rules.pro" ]]; then
    java -cp "$BUILD_TOOLS/lib/d8.jar" com.android.tools.r8.R8 \
        --release \
        --min-api 21 \
        --lib "$PLATFORM_JAR" \
        --pg-conf "$BUILD/aapt_rules.pro" \
        --pg-conf "$ROOT/proguard-rules.pro" \
        --output "$BUILD/dex" \
        "${CLASS_FILES[@]}"
else
    "$BUILD_TOOLS/d8" --release --min-api 21 --lib "$PLATFORM_JAR" --output "$BUILD/dex" "${CLASS_FILES[@]}"
fi

echo "[4/5] Packing uncompressed (STORED) classes.dex and aligning APK..."
cp "$BUILD/unsigned.apk" "$BUILD/withdex.apk"
(cd "$BUILD/dex" && zip -q -0 "$BUILD/withdex.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD/withdex.apk" "$BUILD/aligned.apk"

if [[ "$UNSIGNED" -eq 1 ]]; then
    OUT_APK="$OUT_DIR/tenaya-remote-unsigned.apk"
    cp "$BUILD/aligned.apk" "$OUT_APK"
    echo "[5/5] Skipping signing (--unsigned mode)."
    ls -lh "$OUT_APK"
    exit 0
fi

KEYSTORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
KS_PASS="${KS_PASS:-pass:android}"
KEY_PASS="${KEY_PASS:-pass:android}"
KEY_ALIAS="${KEY_ALIAS:-}"

if [[ ! -f "$KEYSTORE" ]]; then
    if [[ "$KEYSTORE" == "$HOME/.android/debug.keystore" ]]; then
        mkdir -p "$(dirname "$KEYSTORE")"
        echo "[0/5] Generating debug.keystore..."
        keytool -genkeypair -v \
            -keystore "$KEYSTORE" \
            -storepass android \
            -alias androiddebugkey \
            -keypass android \
            -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Android Debug,O=Android,C=US"
    else
        echo "Keystore not found: $KEYSTORE" >&2
        exit 1
    fi
fi

echo "[5/5] Signing tenaya-remote.apk..."
OUT_APK="$OUT_DIR/tenaya-remote.apk"
SIGN_ARGS=(
    sign
    --ks "$KEYSTORE"
    --ks-pass "$KS_PASS"
    --key-pass "$KEY_PASS"
    --v4-signing-enabled false
    --out "$OUT_APK"
)
if [[ -n "$KEY_ALIAS" ]]; then
    SIGN_ARGS+=(--ks-key-alias "$KEY_ALIAS")
fi
SIGN_ARGS+=("$BUILD/aligned.apk")

"$BUILD_TOOLS/apksigner" "${SIGN_ARGS[@]}"
ls -lh "$OUT_APK"
