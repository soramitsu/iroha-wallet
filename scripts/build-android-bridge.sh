#!/bin/bash
# Builds the Debug native bridge the Kotlin SDK loads, for arm64 devices and
# Apple Silicon emulators, into the Android app's untracked jniLibs.
# Release packages need all three ABIs from the SDK's own client-android build.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/bridge-environment.sh
root="$PWD"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$sdk/ndk/30.0.16248370}"
[[ -d "$ANDROID_NDK_HOME" ]] || { echo "error: install Android NDK 30.0.16248370." >&2; exit 1; }
out="$root/android/app/src/sdk/jniLibs"
mkdir -p "$out"
cd iroha
export CARGO_TARGET_DIR="$PWD/target/iroha-wallet-android"
export CARGO_INCREMENTAL=0 CARGO_PROFILE_DEV_DEBUG=0 NORITO_SKIP_BINDINGS_SYNC=1
export IROHA_GIT_COMMIT_HASH="$(git rev-parse HEAD)"
export VERGEN_GIT_SHA="$IROHA_GIT_COMMIT_HASH" CONNECT_NORITO_SOURCE_REVISION="$IROHA_GIT_COMMIT_HASH"
nice -n 15 cargo ndk --target arm64-v8a --platform 26 build \
    --locked --offline --jobs "$CARGO_BUILD_JOBS" -p connect_norito_bridge --lib \
    --no-default-features --features privacy-production-enabled
library="$CARGO_TARGET_DIR/aarch64-linux-android/debug/libconnect_norito_bridge.so"
mkdir -p "$out/arm64-v8a"
"$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded \
    -o "$out/arm64-v8a/libconnect_norito_bridge.so" "$library"
echo "wrote $out/arm64-v8a/libconnect_norito_bridge.so"
