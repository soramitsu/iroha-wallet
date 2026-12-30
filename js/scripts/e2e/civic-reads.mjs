import assert from "node:assert/strict";
import { isAccountNotRegistered } from "../../electron/ledgerAccount.ts";

/** No ledger holds this escrow: the ID is the hash of the text "iroha wallet read check". */
export const UNUSED_ESCROW_ID =
  "hash:6085A117035FBA89466FB0BE1461E62898C9217255B296DCFAEA58004C7F1BFD#4742";

// Core checks runtime selection and plain voting before account eligibility.
// A registered non-citizen can therefore confirm activation without a bond.
export function assertReferendaActive(governance, creation) {
  assert.equal(
    governance.standalone_plain_ballots_supported,
    true,
    "TAIRA has disabled plain ballots.",
  );
  assert.ok(
    (creation.available === true && creation.refusal === null) ||
      (creation.available === false &&
        (creation.refusal === "CITIZENSHIP_REQUIRED" ||
          creation.refusal === "ACTIVE_REFERENDUM_EXISTS")),
    `Cannot confirm citizen referendum activation (${creation.refusal ?? "inconsistent creation status"}).`,
  );
}

const errorCode = (body) => {
  try {
    return JSON.parse(body)?.code;
  } catch {
    return undefined;
  }
};

/** Say what a refused read means for the operator of the live gate. */
export const readRefusal = (path, status, body) =>
  new Error(
    isAccountNotRegistered({ status, code: errorCode(body) })
      ? `GET ${path}: E2E_ACCOUNT_ID is not on this ledger yet. Signed reads need a registered account, so use one that has already received funds there.`
      : `GET ${path} failed with HTTP ${status}${body ? `: ${body.slice(0, 320)}` : ""}`,
  );

/**
 * Read all six signed Parliament and court surfaces for one account.
 *
 * The SDK takes the signer of these reads per call and never falls back to the
 * client's own. Two refusals are answers in themselves: an account outside the
 * court gets no docket, and nobody gets an escrow that does not exist.
 */
export const readCivicSurfaces = async (client, options, ToriiHttpError) => {
  const [release, referenda, attempts, escrows, docket] = await Promise.all([
    client.getCitizenshipReleaseV1(options),
    client.listGovernanceReferendaV1({ ...options, limit: 1 }),
    client.listParliamentAttemptsV1({ ...options, limit: 1 }),
    client.listAssetEscrowsV1({ ...options, limit: 1 }),
    client.listCourtDisputesV1({ ...options, limit: 1 }).catch((error) => {
      if (
        error instanceof ToriiHttpError &&
        error.status === 403 &&
        error.code === "court_permission_required"
      )
        return null;
      throw error;
    }),
  ]);
  assert.equal(release.account_id, options.canonicalAuth.accountId);
  for (const page of [release, referenda, attempts, escrows, docket])
    if (page) assert.equal(page.version, 1);

  const ownId = escrows.escrows[0]?.escrow_id ?? null;
  const single = await client.getAssetEscrowV1(
    ownId ?? UNUSED_ESCROW_ID,
    options,
  );
  assert.equal(single?.escrow.escrow_id ?? null, ownId);
  return { release, referenda, attempts, escrows, docket };
};
