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
| [`design/`](design) | Colours, icons, artwork, screens and copy for all of them |

[FEATURES.md](FEATURES.md) shows what each app can do today.
[design/DESIGN.md](design/DESIGN.md) describes the look.

## Set up

Everything builds against one exact Iroha commit, named in `IROHA_COMMIT` and
checked out to `iroha/`, which git ignores.

```bash
scripts/setup-iroha.sh
```

If you already have an Iroha clone beside this repository, the script borrows its
objects instead of downloading them. The native apps sign and form addresses with
a Rust library from that checkout. Each one takes a long first build:

```bash
scripts/build-ios-simulator-bridge.sh
scripts/build-macos-bridge.py
scripts/build-android-bridge.sh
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

<!-- native-run -->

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
