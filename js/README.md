# Iroha Desktop Wallet

Electron + Vue 3 wallet for the current Iroha API in the sibling `../iroha`
checkout. This is a first-release codebase: current Torii, Norito, and
`@iroha/iroha-js` contracts are the only supported contracts. Historical route
adapters, transaction encodings, proof formats, and migration paths are not
shipped. The one exception is saved Minamoto accounts whose IDs predate key
commitments: the wallet moves them to their current IDs when it starts.

## Requirements

- Node.js 24 or newer
- the current Iroha checkout at `../iroha`
- Rust and the native build prerequisites required by
  `../iroha/javascript/iroha_js`

The SDK dependency is intentionally direct:

```text
@iroha/iroha-js -> ../iroha/javascript/iroha_js
```

Prepare the sibling SDK with its own `npm ci` and `npm run build:dist` before installing the wallet. Run `npm run prepare:sdk` here to verify that the SDK distribution matches its source and exports the APIs the wallet uses. Wallet builds stage the native binding outside the sibling checkout.

## Development

```bash
npm install
npm run dev
```

Verification:

```bash
npm run lint
npm run prepare:sdk
npm run typecheck
npm test
npm run build
```

`npm run verify` runs lint, both typecheck targets, and Vitest.

## Current protocol boundaries

- Network identity and every signature use the exact Iroha `NetworkId` from
  the selected profile. A hostname, chain label, account prefix, or advertised
  route is not identity proof.
- Account assets, account history, governance capabilities, alias resolution,
  Kaigi signals, and other permission-aware reads use canonical request
  authentication. Keys are resolved in Electron from the OS-backed vault.
- Writes first verify endpoint identity and required OpenAPI operations, obtain
  a typed fee intent from `POST /v1/fees/quote`, sign that exact transaction,
  submit it, and wait for finalized block evidence.
- Retired transaction metadata such as `gas_asset_id`, `gas_limit`, and
  `fee_sponsor` is rejected. Fee choice is carried only by the typed
  `fee_payment` intent.
- Canonical I105 account literals and canonical Base58 asset-definition IDs are
  used on the wire. Renderer code does not invent aliases or normalize around
  a mismatched deployment.
- Wallet keys and Kaigi signal secrets remain in Electron secure storage.
  Renderer session persistence contains only non-secret state.

See [SCCP and offline read APIs](docs/sccp-offline-apis.md) for the current method,
selector, authentication, and response-bound contracts.

## Product surfaces

- **Wallet / Send / Receive** — authenticated balances and history,
  transparent asset transfers, signed alias resolution, and the explorer's
  canonical account QR contract.
- **IrohaConnect** — pair from a wallet-role link or QR. The wallet shows the SDK review before approval and checks it again before signing the payload hash. Signing requires the SDK to recognize and decode every instruction. A single game settlement the SDK reviews as `game_settlement` may use the larger execution-request frame; the SORA Cars game's current settlement layout is refused before consent. Raw-message requests use the account’s registered off-chain signing key and approved domain.
- **Staking → NPoS validators** — search the global validator set on public
  lane 0, check the validator’s commission, then enter an XOR amount.
  Review the prepared stake and maximum fees before signing. The wallet waits
  for finalized block evidence. Staking also supports public-lane registration,
  reward claims, and existing withdrawals. Direct registration requires a live
  consensus key and authority over the peer or the `CanManagePeers` permission.
  A commission of 0–10,000 basis points (0–100%) opens nominations. A blank commission
  keeps the validator open to self-stake only.
  Scheduling new unbonds stays disabled
  until Torii publishes a wallet-safe public policy.
- **SORA Parliament** — join with a refundable citizenship bond, top it up,
  propose public questions, vote, strengthen an existing vote, and see the
  recorded decision. Bond holds link to the questions that prevent withdrawal.
  Members can respond to invitations, record an absence and endorse a public
  finding. Private binding ballots remain unavailable.
- **Courts** — open a marketplace escrow, accept a sale, report payment,
  release or cancel it, and dispute a payment. Only a court member with
  `CanResolveEscrowDispute` can see the docket and sign a ruling. The buyer and
  seller receive the exact split on chain. Evidence files stay on the device.
- **Kaigi** — transparent on-chain create/join/end instructions and
  authenticated, bounded signal polling. Every call starts with the microphone
  muted and the camera off, whether created, joined or resumed. Operator relay
  inventory and private proof compatibility paths are absent.
- **Subscriptions** — current plan/list/detail and authenticated mutation
  routes, with finalized transaction reconciliation.
- **SoraCloud** — exact Hugging Face shared-lease status and join contracts.
  Leave/renew remain unavailable until the current SDK exposes their typed
  provenance and instruction codecs.
- **VPN** — current Torii profile, quote, session, receipt, and finalized
  reconciliation contracts. macOS and Linux ship native tunnel controllers;
  Windows can inspect Torii VPN state, but Connect remains unavailable and
  fails closed because no native Windows controller ships in this release.
