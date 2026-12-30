#!/bin/bash
# Builds the instruction codec that the native apps share with the desktop wallet.
#   scripts/build-wallet-codec.sh macos|ios-simulator|ios|android ...
# Apple slices go into wallet-codec/target/IrohaWalletCodec.xcframework, which
# wallet-codec/Package.swift offers to Swift. Android gets a .so in jniLibs.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/bridge-environment.sh
root="$PWD"
codec="$root/wallet-codec"
frameworks="$codec/target/frameworks"
export CARGO_INCREMENTAL=0 MACOSX_DEPLOYMENT_TARGET=14.0 IPHONEOS_DEPLOYMENT_TARGET=17.0
[[ $# -gt 0 ]] || { echo "usage: $0 macos|ios-simulator|ios|android ..." >&2; exit 2; }

compile() { # target
  (cd "$codec" && cargo build --locked --offline --jobs "$CARGO_BUILD_JOBS" --lib --target "$1")
}

framework() { # folder, Cargo target, platform name, minimum system
  local out="$frameworks/$1/IrohaWalletCodec.framework" contents resources id
  # Only this script writes here.
  rm -rf "$out"
  if [[ $1 == macos ]]; then
    contents="$out/Versions/A" resources="$out/Versions/A/Resources"
    id="@rpath/IrohaWalletCodec.framework/Versions/A/IrohaWalletCodec"
  else
    contents="$out" resources="$out" id="@rpath/IrohaWalletCodec.framework/IrohaWalletCodec"
  fi
  mkdir -p "$contents/Headers" "$contents/Modules" "$resources"
  cp "$codec/target/$2/debug/libiroha_wallet_codec.dylib" "$contents/IrohaWalletCodec"
  install_name_tool -id "$id" "$contents/IrohaWalletCodec"
  cp "$codec/include/IrohaWalletCodec.h" "$contents/Headers/"
  cp "$codec/include/module.modulemap" "$contents/Modules/"
  cat > "$resources/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleDevelopmentRegion</key><string>en</string>
<key>CFBundleExecutable</key><string>IrohaWalletCodec</string>
<key>CFBundleIdentifier</key><string>jp.co.soramitsu.irohawallet.codec</string>
<key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
<key>CFBundleName</key><string>IrohaWalletCodec</string>
<key>CFBundlePackageType</key><string>FMWK</string>
<key>CFBundleShortVersionString</key><string>0.1.0</string>
<key>CFBundleSupportedPlatforms</key><array><string>$3</string></array>
<key>CFBundleVersion</key><string>1</string>
<key>$([[ $1 == macos ]] && echo LSMinimumSystemVersion || echo MinimumOSVersion)</key><string>$4</string>
</dict></plist>
PLIST
  if [[ $1 == macos ]]; then
    ln -s A "$out/Versions/Current"
    for item in Headers Modules Resources IrohaWalletCodec; do ln -s "Versions/Current/$item" "$out/$item"; done
  fi
  codesign --force --sign - "$out"
}

apple=false
for platform in "$@"; do
  case "$platform" in
    macos) compile aarch64-apple-darwin; framework macos aarch64-apple-darwin MacOSX 14.0; apple=true ;;
    ios-simulator) compile aarch64-apple-ios-sim
      framework ios-simulator aarch64-apple-ios-sim iPhoneSimulator 17.0; apple=true ;;
    ios) compile aarch64-apple-ios; framework ios aarch64-apple-ios iPhoneOS 17.0; apple=true ;;
    android)
      sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
      export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$sdk/ndk/30.0.16248370}"
      out="$root/android/app/src/sdk/jniLibs/arm64-v8a"
      (cd "$codec" && cargo ndk --target arm64-v8a --platform 26 build \
        --locked --offline --jobs "$CARGO_BUILD_JOBS" --lib)
      mkdir -p "$out"
      "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded \
        -o "$out/libiroha_wallet_codec.so" \
        "$codec/target/aarch64-linux-android/debug/libiroha_wallet_codec.so"
      echo "wrote $out/libiroha_wallet_codec.so" ;;
    *) echo "unknown platform: $platform" >&2; exit 2 ;;
  esac
done

if $apple; then
  slices=()
  for slice in "$frameworks"/*/IrohaWalletCodec.framework; do slices+=(-framework "$slice"); done
  rm -rf "$codec/target/IrohaWalletCodec.xcframework"
  xcodebuild -create-xcframework "${slices[@]}" -output "$codec/target/IrohaWalletCodec.xcframework"
fi
