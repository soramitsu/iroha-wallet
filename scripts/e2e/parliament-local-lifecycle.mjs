#!/usr/bin/env node

// Opt-in local acceptance: the whole Parliament and Courts lifecycle in the real
// app, against four disposable Iroha validators.
//
//   mkdir -m 700 /private/dir
//   IROHA_CIVIC_LOCALNET_DIR=/private/dir <the Iroha network test, in stay-up mode>
//   npm run build
//   IROHA_CIVIC_LOCALNET_DIR=/private/dir node scripts/e2e/parliament-local-lifecycle.mjs
//
// The two processes share one directory:
//   accounts.json  this script -> network: the account IDs that genesis funds
//   network.json   network -> this script: identity and Torii addresses
//   stop           this script -> network: shut down
// No private key crosses it. Recovery phrases exist only in this process and in
// the throwaway vault of the test app.
//
// What is real: the built app, its preload, vault, reviews, signatures and finality
// checks, and every ledger answer. The test bootstrap routes the TAIRA address to a
// loopback proxy in front of a local validator, so the release write checks run
// unchanged. No other destination can be reached (isolated-electron.cjs).
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import {
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  renameSync,
  rmSync,
  statSync,
  writeFileSync,
} from "node:fs";
import { request as httpRequest } from "node:http";
import { createServer } from "node:https";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { ed25519 } from "@noble/curves/ed25519.js";
import {
  generateMnemonic,
  mnemonicToSeedSync,
  validateMnemonic,
} from "@scure/bip39";
import { wordlist } from "@scure/bip39/wordlists/english.js";
import { configureCurrentWalletNative } from "../current-wallet-native.mjs";
import {
  createLocalFixtureTls,
  isolatedElectronEnv,
} from "./current-read-api-fixture.mjs";
import { closeElectronApp } from "./close-electron-app.mjs";

if (["DEBUG", "DEBUG_FILE", "PWDEBUG"].some((key) => process.env[key])) {
  throw new Error("Disable Playwright debug logging: it can print phrases.");
}
const { _electron: electron } = await import("playwright");

const TAIRA_CHAIN_ID = "fc56984b-2be7-431d-840e-21514d1883f0";
const TAIRA_NETWORK_PREFIX = 369;
const NETWORK_START_MS = 40 * 60_000;
const STEP_MS = 120_000;
/** Votes and locks count blocks. The longest wait here is one 240-block window. */
const MAX_BLOCKS = 400;
const NO_BLOCK_MS = 5 * 60_000;

const root = fileURLToPath(new URL("../../", import.meta.url));
const shared = process.env.IROHA_CIVIC_LOCALNET_DIR;
assert.ok(shared, "Set IROHA_CIVIC_LOCALNET_DIR to a private directory.");
assert.equal(
  statSync(shared).mode & 0o077,
  0,
  "The shared directory must be private (mode 0700).",
);
configureCurrentWalletNative();
const { AccountAddress } = await import("@iroha/iroha-js");
const output = join(root, "output/e2e/parliament-local");
mkdirSync(output, { recursive: true });

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const report = { checks: [], errors: [], submissions: 0, actions: [] };
const pass = (check) => {
  report.checks.push(check);
  console.log(`PASS: ${check}`);
};

// ── Throwaway wallets ───────────────────────────────────────────────────────

/** Newcomer never receives anything, so the ledger does not hold that account. */
const people = Object.fromEntries(
  ["Alice", "Bob", "Judge", "Newcomer"].map((name) => {
    const phrase = generateMnemonic(wordlist, 256);
    assert.ok(validateMnemonic(phrase, wordlist));
    // The wallet's own derivation: the first 32 bytes of the BIP-39 seed.
    const seed = mnemonicToSeedSync(phrase).subarray(0, 32);
    const accountId = AccountAddress.fromAccount({
      publicKey: ed25519.getPublicKey(seed),
      algorithm: "ed25519",
    }).toI105(TAIRA_NETWORK_PREFIX);
    seed.fill(0);
    return [name, { name, phrase, accountId }];
  }),
);
const receiptText = "No payment arrived by Friday.\n";
const secrets = Object.values(people).map(({ phrase }) => phrase);
const redact = (value) =>
  Object.values(people).reduce(
    (text, { phrase }) => text.split(phrase).join("[phrase]"),
    String(value),
  );

