# Iroha Wallet

One wallet for the SORA Nexus networks, on four platforms, with one look and one
set of features.

| Folder | App |
| --- | --- |
| [`js/`](js) | Desktop wallet for macOS, Windows and Linux: Electron and Vue |
| [`macos/`](macos) | Native Mac app: SwiftUI |
| [`ios/`](ios) | Native iPhone and iPad app: SwiftUI |
| [`android/`](android) | Native Android app: Kotlin and Jetpack Compose |
| [`wallet-kit/`](wallet-kit) | Swift package that the Mac and iOS apps share |
| [`wallet-codec/`](wallet-codec) | Rust library that writes and reads instructions for the native apps |
| [`kaigi-media/`](kaigi-media) | Page that carries a call's sound and picture in the native apps |
| [`design/`](design) | Colours, icons, artwork, screens and copy for all of them |

[FEATURES.md](FEATURES.md) shows what each app can do today, and why anything is
missing.
[design/DESIGN.md](design/DESIGN.md) describes the look.

## Set up

Everything builds against one exact Iroha commit, named in `IROHA_COMMIT` and
checked out to `iroha/`, which git ignores.

```bash
scripts/setup-iroha.sh
```

If you already have an Iroha clone beside this repository, the script borrows its
objects instead of downloading them. The native apps sign, form addresses and
encode instructions with Rust libraries from that checkout. Build the ones you
need; the first build of each is long:

```bash
scripts/build-ios-simulator-bridge.sh
scripts/build-macos-bridge.py
scripts/build-android-bridge.sh
scripts/build-wallet-codec.sh macos ios-simulator android
```

These are Debug builds for your own machine. A release needs the bridges that the
Iroha project's own release tooling makes.

## Run

Desktop:

```bash
scripts/setup-js.sh
cd js && npm run dev
```

`npm run preview:ui` in `js/` shows the same interface in a browser with made-up
data, with no native build.

macOS and iOS need Xcode 27 and [XcodeGen](https://github.com/yonaskolb/XcodeGen).
Write the project in `macos/` or `ios/`, open it, and run the scheme you want:

```bash
cd ios && WITH_SDK=true xcodegen && open IrohaWallet.xcodeproj
```

These local builds have limits that only a publisher can lift:

- The bridge built here runs in the iOS simulator. An iPhone needs all Apple
  slices from `iroha/scripts/build_norito_local_integration.py`, which asks for the
  signer authority and public key of whoever publishes the app, and
  `scripts/build-wallet-codec.sh ios`.
- The Mac app is signed for this Mac only, so the Keychain refuses it and it cannot
  keep a wallet. Choose your team for the `IrohaWallet` target to lift that.
- No store release has been prepared: privacy manifests, the export compliance
  answer and release signing are open.

Android needs JDK 21 and the Android SDK:

```bash
cd android && ./gradlew installSdkDebug
```

TAIRA accepts only TLS 1.3 with the X25519MLKEM768 key exchange, and refuses every
other connection. MINAMOTO offers it too, but does not insist on it. This decides
which systems can use TAIRA:

- **Android**: the system's own TLS library in Android 15 does not offer it, so the
  app brings [Conscrypt](https://conscrypt.org) for its own requests and relay
  sockets (`WalletHttp.kt`). The system still decides which certificates to trust.
  Before raising the Conscrypt version, run `TlsTest` on a device: it proves the
  key exchange against both networks.
- **iPhone, iPad and Mac**: the apps use the system's networking. iOS 18 cannot
  reach TAIRA; iOS 27 and macOS 27 can. The apps still install on iOS 17 and
  macOS 14, where only MINAMOTO can be reached.
- **Desktop**: Electron brings its own TLS library, and it offers the key exchange.

A phone or Mac that cannot make the connection says so, instead of blaming the
internet connection.

MINAMOTO proves its identity to every app, but on December 31, 2026 its nodes still
refused the account IDs of the pinned Iroha release (`400`, `ERR_INVALID_NORM_VERSION`).
Until they are updated, every app shows a refused request there instead of a balance
and activity.

Known limits of the native apps:

- Every action is tested against made-up answers of a Torii server. No native app has
  sent a transaction to a live network yet.
- Calls have run between two sides on one Mac, in one iOS simulator and on one Android
  emulator, with a made-up camera and microphone. They have never run between two real
  devices.
- Reading a QR code from a picture is tested. Reading one with a camera is not: neither
  a simulator nor an emulator has a real one.

Each native app also comes as a sample: the same screens with made-up data, no
Iroha SDK and no native build. Run plain `xcodegen` and the sample scheme, or
`./gradlew installSampleDebug`.

## Change the look

Edit the JSON in `design/`, then write the code for every app:

```bash
node design/generate.mjs
```

`node design/generate.mjs --check` fails if any app is out of step.

## History

`js/` carries the full history of the original Electron wallet,
`iroha-demo-javascript`. Its release workflow is kept in `js/.github`, where GitHub
does not run it: it expects the old repository's layout, tags and secrets.
