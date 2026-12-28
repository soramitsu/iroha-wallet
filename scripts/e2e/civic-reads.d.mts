import type {
  CitizenshipRelease,
  CourtDocketPage,
  EscrowsPage,
  ParliamentAttemptsPage,
  ReferendaPage,
} from "../../src/types/parliament";

export const UNUSED_ESCROW_ID: string;

export function assertReferendaActive(
  governance: { standalone_plain_ballots_supported: boolean },
  creation: ReferendaPage["creation"],
): void;

export function readRefusal(path: string, status: number, body: string): Error;

export function readCivicSurfaces(
  client: Readonly<Record<string, (...args: never[]) => Promise<unknown>>>,
  options: Readonly<{
    canonicalAuth: Readonly<{ accountId: string; privateKey: Uint8Array }>;
    signal?: AbortSignal;
  }>,
  ToriiHttpError: new (...args: never[]) => Error,
): Promise<{
  release: CitizenshipRelease;
  referenda: ReferendaPage;
  attempts: ParliamentAttemptsPage;
  escrows: EscrowsPage;
  docket: CourtDocketPage | null;
}>;