const accountsPath = join(shared, "accounts.json");
writeFileSync(
  `${accountsPath}.tmp`,
  JSON.stringify({
    funded: [people.Alice, people.Bob, people.Judge].map(
      ({ accountId }) => accountId,
    ),
    court: people.Judge.accountId,
  }),
  { mode: 0o600 },
);
renameSync(`${accountsPath}.tmp`, accountsPath);

const networkPath = join(shared, "network.json");
const networkDeadline = Date.now() + NETWORK_START_MS;
while (!existsSync(networkPath)) {
  assert.ok(
    !existsSync(join(shared, "stop")),
    "The local network stopped during startup.",
  );
  assert.ok(Date.now() < networkDeadline, "The local network did not start.");
  await sleep(1_000);
}
const network = JSON.parse(readFileSync(networkPath, "utf8"));
assert.equal(network.chainId, TAIRA_CHAIN_ID);
assert.equal(network.networkPrefix, TAIRA_NETWORK_PREFIX);
assert.equal(network.toriiUrls.length, 4);
for (const url of network.toriiUrls) {
  assert.ok(["127.0.0.1", "localhost"].includes(new URL(url).hostname));
}

// ── The TAIRA address, answered by a local validator ────────────────────────

const profile = mkdtempSync(join(tmpdir(), "parliament-local-"));
const tls = createLocalFixtureTls(profile);
const upstream = new URL(network.toriiUrls[0]);
const requests = [];
/** The newest block that the wallet itself has read, from the ledger's clock. */
let height = 0;
const readClock = (answer) => {
  const chunks = [];
  answer.on("data", (chunk) => chunks.push(chunk));
  answer.on("end", () => {
    const { clock } = JSON.parse(Buffer.concat(chunks).toString("utf8"));
    height = Math.max(height, Number(clock.current_height));
  });
};
const proxy = createServer(tls.options, (incoming, outgoing) => {
  const chunks = [];
  incoming.on("data", (chunk) => chunks.push(chunk));
  incoming.on("end", () => {
    const body = Buffer.concat(chunks);
    const text = [
      incoming.url,
      ...incoming.rawHeaders,
      body.toString("latin1"),
    ].join("\n");
    const { pathname: path } = new URL(incoming.url, upstream);
    requests.push({
      method: incoming.method,
      path,
      leaked: [...secrets, receiptText.trim()].some(
        (secret) =>
          text.includes(secret) || text.includes(encodeURIComponent(secret)),
      ),
    });
    const request = requests.at(-1);
    const forwarded = httpRequest(
      {
        host: upstream.hostname,
        port: upstream.port,
        method: incoming.method,
        path: incoming.url,
        // Uncompressed, so that the clock can be read on the way.
        headers: {
          ...incoming.headers,
          host: upstream.host,
          "accept-encoding": "identity",
        },
      },
      (answer) => {
        request.status = answer.statusCode;
        if (path === "/v1/gov/referenda" && answer.statusCode === 200) {
          readClock(answer);
        }
        outgoing.writeHead(answer.statusCode, answer.headers);
        answer.pipe(outgoing);
      },
    );
    forwarded.on("error", () => {
      outgoing.statusCode = 502;
      outgoing.end();
    });
    forwarded.end(body);
  });
});
await new Promise((resolve) => proxy.listen(0, "127.0.0.1", resolve));

// ── Page helpers ────────────────────────────────────────────────────────────

let app;
let page;
let shots = 0;
const byId = (id) => page.getByTestId(id);
const shot = (name) =>
  page.screenshot({
    path: join(output, `${String((shots += 1)).padStart(2, "0")}-${name}.png`),
    fullPage: true,
  });

