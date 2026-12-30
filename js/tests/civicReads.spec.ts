// @vitest-environment node

import { readFileSync } from "node:fs";
import { createServer, type IncomingMessage, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { resolve } from "node:path";

import {
  LocalSigningContext,
  NetworkId,
  ToriiClient,
  ToriiHttpError,
} from "@iroha/iroha-js";
import { canonicalRequestSignatureMessage } from "@iroha/iroha-js/canonical-request";
import { ed25519 } from "@noble/curves/ed25519";
import { afterEach, describe, expect, it } from "vitest";

import { deriveAccountAddressView } from "../electron/accountAddress";
import { createCivicReads } from "../electron/civicReads";
import type { ReferendaPage } from "../src/types/parliament";
import { isAccountNotOnLedger } from "../src/utils/ledgerAccount";

/**
 * Torii's own answers, written by its HTTP tests from a ledger of signed
 * blocks. Nothing between them and the wallet is mocked here: a loopback
 * server sends them, the SDK's client signs, validates and decodes.
 */
type Method =
  | "listGovernanceReferendaV1"
  | "getCitizenshipReleaseV1"
  | "listParliamentAttemptsV1"
  | "listAssetEscrowsV1"
  | "getAssetEscrowV1"
  | "listCourtDisputesV1";
const FIXTURE = JSON.parse(
  readFileSync(
    resolve(
      process.cwd(),
      "../iroha/fixtures/governance/account_reads_v1.json",
    ),
    "utf8",
  ),
) as {
  schema: string;
  cases: {
    name: string;
    target: string;
    client_method: Method;
    response: Record<string, unknown>;
  }[];
};
const answerOf = (name: string) =>
  structuredClone(FIXTURE.cases.find((entry) => entry.name === name)!.response);
const ESCROW_ID = (answerOf("open_offer").escrow as { escrow_id: string })
  .escrow_id;

const NETWORK_PREFIX = 369;
const NETWORK_ID = NetworkId.fromBytes(new Uint8Array(32).fill(0x2b));
const PRIVATE_KEY = Buffer.alloc(32, 7);
const PUBLIC_KEY = ed25519.getPublicKey(PRIVATE_KEY);
const ACCOUNT_ID = deriveAccountAddressView({
  publicKeyHex: Buffer.from(PUBLIC_KEY).toString("hex"),
  networkPrefix: NETWORK_PREFIX,
  signingAlgorithm: "ed25519",
}).accountId;

// The recorded Torii cases use other signers. Bind the two release answers
// to this loopback caller, leaving all other response fields as recorded.
const forCaller = (response: Record<string, unknown>) =>
  Object.hasOwn(response, "account_id")
    ? { ...response, account_id: ACCOUNT_ID }
    : response;

const isSigned = (request: IncomingMessage, url: URL) => {
  const header = (name: string) => String(request.headers[name] ?? "");
  return (
    header("x-iroha-public-key") ===
      Buffer.from(PUBLIC_KEY).toString("base64") &&
    ed25519.verify(
      Buffer.from(header("x-iroha-signature"), "base64"),
      canonicalRequestSignatureMessage({
        networkId: NETWORK_ID,
        method: request.method ?? "",
        path: url.pathname,
        query: url.searchParams,
        body: "",
        timestampMs: Number(header("x-iroha-timestamp-ms")),
        nonce: header("x-iroha-nonce"),
      }),
      PUBLIC_KEY,
    )
  );
};

describe("signed Parliament and court reads", () => {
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

  /** The bridge's reads against a loopback Torii that gives one answer. */
  const readsAnswered = async (status: number, body: unknown) => {
    const targets: string[] = [];
    const server = createServer((request, response) => {
      const url = new URL(request.url ?? "", "http://127.0.0.1");
      targets.push(`${request.method} ${url.pathname}${url.search}`);
      const signed = isSigned(request, url);
      response.writeHead(signed ? status : 401, {
        "Content-Type": "application/json",
      });
      response.end(
        JSON.stringify(
          signed
            ? body
            : { code: "canonical_authentication_required", message: "" },
        ),
      );
    });
    servers.push(server);
    await new Promise<void>((done) => server.listen(0, "127.0.0.1", done));
    const { port } = server.address() as AddressInfo;
    const keys: Buffer[] = [];
    const reads = createCivicReads(async () => {
      const privateKey = Buffer.from(PRIVATE_KEY);
      keys.push(privateKey);
      return {
        client: new ToriiClient(`http://127.0.0.1:${port}`, {
          allowInsecure: true,
          localSigningContext: new LocalSigningContext(
            NETWORK_ID,
            NETWORK_PREFIX,
          ),
        }),
        canonicalAuth: { accountId: ACCOUNT_ID, privateKey },
      };
    });
    return { reads, targets, keys };
  };

  const context = {
    toriiUrl: "",
    accountId: ACCOUNT_ID,
    networkId: NETWORK_ID.literal,
    networkPrefix: NETWORK_PREFIX,
  };
  type Reads = ReturnType<typeof createCivicReads>;
  const call = (reads: Reads, method: Method): Promise<unknown> => {
    switch (method) {
      case "listGovernanceReferendaV1":
        return reads.listReferenda(context);
      case "getCitizenshipReleaseV1":
        return reads.getCitizenshipRelease(context);
      case "listParliamentAttemptsV1":
        return reads.listParliamentAttempts(context);
      case "listAssetEscrowsV1":
        return reads.listEscrows(context);
      case "getAssetEscrowV1":
        return reads.getEscrow({ ...context, escrowId: ESCROW_ID });
      case "listCourtDisputesV1":
        return reads.listCourtDisputes({
          ...context,
          status: answerOf("docket").status as "DISPUTED",
        });
    }
  };

  it("covers the nine shared answers", () => {
    expect(FIXTURE.schema).toBe("iroha.governance.account_reads.v1");
    expect(FIXTURE.cases).toHaveLength(9);
  });

  it.each(FIXTURE.cases.map((entry) => [entry.name, entry] as const))(
    "%s arrives unchanged from its signed route",
    async (_name, entry) => {
      const response = forCaller(entry.response);
      const { reads, targets, keys } = await readsAnswered(200, response);
      await expect(call(reads, entry.client_method)).resolves.toEqual(response);
      expect(targets).toHaveLength(1);
      expect(targets[0].split("?")[0]).toBe(`GET ${entry.target}`);
      // The key is wiped after its one request.
      expect(keys.map((key) => key.equals(Buffer.alloc(32)))).toEqual([true]);
    },
  );

  it("OPEN_REFERENDUM_PROPOSAL names what holds the bond", async () => {
    const { reads } = await readsAnswered(
      200,
      forCaller(answerOf("bond_held_by_proposal")),
    );
    const release = await reads.getCitizenshipRelease(context);
    expect(release.releasable).toBe(false);
    expect(release.blockers.map((blocker) => blocker.code)).toContain(
      "OPEN_REFERENDUM_PROPOSAL",
    );
  });

  it("refuses another account's bond even on the same network", async () => {
    const other = deriveAccountAddressView({
      publicKeyHex: Buffer.from(
        ed25519.getPublicKey(Buffer.alloc(32, 9)),
      ).toString("hex"),
      networkPrefix: NETWORK_PREFIX,
      signingAlgorithm: "ed25519",
    });
    const { reads, keys } = await readsAnswered(200, {
      ...answerOf("bond_held_by_proposal"),
      account_id: other.accountId,
    });
    await expect(reads.getCitizenshipRelease(context)).rejects.toThrow(
      "Citizenship belongs to a different account.",
    );
    expect(keys[0].equals(Buffer.alloc(32))).toBe(true);
  });

  it("keeps the release decision independent of voting rights", async () => {
    const response = {
      ...forCaller(answerOf("bond_held_by_proposal")),
      is_citizen: false,
      bonded_amount: "999000",
      blockers: [],
      releasable: true,
    };
    const { reads } = await readsAnswered(200, response);
    await expect(reads.getCitizenshipRelease(context)).resolves.toEqual(
      response,
    );
  });

  it("BALLOT_CAPACITY_REACHED replaces the action of an open vote", async () => {
    const page = answerOf("own_ballot") as unknown as ReferendaPage;
    const [referendum] = page.referenda;
    Object.assign(referendum, { own_ballot: null });
    Object.assign(referendum.ballot!, {
      action: null,
      refusal: "BALLOT_CAPACITY_REACHED",
    });
    const { reads } = await readsAnswered(200, page);
    const answer = await reads.listReferenda(context);
    expect(answer).toEqual(page);
    expect(answer.referenda[0].ballot).toMatchObject({
      action: null,
      refusal: "BALLOT_CAPACITY_REACHED",
    });
  });

  it("a refusal the contract does not name is not shown as an answer", async () => {
    const page = answerOf("own_ballot") as unknown as ReferendaPage;
    Object.assign(page.referenda[0].ballot!, {
      action: null,
      refusal: "BALLOT_CAPACITY",
    });
    const { reads } = await readsAnswered(200, page);
    await expect(reads.listReferenda(context)).rejects.toThrow(/refusal/u);
  });

  it.each([...new Set(FIXTURE.cases.map((entry) => entry.client_method))])(
    "canonical_account_not_registered from %s is the first-run state",
    async (method) => {
      const { reads, targets, keys } = await readsAnswered(403, {
        code: "canonical_account_not_registered",
        message: "The signing account is not registered on this network.",
      });
      const error = await call(reads, method).catch((cause: unknown) => cause);
      expect(isAccountNotOnLedger(error)).toBe(true);
      expect(targets).toHaveLength(1);
      expect(keys.map((key) => key.equals(Buffer.alloc(32)))).toEqual([true]);
    },
  );

  it.each([
    [403, "query_validation_failed"],
    [404, "route_not_found"],
    [401, "canonical_account_not_registered"],
  ])("HTTP %i %s stays a failure", async (status, code) => {
    const { reads } = await readsAnswered(status, { code, message: "No." });
    for (const read of [
      reads.listReferenda(context),
      reads.getEscrow({ ...context, escrowId: ESCROW_ID }),
    ]) {
      const error = await read.catch((cause: unknown) => cause);
      expect(error).toBeInstanceOf(ToriiHttpError);
      expect(error).toMatchObject({ status, code });
      expect(isAccountNotOnLedger(error)).toBe(false);
    }
  });

  it("only the ledger's own refusals are ordinary answers", async () => {
    const court = await readsAnswered(403, {
      code: "court_permission_required",
      message: "No.",
    });
    await expect(
      court.reads.listCourtDisputes({ ...context, status: "DISPUTED" }),
    ).resolves.toBeNull();
    await expect(court.reads.listEscrows(context)).rejects.toBeInstanceOf(
      ToriiHttpError,
    );
    const escrow = await readsAnswered(404, {
      code: "escrow_not_found",
      message: "No.",
    });
    await expect(
      escrow.reads.getEscrow({ ...context, escrowId: ESCROW_ID }),
    ).resolves.toBeNull();
  });
});
