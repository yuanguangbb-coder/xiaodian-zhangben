#!/usr/bin/env bash
# 小店账本 Android 版手动构建（不用 Gradle，无第三方依赖）
#
# 需要的环境变量（不设则用 ~/workspace/tools 下的默认位置）：
#   JAVA_HOME    Temurin JDK 17
#   ANDROID_SDK  含 platforms/android-34 与 build-tools/34.0.0
#   ANDROID_NDK  NDK r26+
#   CARGO        cargo 路径（默认 ~/.cargo/bin/cargo）
# 用法：./build.sh [输出APK路径]
set -euo pipefail

cd "$(dirname "$0")"
ROOT="$(pwd)"
OUT_APK="${1:-$ROOT/build/xiaodian-zhangben-rust.apk}"

JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
ANDROID_SDK="${ANDROID_SDK:-$HOME/workspace/tools/android-sdk}"
ANDROID_NDK="${ANDROID_NDK:-$HOME/workspace/tools/android-ndk-r26d}"
CARGO="${CARGO:-$HOME/.cargo/bin/cargo}"
RUSTUP="${RUSTUP:-$HOME/.cargo/bin/rustup}"

ANDROID_JAR="$ANDROID_SDK/platforms/android-34/android.jar"
BUILD_TOOLS="$ANDROID_SDK/build-tools/34.0.0"
NDK_BIN="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
TARGET="aarch64-linux-android"
API=24

for p in "$JAVA_HOME/bin/javac" "$ANDROID_JAR" "$BUILD_TOOLS/aapt2" "$BUILD_TOOLS/d8" \
         "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" "$NDK_BIN/clang" "$CARGO"; do
    if [ ! -e "$p" ]; then
        echo "缺少工具: $p" >&2
        exit 1
    fi
done

export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

BUILD="$ROOT/build"
rm -rf "$BUILD/classes" "$BUILD/dex" "$BUILD/apk-staging"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/apk-staging/lib/arm64-v8a" "$(dirname "$OUT_APK")"

echo "== 1/6 Rust 核心 -> arm64 静态库 =="
"$RUSTUP" target add "$TARGET" >/dev/null 2>&1 || true
# 用 NDK clang 作链接器/归档器
export "CC_${TARGET//-/_}"="$NDK_BIN/clang"
export "AR_${TARGET//-/_}"="$NDK_BIN/llvm-ar"
export "CARGO_TARGET_$(echo "$TARGET" | tr 'a-z-' 'A-Z_')_LINKER"="$NDK_BIN/clang"
( cd rust-core && "$CARGO" build --release --target "$TARGET" )
CORE_A="rust-core/target/$TARGET/release/libxiaodian_ledger_core.a"
test -f "$CORE_A"

echo "== 2/6 JNI 桥 + Rust 核心 -> libxiaodian_ledger.so =="
"$NDK_BIN/clang" --target="aarch64-linux-android$API" -O2 -fPIC -shared \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    app/src/main/cpp/jni_bridge.c "$CORE_A" \
    -o "$BUILD/apk-staging/lib/arm64-v8a/libxiaodian_ledger.so" \
    -ldl -lm -llog
"$NDK_BIN/llvm-strip" "$BUILD/apk-staging/lib/arm64-v8a/libxiaodian_ledger.so" || true

echo "== 3/6 Java 界面 -> classes =="
find app/src/main/java -name '*.java' > "$BUILD/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 \
    -cp "$ANDROID_JAR" \
    -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== 4/6 classes -> dex =="
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api "$API" \
    --output "$BUILD/dex" $(find "$BUILD/classes" -name '*.class')
cp "$BUILD/dex/classes.dex" "$BUILD/apk-staging/classes.dex"

echo "== 5/6 打包 APK =="
"$BUILD_TOOLS/aapt2" link \
    -I "$ANDROID_JAR" \
    --manifest app/src/main/AndroidManifest.xml \
    --min-sdk-version "$API" --target-sdk-version 34 \
    --version-code 2 --version-name 1.1.0 \
    -o "$BUILD/unsigned.apk"
( cd "$BUILD/apk-staging" && zip -qr "$BUILD/unsigned.apk" classes.dex lib )
"$BUILD_TOOLS/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

echo "== 6/6 debug 签名 =="
KEYSTORE="$BUILD/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" \
        -storepass android -keypass android -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" \
    --ks-pass pass:android --key-pass pass:android \
    --out "$OUT_APK" "$BUILD/aligned.apk"
"$BUILD_TOOLS/apksigner" verify "$OUT_APK"

echo "完成: $OUT_APK"
ls -lh "$OUT_APK"
unzip -l "$OUT_APK"