const go = async (label) => {
  await page
    .locator(".desktop-sidebar")
    .getByRole("link", { name: label, exact: true })
    .click();
};
const refresh = async () => {
  const button = page.getByRole("button", { name: "Refresh", exact: true });
  if (await button.isEnabled().catch(() => false)) await button.click();
  await sleep(1_000);
};
/** Reload the page's ledger data until `ready` finds what it looks for. */
const waitForLedger = async (ready, label) => {
  const deadline = Date.now() + STEP_MS;
  for (;;) {
    if (await ready()) return;
    if (Date.now() > deadline) throw new Error(`Timed out: ${label}`);
    await refresh();
    await sleep(1_500);
  }
};

/**
 * Wait for something that comes at a certain block. A busy computer makes
 * blocks slowly, so the limits are a number of blocks and a network that stands
 * still, not a time.
 */
const waitForBlocks = async (ready, label) => {
  const start = height;
  let seen = { height, at: Date.now() };
  for (;;) {
    if (await ready()) {
      console.log(`${label}: after ${height - start} blocks`);
      return;
    }
    if (height > seen.height) seen = { height, at: Date.now() };
    if (height - start > MAX_BLOCKS) {
      throw new Error(`Not within ${MAX_BLOCKS} blocks: ${label}`);
    }
    if (Date.now() - seen.at > NO_BLOCK_MS) {
      throw new Error(`The network stopped at block ${height}: ${label}`);
    }
    await refresh();
    await sleep(1_500);
  }
};

const switchTo = async (person) => {
  await go("Wallets");
  // An account ID can contain the letters of a short name, so match the name only.
  const row = page
    .locator(".account-row")
    .filter({ has: page.locator(".account-name", { hasText: person.name }) });
  await row.getByRole("button").click();
  await page.waitForFunction(
    (accountId) =>
      JSON.parse(localStorage.getItem("iroha-demo:session:v1"))
        ?.activeAccountId === accountId,
    person.accountId,
  );
};

/** Review, check what will be signed, sign, and wait for finality. */
const signAction = async (name, expected = []) => {
  const started = Date.now();
  const dialog = byId("civic-action-dialog");
  const review = byId("civic-review");
  await dialog.waitFor();
  if (await review.isVisible().catch(() => false)) await review.click();
  const failed = byId("civic-back");
  await byId("civic-confirm").or(failed).waitFor({ timeout: STEP_MS });
  if (await failed.isVisible()) {
    throw new Error(
      `${name} review failed: ${redact(await dialog.textContent())}`,
    );
  }
  const text = await dialog.innerText();
  for (const line of expected) {
    assert.ok(
      text.includes(line),
      `${name}: the review does not say "${line}"`,
    );
  }
  await shot(`${name}-review`);
  await byId("civic-confirm").click();
  const done = byId("civic-done");
  const again = byId("civic-check-again");
  const deadline = Date.now() + 2 * STEP_MS;
  while (!(await done.isVisible())) {
    if (await failed.isVisible()) {
      throw new Error(`${name} failed: ${redact(await dialog.textContent())}`);
    }
    if (
      await dialog
        .getByText("The network fee changed.", { exact: false })
        .isVisible()
    ) {
      throw new Error(
        `${name}: the network fee changed and needs a new review`,
      );
    }
    if (await again.isVisible()) await again.click();
    if (Date.now() > deadline) throw new Error(`${name} was not confirmed.`);
    await sleep(500);
  }
  report.submissions += 1;
  report.actions.push({ name, elapsedMs: Date.now() - started });
  console.log(`Confirmed ${name} in ${Date.now() - started} ms`);
  const result = await dialog.innerText();
  await done.click();
  await dialog.waitFor({ state: "hidden" });
  return result;
};

