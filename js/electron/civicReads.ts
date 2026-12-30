import { ToriiHttpError, type ToriiClient } from "@iroha/iroha-js";
import type {
  CitizenshipRelease,
  CivicReadContext,
  CourtDocketPage,
  DocketStatus,
  EscrowRead,
  EscrowsPage,
  ParliamentAttemptsPage,
  ReferendaPage,
} from "../src/types/parliament";
import { accountNotOnLedgerError } from "../src/utils/ledgerAccount";
import { isAccountNotRegistered } from "./ledgerAccount";

/** The largest page Torii serves, so an open vote is found in few requests. */
const CIVIC_PAGE_LIMIT = 50;

type SignedReader = {
  client: ToriiClient;
  canonicalAuth: { accountId: string; privateKey: Buffer };
};
type Page = CivicReadContext & { cursor?: string };

/**
 * The six signed Parliament and court reads of the preload bridge.
 *
 * `resolveReader` verifies the endpoint identity and resolves the key; the key
 * is wiped after its one request. The SDK validates every answer.
 */
export const createCivicReads = (
  resolveReader: (input: CivicReadContext) => Promise<SignedReader>,
) => {
  const read = async <T>(
    input: CivicReadContext,
    request: (reader: SignedReader) => Promise<T>,
  ): Promise<T> => {
    const reader = await resolveReader(input);
    try {
      return await request(reader);
    } catch (error) {
      throw error instanceof ToriiHttpError && isAccountNotRegistered(error)
        ? accountNotOnLedgerError()
        : error;
    } finally {
      reader.canonicalAuth.privateKey.fill(0);
    }
  };

  return {
    getCitizenshipRelease: (
      input: CivicReadContext,
    ): Promise<CitizenshipRelease> =>
      read(input, async ({ client, canonicalAuth }) => {
        const release = await client.getCitizenshipReleaseV1({ canonicalAuth });
        if (release.account_id !== canonicalAuth.accountId) {
          throw new Error("Citizenship belongs to a different account.");
        }
        return release;
      }),
    listReferenda: ({ cursor, ...input }: Page): Promise<ReferendaPage> =>
      read(input, ({ client, canonicalAuth }) =>
        client.listGovernanceReferendaV1({
          canonicalAuth,
          cursor,
          limit: CIVIC_PAGE_LIMIT,
        }),
      ),
    listParliamentAttempts: ({
      cursor,
      ...input
    }: Page): Promise<ParliamentAttemptsPage> =>
      read(input, ({ client, canonicalAuth }) =>
        client.listParliamentAttemptsV1({
          canonicalAuth,
          cursor,
          limit: CIVIC_PAGE_LIMIT,
        }),
      ),
    listEscrows: ({ cursor, ...input }: Page): Promise<EscrowsPage> =>
      read(input, ({ client, canonicalAuth }) =>
        client.listAssetEscrowsV1({
          canonicalAuth,
          cursor,
          limit: CIVIC_PAGE_LIMIT,
        }),
      ),
    getEscrow: ({
      escrowId,
      ...input
    }: CivicReadContext & { escrowId: string }): Promise<EscrowRead | null> =>
      read(input, ({ client, canonicalAuth }) =>
        client.getAssetEscrowV1(escrowId, { canonicalAuth }),
      ),
    listCourtDisputes: ({
      status,
      cursor,
      ...input
    }: Page & { status: DocketStatus }): Promise<CourtDocketPage | null> =>
      read(input, async ({ client, canonicalAuth }) => {
        try {
          return await client.listCourtDisputesV1({
            canonicalAuth,
            status,
            cursor,
            limit: CIVIC_PAGE_LIMIT,
          });
        } catch (error) {
          // Not holding the court permission is an ordinary answer, not a fault.
          if (
            error instanceof ToriiHttpError &&
            error.status === 403 &&
            error.code === "court_permission_required"
          )
            return null;
          throw error;
        }
      }),
  };
};
