#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PROJ="$ROOT/wireless-aa"
BUILD="${WIRELESS_AA_BUILD_DIR:-$PROJ/build}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
AA_APK="${AA_APK:-$ROOT/deps/AndroidAuto.apk}"
AA_SO="${AA_SO:-$ROOT/deps/libautoreceiver_jni.so}"
if [[ ! -f "$AA_APK" ]]; then
  AA_APK="$ROOT/backups/aa_inspect_20261129_144114/AndroidAuto.apk"
fi
if [[ ! -f "$AA_SO" ]]; then
  AA_SO="$ROOT/backups/system_dump_20261129/system/app/AndroidAuto/lib/arm64/libautoreceiver_jni.so"
fi

for f in "$AA_APK" "$AA_SO"; do
  if [[ ! -f "$f" ]]; then
    echo "Missing stock extraction: $f" >&2
    echo "Set AA_APK (stock AndroidAuto.apk) and AA_SO (libautoreceiver_jni.so from it)." >&2
    exit 1
  fi
done

if [[ -n "${WIRELESS_AA_BUILD_DIR:-}" ]]; then
  if [[ ! -d "$BUILD" ]] || [[ -n "$(find "$BUILD" -mindepth 1 -maxdepth 1 -print -quit)" ]]; then
    echo "WIRELESS_AA_BUILD_DIR must be an existing empty directory." >&2
    exit 1
  fi
else
  rm -rf "$BUILD"
fi
mkdir -p "$BUILD/stubs" "$BUILD/classes" "$BUILD/gen" "$BUILD/apk/lib/arm64-v8a"

rm -f "$PROJ/stubs/com/google/android/projection/protocol/SinksAndSources.java"

cd "$PROJ"

echo "[1/6] Compiling compile-only projection stubs..."
find stubs -name '*.java' -print0 | xargs -0 javac -source 8 -target 8 -cp "$ANDROID_JAR" -d "$BUILD/stubs"

echo "[2/6] Compiling resources & generating R..."
"$BT/aapt2" compile --dir "$PROJ/res" -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/unaligned.apk" \
  --manifest "$PROJ/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  -I "$ANDROID_JAR" \
  --java "$BUILD/gen" \
  --min-sdk-version 28 --target-sdk-version 28

echo "[3/6] Compiling wireless-aa Java sources..."
find src -name '*.java' -print0 | xargs -0 javac -source 8 -target 8 -cp "$ANDROID_JAR:$BUILD/stubs:$BUILD/gen" -d "$BUILD/classes"

echo "[4/6] Dexing app classes -> classes2.dex..."
jar cf "$BUILD/stubs.jar" -C "$BUILD/stubs" .
find "$BUILD/classes" -name '*.class' -print0 | xargs -0 "$BT/d8" --min-api 28 --lib "$ANDROID_JAR" --classpath "$BUILD/stubs.jar" --output "$BUILD"
mv "$BUILD/classes.dex" "$BUILD/apk/classes2.dex"

echo "[5/6] Extracting Google GAL classes.dex & libautoreceiver_jni.so..."
unzip -p "$AA_APK" classes.dex > "$BUILD/apk/classes.dex"
cp "$AA_SO" "$BUILD/apk/lib/arm64-v8a/libautoreceiver_jni.so"

(cd "$BUILD/apk" && zip -r -0 "$BUILD/unaligned.apk" classes.dex classes2.dex lib/)

"$BT/zipalign" -f -p 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

KEYSTORE="$PROJ/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi

echo "[6/6] Signing & verifying APK..."
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$BUILD/wireless-aa.apk" "$BUILD/aligned.apk"
"$BT/apksigner" verify --print-certs "$BUILD/wireless-aa.apk"
ls -lh "$BUILD/wireless-aa.apk"