const restore = async (person, first) => {
  if (!first) {
    await go("Wallets");
    await page
      .locator(".account-workspace-choice")
      .getByRole("button", { name: "Add wallet", exact: true })
      .click();
  }
  await page
    .locator(".ui-segmented")
    .getByRole("button", { name: "Restore wallet", exact: true })
    .click();
  const problem = byId("setup-network-problem");
  // In restore mode this is the only select, inside the closed Advanced panel.
  const signing = page.locator(".setup-stage select");
  await signing
    .locator("option")
    .first()
    .or(problem)
    .waitFor({ state: "attached" });
  if (await problem.isVisible()) throw new Error(await problem.textContent());
  assert.equal(await signing.inputValue(), "ed25519");
  await page.getByLabel("Wallet name", { exact: true }).fill(person.name);
  try {
    await page
      .getByLabel("Recovery phrase", { exact: true })
      .fill(person.phrase);
  } catch {
    throw new Error("Entering a recovery phrase failed.");
  }
  await page
    .getByRole("button", { name: "Restore from phrase", exact: true })
    .click();
  await page
    .locator(".setup-stage")
    .getByRole("button", { name: "Restore wallet", exact: true })
    .click();
  await page.waitForURL("**#/wallet");
  const active = await page.evaluate(
    () =>
      JSON.parse(localStorage.getItem("iroha-demo:session:v1")).activeAccountId,
  );
  assert.equal(active, person.accountId, "the wallet derived another account");
};

/** The radio itself is only for the keyboard; a pointer lands on its label. */
const choose = async (side) => {
  const option = byId(`ballot-${side}`);
  await page.locator("label").filter({ has: option }).click();
  assert.equal(await option.isChecked(), true);
};
const card = (title) => page.locator(".referendum").filter({ hasText: title });
const openCase = async (code) => {
  await go("Courts");
  await byId("case-lookup").fill(code);
  await page.getByRole("button", { name: "Open case", exact: true }).click();
  await page.locator(".case").first().waitFor({ timeout: STEP_MS });
};
const caseCard = (code) =>
  page.locator(".case").filter({ hasText: code }).first();
const act = async (code, testId) => {
  await waitForLedger(
    () => caseCard(code).getByTestId(testId).isVisible(),
    `${testId} is offered`,
  );
  await caseCard(code).getByTestId(testId).click();
};

// ── The lifecycle ───────────────────────────────────────────────────────────

const newcomer = async () => {
  await switchTo(people.Newcomer);
  for (const [label, prefix] of [
    ["Parliament", "parliament"],
    ["Courts", "courts"],
  ]) {
    await go(label);
    const card = byId(`${prefix}-new-account`);
    await card.waitFor({ timeout: STEP_MS });
    assert.ok(
      (await card.innerText()).includes(
        "Your account is not on this network yet",
      ),
    );
    assert.equal(await byId(`${prefix}-error`).count(), 0);
    await shot(`new-account-${prefix}`);
  }
  assert.equal(await byId("escrow-start").isDisabled(), true);
  pass("an account the ledger does not hold is told to receive funds first");
  await switchTo(people.Alice);
};

