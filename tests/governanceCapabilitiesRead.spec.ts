// @vitest-environment node

import { readFileSync } from "node:fs";
import { createServer, type IncomingMessage, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { resolve } from "node:path";

import { AccountAddress } from "@iroha/iroha-js";
import {
  NetworkId,
  canonicalRequestSignatureMessage,
} from "@iroha/iroha-js/canonical-request";
import { ed25519 } from "@noble/curves/ed25519";
import { afterEach, describe, expect, it, vi } from "vitest";

import { deriveAccountAddressView } from "../electron/accountAddress";
import {
  GOVERNANCE_BODY_KEYS,
  GOVERNANCE_SUPPORTED_PROPOSAL_KINDS,
  GOVERNANCE_SUPPORTED_ROUTES,
} from "../electron/governanceCapabilities";
import {
  GOVERNANCE_CAPABILITIES_PATH,
  fetchSignedGovernanceCapabilities,
} from "../electron/governanceCapabilitiesRead";

const NETWORK_PREFIX = 369;
const NETWORK_ID = NetworkId.fromBytes(new Uint8Array(32).fill(0x2b));
const OTHER_NETWORK_ID = NetworkId.fromBytes(new Uint8Array(32).fill(0x2d));
const PRIVATE_KEY = Buffer.alloc(32, 7);
const PUBLIC_KEY = ed25519.getPublicKey(PRIVATE_KEY);
const ACCOUNT_ID = deriveAccountAddressView({
  publicKeyHex: Buffer.from(PUBLIC_KEY).toString("hex"),
  networkPrefix: NETWORK_PREFIX,
}).accountId;
/** The SDK sends the account as its canonical bytes, not the I105 literal. */
const ACCOUNT_CANONICAL_HEX = AccountAddress.fromAccount({
  publicKey: PUBLIC_KEY,
  algorithm: "ed25519",
}).canonicalHex();
/** An escrow account literal valid for the prefix the response advertises. */
const escrowFor = (networkPrefix: number) =>
  deriveAccountAddressView({
    publicKeyHex: Buffer.from(
      ed25519.getPublicKey(Buffer.alloc(32, 9)),
    ).toString("hex"),
    networkPrefix,
  }).accountId;

const capabilitiesBody = (
  networkId = NETWORK_ID.literal,
  networkPrefix = String(NETWORK_PREFIX),
) => ({
  schema: "iroha.governance.capabilities.v1",
  version: 1,
  network_id: networkId,
  current_height: "42000",
  network_prefix: networkPrefix,
  abi_version: "1",
  data_model_version: "5",
  proposal_backed_referendum_ballots_supported: false,
  standalone_plain_ballots_supported: true,
  standalone_zk_ballots_supported: false,
  citizenship_asset_id: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
  citizenship_bond_amount: "10000",
  citizenship_escrow_account: escrowFor(Number(networkPrefix)),
  voting_asset_id: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
  min_bond_amount: "150",
  bond_escrow_account: escrowFor(Number(networkPrefix)),
  min_enactment_delay: "600",
  invitation_phase_blocks: "10",
  target_body_sizes: Object.fromEntries(
    GOVERNANCE_BODY_KEYS.map((body) => [body, "3"]),
  ),
  supported_proposal_kinds: [...GOVERNANCE_SUPPORTED_PROPOSAL_KINDS],
  supported_routes: [...GOVERNANCE_SUPPORTED_ROUTES],
});

type SeenRequest = {
  method: string;
  path: string;
  query: string;
  headers: IncomingMessage["headers"];
  body: string;
  /** The signature verifies for NETWORK_ID over the exact request bytes. */
  verified: boolean;
  /** The same signature also verifies for another NetworkId. */
  verifiesForOtherNetwork: boolean;
};

const verifySignature = (
  request: IncomingMessage,
  url: URL,
  body: Buffer,
  networkId: NetworkId,
): boolean => {
  const header = (name: string): string => String(request.headers[name] ?? "");
  try {
    return ed25519.verify(
      Buffer.from(header("x-iroha-signature"), "base64"),
      canonicalRequestSignatureMessage({
        networkId,
        method: request.method ?? "",
        path: url.pathname,
        query: url.searchParams,
        body,
        timestampMs: Number(header("x-iroha-timestamp-ms")),
        nonce: header("x-iroha-nonce"),
      }),
      PUBLIC_KEY,
    );
  } catch {
    return false;
  }
};

type Reply = Readonly<{
  status: number;
  body?: unknown;
  headers?: Record<string, string>;
}>;

describe("canonically signed governance capabilities read", () => {
  const servers: Server[] = [];

  afterEach(async () => {
    await Promise.all(
      servers.splice(0).map(
        (server) =>
          new Promise<void>((done) => {
            server.closeAllConnections();
            server.close(() => done());
          }),
      ),
    );
  });

  /**
   * Loopback stand-in for Torii's canonical-account route: it verifies the
   * signature over the exact method, path, query and body for NETWORK_ID and
   * answers 401 to anything that does not verify, as Torii does.
   */
  const serve = async (respond?: (seen: SeenRequest) => Reply) => {
    const requests: SeenRequest[] = [];
    const server = createServer((request, response) => {
      const chunks: Buffer[] = [];
      request.on("data", (chunk: Buffer) => chunks.push(chunk));
      request.on("end", () => {
        const body = Buffer.concat(chunks);
        const url = new URL(request.url ?? "", "http://127.0.0.1");
        const seen: SeenRequest = {
          method: request.method ?? "",
          path: url.pathname,
          query: url.search,
          headers: request.headers,
          body: body.toString("utf8"),
          verified: verifySignature(request, url, body, NETWORK_ID),
          verifiesForOtherNetwork: verifySignature(
            request,
            url,
            body,
            OTHER_NETWORK_ID,
          ),
        };
        requests.push(seen);
        const reply: Reply =
          respond?.(seen) ??
          (seen.verified
            ? { status: 200, body: capabilitiesBody() }
            : {
                status: 401,
                body: { code: "canonical_authentication_required" },
                headers: { "WWW-Authenticate": "Signature" },
              });
        response.writeHead(reply.status, {
          "Content-Type": "application/json",
          ...reply.headers,
        });
        response.end(
          reply.body === undefined ? "" : JSON.stringify(reply.body),
        );
      });
    });
    servers.push(server);
    await new Promise<void>((done) => server.listen(0, "127.0.0.1", done));
    const { port } = server.address() as AddressInfo;
    return { toriiUrl: `http://127.0.0.1:${port}`, requests };
  };

  const read = (
    toriiUrl: string,
    overrides: Partial<
      Parameters<typeof fetchSignedGovernanceCapabilities>[0]
    > = {},
  ) => {
    const privateKey = Buffer.from(PRIVATE_KEY);
    const createRequestError = vi.fn(
      async (response: Response) =>
        new Error(
          `Governance capabilities failed with HTTP ${response.status}.`,
        ),
    );
    return {
      privateKey,
      createRequestError,
      result: fetchSignedGovernanceCapabilities({
        toriiUrl,
        accountId: ACCOUNT_ID,
        networkId: NETWORK_ID.literal,
        networkPrefix: NETWORK_PREFIX,
        privateKey,
        signingAlgorithm: "ed25519",
        createRequestError,
        ...overrides,
      }),
    };
  };

  it("signs GET /v1/gov/capabilities for exactly the pinned NetworkId", async () => {
    const torii = await serve();
    const first = read(torii.toriiUrl);
    await expect(first.result).resolves.toMatchObject({
      networkId: NETWORK_ID.literal,
      networkPrefix: NETWORK_PREFIX,
    });
    const second = read(torii.toriiUrl);
    await second.result;

    expect(torii.requests).toHaveLength(2);
    for (const request of torii.requests) {
      expect(request).toMatchObject({
        method: "GET",
        path: GOVERNANCE_CAPABILITIES_PATH,
        query: "",
        body: "",
        verified: true,
        verifiesForOtherNetwork: false,
      });
      expect(request.headers["x-iroha-account"]).toBe(ACCOUNT_CANONICAL_HEX);
      // The account ID only commits to its key, so the request names the key.
      expect(request.headers["x-iroha-public-key"]).toBe(
        Buffer.from(PUBLIC_KEY).toString("base64"),
      );
    }
    expect(torii.requests[0].headers["x-iroha-account"]).toBe(
      torii.requests[1].headers["x-iroha-account"],
    );
    // Each request carries its own nonce.
    expect(torii.requests[0].headers["x-iroha-nonce"]).not.toBe(
      torii.requests[1].headers["x-iroha-nonce"],
    );
    // The key is consumed by its one signature.
    expect(first.privateKey.equals(Buffer.alloc(32))).toBe(true);
    expect(second.privateKey.equals(Buffer.alloc(32))).toBe(true);
  });

  it("signs and sends the same path under an endpoint base path", async () => {
    const torii = await serve((seen) =>
      seen.path === `/torii${GOVERNANCE_CAPABILITIES_PATH}`
        ? { status: 200, body: capabilitiesBody() }
        : { status: 404, body: { code: "not_found" } },
    );
    const { result } = read(`${torii.toriiUrl}/torii`);
    await expect(result).resolves.toMatchObject({
      networkId: NETWORK_ID.literal,
    });
    expect(torii.requests).toHaveLength(1);
    expect(torii.requests[0].path).toBe(
      `/torii${GOVERNANCE_CAPABILITIES_PATH}`,
    );
    expect(torii.requests[0].verified).toBe(true);
  });

  it("is rejected by a Torii that expects another NetworkId", async () => {
    const torii = await serve((seen) =>
      seen.verifiesForOtherNetwork
        ? { status: 200, body: capabilitiesBody() }
        : { status: 401, body: { code: "canonical_authentication_required" } },
    );
    const { result, createRequestError } = read(torii.toriiUrl);
    await expect(result).rejects.toThrow("HTTP 401");
    expect(torii.requests).toHaveLength(1);
    expect(torii.requests[0].verified).toBe(true);
    expect(createRequestError).toHaveBeenCalledTimes(1);
  });

  it.each([
    [401, "canonical_authentication_required"],
    [403, "query_validation_failed"],
  ])(
    "surfaces HTTP %i without a retry or an unsigned fallback",
    async (status, code) => {
      const torii = await serve(() => ({ status, body: { code } }));
      const { result, createRequestError } = read(torii.toriiUrl);
      await expect(result).rejects.toThrow(`HTTP ${status}`);
      expect(torii.requests).toHaveLength(1);
      expect(torii.requests[0].headers["x-iroha-signature"]).toBeTruthy();
      expect(createRequestError).toHaveBeenCalledTimes(1);
    },
  );

  it("recognizes an unfunded wallet from the exact registration refusal", async () => {
    const torii = await serve(() => ({
      status: 403,
      body: { code: "canonical_account_not_registered" },
    }));
    const { result, createRequestError } = read(torii.toriiUrl);
    await expect(result).rejects.toThrow("ERR_ACCOUNT_NOT_ON_LEDGER");
    expect(createRequestError).not.toHaveBeenCalled();
    expect(torii.requests).toHaveLength(1);
  });

  it("does not follow a redirect to another target", async () => {
    const torii = await serve((seen) =>
      seen.path === GOVERNANCE_CAPABILITIES_PATH
        ? { status: 302, headers: { Location: "/v1/elsewhere" } }
        : { status: 200, body: capabilitiesBody() },
    );
    const { result } = read(torii.toriiUrl);
    await expect(result).rejects.toThrow();
    expect(torii.requests.map((request) => request.path)).toEqual([
      GOVERNANCE_CAPABILITIES_PATH,
    ]);
  });

  it.each([
    ["NetworkId", capabilitiesBody(OTHER_NETWORK_ID.literal)],
    ["network prefix", capabilitiesBody(NETWORK_ID.literal, "753")],
  ])(
    "rejects capabilities for another %s than the pinned one",
    async (_label, body) => {
      const torii = await serve(() => ({ status: 200, body }));
      const { result } = read(torii.toriiUrl);
      await expect(result).rejects.toThrow(
        "Governance capabilities belong to a different network than the trusted wallet endpoint.",
      );
    },
  );

  it("refuses a non-canonical NetworkId before sending and still wipes the key", async () => {
    const torii = await serve();
    const { result, privateKey } = read(torii.toriiUrl, {
      networkId: "hash:not-a-network-id",
    });
    await expect(result).rejects.toThrow();
    expect(privateKey.equals(Buffer.alloc(32))).toBe(true);
    expect(torii.requests).toHaveLength(0);
  });
});

describe("preload governance read boundary", () => {
  const preload = readFileSync(
    resolve(process.cwd(), "electron/preload.ts"),
    "utf8",
  );
  const governanceRead = preload.slice(
    preload.indexOf("const fetchGovernanceCapabilities = async"),
    preload.indexOf("const fetchAccountAssetsList = async"),
  );

  it("checks the trusted pin before the vault and reads only through the module", () => {
    const pin = governanceRead.indexOf(
      "await requireTrustedReadIdentity(input)",
    );
    const vault = governanceRead.indexOf("resolveSigningMaterial({");
    const send = governanceRead.indexOf("fetchSignedGovernanceCapabilities({");
    expect(pin).toBeGreaterThanOrEqual(0);
    expect(vault).toBeGreaterThan(pin);
    expect(send).toBeGreaterThan(vault);
    expect(governanceRead).not.toContain("nodeFetch(");
  });

  it("names the governance route only in the signed read module", () => {
    const sources = [
      "electron/preload.ts",
      "electron/preload-utils.ts",
      "src/services/iroha.ts",
      "src/types/iroha.d.ts",
    ].map((path) => readFileSync(resolve(process.cwd(), path), "utf8"));
    for (const source of sources) {
      expect(source).not.toMatch(/["'`]\/v1\/gov\//u);
    }
    const module = readFileSync(
      resolve(process.cwd(), "electron/governanceCapabilitiesRead.ts"),
      "utf8",
    );
    expect(module).toContain('"/v1/gov/capabilities"');
    expect(module).toContain('redirect: "error"');
  });

  it("keeps the proposal-era governance APIs retired", () => {
    const retired = [
      "/v1/gov/council",
      "/v1/gov/proposals",
      "/v1/gov/referenda",
      "/v1/gov/tally",
      "/v1/gov/locks",
      "/v1/gov/unlocks",
      "/v1/validation-fee/proposals",
      "getGovernanceCouncil",
      "listGovernanceProposals",
      "getGovernanceProposal",
      "submitGovernanceBallot",
    ];
    for (const path of [
      "electron/preload.ts",
      "electron/preload-utils.ts",
      "electron/governanceCapabilitiesRead.ts",
      "src/services/iroha.ts",
      "src/types/iroha.d.ts",
      "src/views/ParliamentView.vue",
    ]) {
      const source = readFileSync(resolve(process.cwd(), path), "utf8");
      for (const name of retired) {
        expect(source, `${path} mentions ${name}`).not.toContain(name);
      }
    }
  });
});
