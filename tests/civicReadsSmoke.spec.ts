import { describe, expect, it, vi } from "vitest";
import {
  UNUSED_ESCROW_ID,
  assertReferendaActive,
  readCivicSurfaces,
  readRefusal,
} from "../scripts/e2e/civic-reads.mjs";
import { isHashLiteral } from "@/utils/irohaHash";
import {
  CASE_CODE,
  attempt,
  citizenship,
  clock,
  escrow,
  referendaPage,
} from "./helpers/civicFixtures";

class HttpError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
  ) {
    super(code);
  }
}

const options = {
  canonicalAuth: { accountId: "operator", privateKey: Buffer.alloc(32, 7) },
};
const page = (key: string, rows: unknown[] = []) => ({
  version: 1,
  clock,
  [key]: rows,
  next_cursor: null,
});
/** Refuses an unsigned read, as the SDK does before it sends anything. */
const signed = <T>(answer: () => T) =>
  vi.fn(async (...args: unknown[]) => {
    const given = args.at(-1) as { canonicalAuth?: unknown } | undefined;
    if (given?.canonicalAuth !== options.canonicalAuth)
      throw new Error("options.canonicalAuth is required");
    return answer();
  });
const client = (overrides: object = {}) => ({
  getCitizenshipReleaseV1: signed(() => citizenship("operator")),
  listGovernanceReferendaV1: signed(() => referendaPage()),
  listParliamentAttemptsV1: signed(() => page("attempts", [attempt()])),
  listAssetEscrowsV1: signed(() => page("escrows")),
  listCourtDisputesV1: signed(() => {
    throw new HttpError(403, "court_permission_required");
  }),
  getAssetEscrowV1: signed(() => null),
  ...overrides,
});

describe("live smoke of the civic reads", () => {
  const governance = { standalone_plain_ballots_supported: true };
  it.each([null, "CITIZENSHIP_REQUIRED", "ACTIVE_REFERENDUM_EXISTS"] as const)(
    "recognizes the selected module with creation refusal %s",
    (refusal) => {
      const { creation } = referendaPage([], {
        available: refusal === null,
        refusal,
        active_referendum_id:
          refusal === "ACTIVE_REFERENDUM_EXISTS" ? CASE_CODE : null,
      });
      assertReferendaActive(governance, creation);
    },
  );

  it.each(["FEATURE_NOT_ACTIVE", "PLAIN_VOTING_DISABLED"] as const)(
    "rejects an available API with an inactive feature (%s)",
    (refusal) => {
      const { creation } = referendaPage([], { available: false, refusal });
      expect(() => assertReferendaActive(governance, creation)).toThrow(
        refusal,
      );
    },
  );

  it("refuses conflicting capability and creation evidence", () => {
    expect(() =>
      assertReferendaActive(
        { standalone_plain_ballots_supported: false },
        referendaPage().creation,
      ),
    ).toThrow("disabled plain ballots");
    expect(() =>
      assertReferendaActive(
        governance,
        referendaPage([], { available: false }).creation,
      ),
    ).toThrow("inconsistent creation status");
  });

  it("signs all six reads and accepts the answers of an outsider", async () => {
    const sdk = client();
    const result = await readCivicSurfaces(sdk, options, HttpError);
    expect(result.docket).toBeNull();
    for (const read of Object.values(sdk)) expect(read).toHaveBeenCalledOnce();
    expect(sdk.getAssetEscrowV1).toHaveBeenCalledWith(
      UNUSED_ESCROW_ID,
      options,
    );
    expect(isHashLiteral(UNUSED_ESCROW_ID)).toBe(true);
  });

  it("reads an escrow of its own when it has one", async () => {
    const sdk = client({
      listAssetEscrowsV1: signed(() => page("escrows", [escrow()])),
      getAssetEscrowV1: signed(() => ({ version: 1, clock, escrow: escrow() })),
    });
    await readCivicSurfaces(sdk, options, HttpError);
    expect(sdk.getAssetEscrowV1).toHaveBeenCalledWith(CASE_CODE, options);
  });

  it("names an account that is not on the ledger, and only that", () => {
    const refusal = (status: number, code: string) =>
      readRefusal(
        "/v1/gov/capabilities",
        status,
        JSON.stringify({ code, message: "account is not registered" }),
      ).message;
    expect(refusal(403, "canonical_account_not_registered")).toContain(
      "is not on this ledger yet",
    );
    expect(refusal(403, "query_validation_failed")).toMatch(
      /^GET \/v1\/gov\/capabilities failed with HTTP 403: .*query_validation_failed/u,
    );
    expect(readRefusal("/openapi.json", 502, "<html>").message).toBe(
      "GET /openapi.json failed with HTTP 502: <html>",
    );
  });

  it.each([
    ["another refusal", new HttpError(403, "account_not_found")],
    ["a missing route", new HttpError(404, "not_found")],
  ])("fails on %s of the docket", async (_label, error) => {
    const sdk = client({
      listCourtDisputesV1: signed(() => {
        throw error;
      }),
    });
    await expect(readCivicSurfaces(sdk, options, HttpError)).rejects.toBe(
      error,
    );
  });
});