const parliament = async () => {
  const { Alice, Bob } = people;
  await go("Parliament");
  await byId("citizenship-join").waitFor({ timeout: STEP_MS });
  assert.equal(await byId("parliament-gate").count(), 0);
  await shot("visitor");

  await byId("citizenship-join").click();
  await signAction("join-alice");
  await byId("citizenship-leave").waitFor({ timeout: STEP_MS });
  pass("a new wallet becomes a citizen with a locked bond");

  await switchTo(Bob);
  await go("Parliament");
  await byId("citizenship-join").waitFor({ timeout: STEP_MS });
  assert.equal(
    await byId("referendum-propose").isEnabled(),
    false,
    "a visitor must not be offered a proposal",
  );
  pass("a wallet without citizenship cannot propose");
  await byId("citizenship-join").click();
  await signAction("join-bob");

  const title = "Open the library on Sundays";
  await switchTo(Alice);
  await go("Parliament");
  await waitForLedger(
    () => byId("referendum-propose").isEnabled(),
    "Alice can propose",
  );
  await byId("referendum-propose").click();
  await byId("referendum-title").fill(title);
  await byId("referendum-question").fill(
    "Should the public library open every Sunday from 10:00 to 16:00?",
  );
  await signAction("propose", [title]);
  await waitForLedger(() => card(title).isVisible(), "the question is listed");
  await shot("question-listed");
  pass("a citizen publishes a question with its full text on the ledger");

  // One bond backs one open question, so its proposer cannot leave yet.
  await waitForLedger(
    () => byId("bond-hold-show").first().isVisible(),
    "the open question holds the bond",
  );
  assert.equal(await byId("citizenship-leave").isEnabled(), false);
  assert.ok(
    (await page.locator(".bond-hold").innerText()).includes(
      `Your question: ${title}`,
    ),
  );
  await byId("bond-hold-show").first().click();
  assert.equal(
    await card(title).evaluate((node) => node === document.activeElement),
    true,
    "the link leads to the question that holds the bond",
  );
  await shot("bond-held-by-question");
  pass("a proposer stays a citizen until their own question closes");

  await waitForBlocks(
    () => card(title).getByTestId("referendum-vote").isVisible(),
    "voting opens",
  );
  await card(title).getByTestId("referendum-vote").click();
  await choose("aye");
  await shot("ballot-alice");
  await signAction("vote-alice", ["Aye"]);
  await waitForLedger(
    async () => (await card(title).innerText()).includes("Your vote"),
    "Alice's vote is shown",
  );
  assert.equal(await byId("citizenship-leave").isEnabled(), false);
  pass("a ballot is counted and keeps the bond locked while it is open");

  await card(title).getByTestId("referendum-vote").click();
  const amount = byId("ballot-amount");
  await amount.fill(String(Number(await amount.inputValue()) * 2));
  await signAction("strengthen-alice", ["Aye"]);
  pass("a ballot can be strengthened without changing its side");

  await switchTo(Bob);
  await go("Parliament");
  await waitForLedger(
    () => card(title).getByTestId("referendum-vote").isVisible(),
    "Bob can vote",
  );
  await card(title).getByTestId("referendum-vote").click();
  await choose("nay");
  await signAction("vote-bob", ["Nay"]);
  await shot("both-votes");
  pass("a second citizen votes the other way");

  await waitForBlocks(async () => {
    const finished = page.getByRole("button", {
      name: "Finished",
      exact: true,
    });
    if (await finished.isVisible()) await finished.click();
    return (
      (await card(title).isVisible()) &&
      (await card(title).getAttribute("data-status")) === "CLOSED"
    );
  }, "voting closes");
  await waitForLedger(
    async () => /\bApproved\b/u.test(await card(title).innerText()),
    "the decision is shown",
  );
  await shot("decided");
  pass("the vote closes and its decision is recorded");

  await switchTo(Alice);
  await go("Parliament");
  await waitForBlocks(
    () => byId("citizenship-leave").isEnabled(),
    "the bond can be released",
  );
  await byId("citizenship-leave").click();
  await signAction("leave-alice");
  await byId("citizenship-join").waitFor({ timeout: STEP_MS });
  await shot("left");
  pass("after the lock ends the citizen leaves and the bond is returned");
};

const courts = async () => {
  const { Alice, Bob, Judge } = people;
  await switchTo(Alice);
  await go("Courts");
  await byId("escrow-start").click();
  await byId("escrow-amount").fill("100");
  const created = await signAction("escrow-open", ["100"]);
  const code = /hash:[0-9A-F]{64}#[0-9A-F]{4}/u.exec(created)?.[0];
  assert.ok(code, "the finished dialog must show the case code");
  pass("a seller locks funds and gets a case code");
  assert.equal(await byId("court-docket").count(), 0);
  pass("a wallet outside the court sees no docket");

  await switchTo(Bob);
  await openCase(code);
  await page.getByTestId("case-accept-asset-escrow").first().click();
  await signAction("escrow-accept");
  await act(code, "case-mark-escrow-payment-sent");
  await signAction("payment-sent");
  pass("the buyer opens the code, accepts and reports the payment");

  await switchTo(Alice);
  await go("Courts");
  await act(code, "case-open-escrow-dispute");
  const receipt = {
    name: "receipt.txt",
    mimeType: "text/plain",
    buffer: Buffer.from(receiptText),
  };
  await byId("evidence-input").last().setInputFiles(receipt);
  await page.getByText("receipt.txt", { exact: true }).waitFor();
  await signAction("dispute");
  pass("the seller opens a dispute with an evidence fingerprint");

  await switchTo(Judge);
  await go("Courts");
  await byId("court-docket").waitFor({ timeout: STEP_MS });
  await shot("docket");
  await act(code, "case-resolve-escrow-dispute");
  await byId("ruling-buyer").fill("30");
  assert.match(await byId("ruling-seller").innerText(), /\b70\b/u);
  await shot("ruling");
  await signAction("ruling", ["30", "70"]);
  pass("a court member decides and the ledger pays both sides at once");

  await switchTo(Bob);
  await openCase(code);
  await waitForLedger(
    async () =>
      (await caseCard(code).getAttribute("data-status")) === "RESOLVED",
    "the ruling is shown to the buyer",
  );
  assert.match(
    await caseCard(code).innerText(),
    /Decision of the court[\s\S]*30[\s\S]*70/u,
  );
  await caseCard(code).getByText("Case details", { exact: true }).click();
  const check = caseCard(code).getByTestId("evidence-input");
  await check.setInputFiles(receipt);
  await caseCard(code)
    .getByText(/exactly one of the files/u)
    .waitFor();
  await shot("resolved");
  pass("the buyer sees the ruling and can verify the evidence file");
};