- **SCCP** — typed public capabilities, registry, and bounded recent-message
  pages, with exact NetworkId matching, filters, and cursor navigation. Public
  metadata does not grant bridge authority or verify proofs.
- **Offline** — authenticated load issuance/finality/epoch and ledger
  finality/epoch evidence reads. Original Norito bytes can be saved for independent
  verification; HTTP success does not establish an offline balance or settlement.
  Retired readiness routes and device/payment actions remain absent.
- **Explorer / Stats** — canonically authenticated explorer metrics plus public
  explorer projections and Nexus lifecycle data. Wallet screens do not request
  operator-only Sumeragi or configuration endpoints.

Removed pre-release surfaces include faucet adapters, confidential v1/v2
wallet formats, proposal-era Parliament workflows, old SCCP chain-specific
provers, raw Solana/TRON/BSC/TON signing, unauthenticated Kaigi event streams,
and plaintext secret migration.

## Network profiles

TAIRA is the default profile:

```text
Torii:        https://taira.sora.org
chainId:      fc56984b-2be7-431d-840e-21514d1883f0
NetworkId:    discovered from account capabilities and the genesis block
I105 prefix:  369
```

Electron verifies both identity sources and stores a per-endpoint pin. The official TAIRA profile follows verified testnet resets automatically. Other endpoints keep their first verified identity until you confirm a change in Settings. Writes require the exact TAIRA or Minamoto release profile and its advertised operations. Custom endpoints support reads.

## Read-only live contract gate

Start with `npm run verify:testnet:public` for credential-free health, readiness,
exact NetworkId, SCCP reads, and the advertised Parliament, Courts, Kaigi and
offline operation inventory.
This does not authorize writes or establish monetary readiness. See
[testnet testing](docs/testnet-testing.md) for the current target and limits.

For the six signed Parliament and Courts reads, use a registered TAIRA test
wallet. Supply its canonical I105 account ID and Ed25519 key at runtime.
The check verifies the endpoint identity, governance capabilities and advertised
operations. It also checks the permission refusal for a non-member of the court.

```bash
E2E_ACCOUNT_ID='<canonical-I105-account>' \
E2E_PRIVATE_KEY_HEX='<ed25519-private-key-hex>' \
npm run verify:live:taira:civic
```

With the same account, run `npm run verify:live:taira:referenda` to require
active citizen referenda and plain voting. This read-only check accepts an
account that still needs citizenship. It fails on `FEATURE_NOT_ACTIVE` even
when every route responds. It does not test escrow custody or submit a ballot.

The full release check, `npm run verify:live:taira`, additionally checks SCCP,
VPN and Explorer metrics. It requires an account with `CanReadAllLedgerData`.

`E2E_TORII_URL` may select another reviewed deployment of the same exact
network. The first-release live gate uses Ed25519 canonical authentication.

The gate does not submit a transaction. Never place credentials in committed
files or command output.

## Local Parliament and Courts acceptance

Build the wallet against the matching sibling SDK. Start the sibling
`integration_tests` test `civic_lifecycle::wallet_localnet` with
`IROHA_CIVIC_LOCALNET_DIR` set to a fresh, private directory (mode 0700).
Run `npm run e2e:parliament:local` with the same directory in another terminal.
The test publishes only the disposable account IDs for genesis. Four local
validators supply the network identity and ledger data. A loopback proxy
answers the normal TAIRA profile inside an isolated Electron test process.
No public faucet or validator is needed.

The test checks the approved fee and finalized transaction flow in the app.
It writes screenshots and a JSON report under `output/e2e/parliament-local/`.
The `stop` file in the shared directory ends the local network.

## Packaging

```bash
npm run dist:mac
npm run dist:win
npm run dist:linux
```

macOS VPN packaging requires the current `SoraVpnController.app` and packet
tunnel artifacts produced by `npm run build:vpn:macos-controller`; no legacy
bundle layout is accepted. See [RELEASE.md](./RELEASE.md) for release-source and
platform-signing requirements. Linux packages ship their native VPN controller.
Windows packaging remains supported for wallet use and Torii VPN-state
inspection, but it does not include a native tunnel controller, so Connect is
disabled and fails closed on Windows.

## Architecture

- `electron/main.ts` — window, permissions, secure-vault IPC, and VPN runtime
- `electron/preload.ts` — typed current Torii/SDK boundary and signing flows
- `electron/endpointInspector.ts` — network evidence and operation inventory
- `src/services/iroha.ts` — renderer-facing typed bridge calls
- `src/stores` — non-secret session and feature state
- `src/views` — wallet feature surfaces
- `scripts/iroha-sdk-current.mjs` — direct sibling-SDK contract verification
- `scripts/e2e/taira-api-smoke.mjs` — authenticated read-only live API gate
