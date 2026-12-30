# Agent notes: Iroha Wallet

Four wallets that share one design and one set of rules: `js/` (Electron + Vue),
`macos/` and `ios/` (SwiftUI, on the shared package `wallet-kit/`) and
`android/` (Compose).

- `js/AGENTS.md` holds the wallet contract. It binds every app: network identity,
  request signing, fee quotes, review before signing, finality, key custody.
- `iroha/` is a pinned, untracked Iroha checkout made by `scripts/setup-iroha.sh`
  from `IROHA_COMMIT`. Never edit it. To move the pin, change `IROHA_COMMIT`, run
  the setup scripts and rebuild the native bridges.
- `design/` is the source for colours, icons, crests, the dawn artwork, screens and
  native copy. Change the JSON, run `node design/generate.mjs`, and commit what it
  writes. Never edit generated files. Read `design/DESIGN.md` before any UI work.
- A feature or a look added to one app is added to all of them, or
  `design/features.json` says which app lacks it. A capability is `yes` only when it
  works through the live service and a test covers it.
- One recovery phrase gives the same account in every app. The shared vectors keep
  that true.
- Sample builds use made-up data, say so on screen, and do not contain the live
  service. Live builds never fall back to sample data.
- Native bridges made by `scripts/` are local Debug builds. Never ship them.
- Do not run anything that writes to a live network without explicit approval.