try {
  app = await electron.launch({
    args: ["-r", join(root, "scripts/e2e/isolated-electron.cjs"), root],
    cwd: profile,
    env: isolatedElectronEnv({
      profile,
      storageKeyHex: randomBytes(32).toString("hex"),
      fixture: { caPath: tls.caPath, port: proxy.address().port },
    }),
    timeout: STEP_MS,
  });
  page = await app.firstWindow();
  page.setDefaultTimeout(STEP_MS);
  page.on("pageerror", (error) => report.errors.push(redact(error.message)));

  await byId("network-status-chip").click();
  await byId("locale-select").selectOption("en-US");
  await byId("settings-network-status")
    .filter({ hasText: /Connected/u })
    .waitFor();
  assert.equal(
    await page.getByLabel("NetworkId", { exact: true }).inputValue(),
    network.networkId,
  );
  pass("the unchanged TAIRA profile verifies the local network's identity");
  await page.getByRole("link", { name: "Open wallet", exact: true }).click();
  let first = true;
  for (const person of [
    people.Newcomer,
    people.Judge,
    people.Bob,
    people.Alice,
  ]) {
    await restore(person, first);
    first = false;
  }
  pass("four throwaway wallets restored into the isolated vault");

  await newcomer();
  await parliament();
  await courts();

  const submitted = requests.filter(
    ({ method, path }) =>
      method === "POST" && path === "/v1/pipeline/transactions",
  ).length;
  assert.equal(submitted, report.submissions, "one submission per action");
  assert.ok(
    !existsSync(join(profile, "blocked-network.jsonl")),
    "unexpected outbound request",
  );
  assert.ok(requests.every(({ leaked }) => !leaked));
  assert.deepEqual(report.errors, []);
  pass(
    "each action was submitted once, without sending a phrase or evidence text",
  );
  report.ok = true;
} catch (error) {
  report.ok = false;
  report.failure = redact(error instanceof Error ? error.stack : error);
  if (page && !page.isClosed()) {
    if (
      report.checks.includes(
        "four throwaway wallets restored into the isolated vault",
      )
    ) {
      await shot("failure").catch(() => undefined);
    }
    report.alerts = (
      await page.locator('[role="alert"], .ui-alert').allTextContents()
    ).map(redact);
  }
  process.exitCode = 1;
} finally {
  if (app) await closeElectronApp(app);
  proxy.closeAllConnections();
  proxy.close();
  writeFileSync(join(shared, "stop"), "");
  rmSync(profile, { recursive: true, force: true });
  report.paths = [...new Set(requests.map((r) => `${r.method} ${r.path}`))];
  report.httpFailures = requests
    .filter(({ status }) => !status || status >= 400)
    .map(({ method, path, status }) => ({ method, path, status }));
  writeFileSync(join(output, "report.json"), JSON.stringify(report, null, 2));
  console.log(
    JSON.stringify(
      { ok: report.ok, failure: report.failure, alerts: report.alerts },
      null,
      2,
    ),
  );
}
