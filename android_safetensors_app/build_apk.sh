#!/usr/bin/env bash
# 零 Gradle、3 秒原生編譯並簽章 MicroAdd-SafeTensors.apk（使用 Android SDK build-tools + JDK）
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$APP_DIR/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BUILD_TOOLS="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export PATH="$JAVA_HOME/bin:$BUILD_TOOLS:$PATH"

BUILD_DIR="$APP_DIR/build"
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/assets"

# 1. 內建 100% 精準的 micro_add_57k.safetensors 到 assets/
cp "$REPO_ROOT/weights/micro_add_57k.safetensors" "$BUILD_DIR/assets/micro_add_57k.safetensors"

# 2. 編譯 Java 原始碼
javac --release 11 -cp "$ANDROID_JAR" -d "$BUILD_DIR/classes" \
  "$APP_DIR/src/com/minicom/microadd/SafeTensorsLoader.java" \
  "$APP_DIR/src/com/minicom/microadd/MicroAddEngine.java" \
  "$APP_DIR/src/com/minicom/microadd/MainActivity.java"

# 3. 轉為 Dalvik DEX
d8 --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD_DIR/dex" \
  "$BUILD_DIR/classes/com/minicom/microadd/"*.class

# 4. 用 aapt2 打包 Manifest + assets
aapt2 link \
  -o "$BUILD_DIR/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  -A "$BUILD_DIR/assets"

# 5. 將 classes.dex 塞入 APK 並 zipalign
(cd "$BUILD_DIR/dex" && zip -q "$BUILD_DIR/unsigned.apk" classes.dex)
zipalign -f -p 4 "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/aligned.apk"

# 6. 使用固定本機 debug keystore（之後重編可直接覆蓋安裝）並以 apksigner 簽章
KEYSTORE="$HOME/.android/microadd_debug.keystore"
mkdir -p "$HOME/.android"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android -alias androiddebugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MicroAdd,O=MiniCom,C=TW" >/dev/null 2>&1
fi

OUT_APK="${1:-$APP_DIR/MicroAdd-SafeTensors.apk}"
mkdir -p "$(dirname "$OUT_APK")"
apksigner sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT_APK" "$BUILD_DIR/aligned.apk"
apksigner verify "$OUT_APK"

echo "[OK] APK 編譯與簽章完成：$OUT_APK ($(ls -lh "$OUT_APK" | awk '{print $5}'))"
