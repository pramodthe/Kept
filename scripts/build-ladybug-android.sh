#!/usr/bin/env bash
# Builds the LadybugDB (Kùzu successor, MIT) graph engine + its JNI bindings for Android arm64 and
# copies the result into app/src/main/jniLibs/arm64-v8a/. Kept's context graph runs on this engine.
#
# Requirements: Android NDK r30 (sdkmanager "ndk;30.0.16248370"), CMake ≥ 3.22, Ninja, JDK 21, git.
# Usage: scripts/build-ladybug-android.sh [work_dir]
set -euo pipefail

LBUG_VERSION="v0.22.3"
NDK="${ANDROID_NDK:-$HOME/Library/Android/sdk/ndk/30.0.16248370}"
API=31
ABI=arm64-v8a
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${1:-$ROOT/build/ladybug}"
JAVA_SRC="$ROOT/app/src/main/java/com/ladybugdb"
OUT="$ROOT/app/src/main/jniLibs/$ABI"

mkdir -p "$WORK"
if [ ! -d "$WORK/src" ]; then
  git clone --depth 1 --branch "$LBUG_VERSION" https://github.com/LadybugDB/ladybug.git "$WORK/src"
  git -C "$WORK/src" submodule update --init --depth 1 tools/java_api
  # Patch: (1) no OpenSSL — only used to download extensions over HTTPS, and Kept never loads extensions from the
  # network; (2) bundle the static archive with llvm-ar instead of Apple libtool when cross-compiling on macOS.
  git -C "$WORK/src" apply "$ROOT/third_party/ladybug/android.patch"
fi

# 1. Engine as a static library.
cmake -S "$WORK/src" -B "$WORK/build-android" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=$ABI -DANDROID_PLATFORM=android-$API \
  -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHELL=FALSE -DBUILD_TESTS=FALSE -DBUILD_SINGLE_FILE_HEADER=FALSE -DBUILD_SHARED_LBUG=FALSE -DBUILD_STATIC_LBUG=TRUE \
  -DAUTO_UPDATE_GRAMMAR=FALSE -DBUILD_JAVA=FALSE -DBUILD_EXTENSIONS="" -DPREFER_SYSTEM_DEPS=FALSE
cmake --build "$WORK/build-android" --target lbug -j "$(getconf _NPROCESSORS_ONLN)"

# 2. JNI header from the vendored Java API (Arrow-free copy in the app).
mkdir -p "$WORK/jni-gen/include" "$WORK/jni-gen/classes"
javac -h "$WORK/jni-gen/include" -d "$WORK/jni-gen/classes" "$JAVA_SRC"/*.java

# 3. JNI shared library, linked against the static engine.
TC="$NDK/toolchains/llvm/prebuilt/$(ls "$NDK/toolchains/llvm/prebuilt" | head -1)"
LBUG_A="$(find "$WORK/build-android" -name 'liblbug.a' | head -1)"
mkdir -p "$OUT"
"$TC/bin/clang++" --target=aarch64-linux-android$API -std=c++20 -O2 -fPIC -shared \
  -I"$WORK/jni-gen/include" -I"$WORK/src/src/include" \
  "$WORK/src/tools/java_api/src/jni/lbug_java.cpp" \
  -Wl,--whole-archive "$LBUG_A" -Wl,--no-whole-archive -Wl,--gc-sections \
  -Wl,-z,max-page-size=16384 -llog -ldl -latomic -static-libstdc++ \
  -o "$OUT/liblbug_java_native.so"
"$TC/bin/llvm-strip" --strip-unneeded "$OUT/liblbug_java_native.so"
ls -lh "$OUT"
