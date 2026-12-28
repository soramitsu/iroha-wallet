import type { GovernanceCapabilitiesV1 } from "../../src/types/iroha";
import type {
  CitizenshipRelease,
  EscrowCase,
  LedgerClock,
  ParliamentAttempt,
  Referendum,
  ReferendaPage,
  ReferendumPolicy,
} from "../../src/types/parliament";

export const XOR = "6TEAJqbb8oEPmLncoNiMRbLEK6tw";
export const CASE_CODE =
  "hash:A8437843CAD2EE173A11262B43DD08E2493D94DE930CBEBBD5ED4581BFD874BB#FBE6";
export const SECOND_CASE_CODE =
  "hash:03ED4D2ED1D9160422AD95277264091D3C2D836F38E632294D9065551E7CA2B7#1750";
export const EVIDENCE =
  "hash:C801DA02FC60EC43AF6A4D2D8212E811DAFD993448D42EEE3B49C4EF20A40363#E35B";

export const clock: LedgerClock = {
  current_height: "22560",
  current_block_timestamp_ms: "1766620800000",
  target_block_time_ms: "1000",
};

export const policy: ReferendumPolicy = {
  asset_definition_id: XOR,
  asset_scale: 18,
  conviction_step_blocks: "1200",
  max_conviction: "6",
  approval_threshold_numerator: "1",
  approval_threshold_denominator: "2",
  minimum_turnout: "1",
  minimum_bond: "150",
  bond_escrow_account: "escrow-account",
  slash_receiver_account: "treasury-account",
};

export const governanceCapabilities = (
  networkId: string,
  networkPrefix: number,
): GovernanceCapabilitiesV1 => ({
  schema: "iroha.governance.capabilities.v1",
  version: 1,
  networkId,
  currentHeight: "22560",
  networkPrefix,
  abiVersion: 1,
  dataModelVersion: 5,
  proposalBackedReferendumBallotsSupported: false,
  standalonePlainBallotsSupported: true,
  standaloneZkBallotsSupported: false,
  citizenshipAssetId: XOR,
  citizenshipBondAmount: "1000000",
  citizenshipEscrowAccount: "escrow-account",
  votingAssetId: XOR,
  minBondAmount: "150",
  bondEscrowAccount: "escrow-account",
  minEnactmentDelay: "50",
  invitationPhaseBlocks: "600",
  targetBodySizes: { rules_committee: "5", policy_jury: "21" },
  supportedProposalKinds: ["RUNTIME_UPGRADE"],
  supportedRoutes: ["/v1/gov/capabilities", "/v1/gov/referenda"],
});

export const citizenship = (
  accountId: string,
  overrides: Partial<CitizenshipRelease> = {},
): CitizenshipRelease => ({
  version: 1,
  clock,
  account_id: accountId,
  is_citizen: true,
  bonded_amount: "1000000",
  releasable: true,
  blockers: [],
  blockers_truncated: false,
  ...overrides,
});

export const visitor = (accountId: string): CitizenshipRelease =>
  citizenship(accountId, {
    is_citizen: false,
    bonded_amount: null,
    releasable: false,
  });

export const referendum = (
  overrides: Partial<Referendum> = {},
): Referendum => ({
  referendum_id: "park-lights-2026",
  origin: "CITIZEN",
  mode: "PLAIN",
  status: "OPEN",
  start_height: "22500",
  end_height: "26099",
  proposal: {
    proposer: "proposer-account",
    title: "Keep the park lights on",
    question: "Should the park lights stay on until midnight?",
    details_digest: null,
    created_at_height: "22440",
  },
  policy,
  tally: {
    approve: "48989794854",
    reject: "24494897427",
    abstain: "4898979485",
    ballots: "4",
  },
  decision: null,
  own_ballot: null,
  ballot: {
    action: "CAST_PLAIN_BALLOT",
    refusal: null,
    minimum_amount: "150",
    minimum_duration_blocks: "3600",
  },
  ...overrides,
});

export const referendaPage = (
  referenda: Referendum[] = [referendum()],
  creation: Partial<ReferendaPage["creation"]> = {},
): ReferendaPage => ({
  version: 1,
  clock,
  creation: {
    available: true,
    refusal: null,
    active_referendum_id: null,
    earliest_start_height: "22611",
    latest_start_height: "26161",
    minimum_window_blocks: "50",
    maximum_window_blocks: "3600",
    title_max_bytes: 160,
    question_max_bytes: 2000,
    ...creation,
  },
  referenda,
  next_cursor: null,
});

const id = (digit: string) => digit.repeat(64);
export const ATTEMPT_ID = id("1");
export const ELECTION_ID = id("5");
export const BODY_ID = id("3");
export const ASSIGNMENT_ID = id("4");

export const attempt = (
  overrides: Partial<ParliamentAttempt> = {},
): ParliamentAttempt => ({
  governance_attempt_id: ATTEMPT_ID,
  proposal_content_id: id("2"),
  proposal_kind: "RUNTIME_UPGRADE",
  proposer: "proposer-account",
  sequence: 0,
  risk_tier: "CONSTITUTIONAL",
  stage: "RULES",
  status: "ACTIVE",
  terminal_height: null,
  bodies: [
    {
      body: "rules-committee",
      decision_mode: "PUBLIC_FINDING",
      body_status: "DELIBERATING",
      deliberation_phase: "REFLECTION",
    },
  ],
  own_seats: [],
  own_invitations: [],
  actions: [],
  ...overrides,
});

export const invitedAttempt = (): ParliamentAttempt =>
  attempt({
    own_invitations: [
      {
        body: "rules-committee",
        election_attempt_id: ELECTION_ID,
        rank: "PRIMARY",
        response: null,
        close_height: "23000",
      },
    ],
    actions: [
      {
        kind: "RECORD_INVITATION_RESPONSE",
        body: "rules-committee",
        election_attempt_id: ELECTION_ID,
        body_instance_id: null,
        assignment_id: null,
        ballot_attempt_id: null,
        deadline_height: "23000",
      },
    ],
  });

/** A seat in a private ballot, which this wallet can show but not serve. */
export const privateBallotAttempt = (): ParliamentAttempt =>
  attempt({
    stage: "POLICY_JURY",
    bodies: [
      {
        body: "policy-jury",
        decision_mode: "HIDDEN_BINDING_BALLOT",
        body_status: "BALLOTING",
        deliberation_phase: null,
      },
    ],
    own_seats: [
      {
        body: "policy-jury",
        body_instance_id: BODY_ID,
        assignment_id: ASSIGNMENT_ID,
        absent: false,
        endorsed_result_root: null,
      },
    ],
    actions: (
      ["REGISTER_BALLOT_PARTICIPANT", "RECORD_BALLOT_DROPOUT"] as const
    ).map((kind) => ({
      kind,
      body: "policy-jury",
      election_attempt_id: null,
      body_instance_id: BODY_ID,
      assignment_id: ASSIGNMENT_ID,
      ballot_attempt_id: id("6"),
      deadline_height: "24900",
    })),
  });

export const seatedAttempt = (): ParliamentAttempt =>
  attempt({
    own_seats: [
      {
        body: "rules-committee",
        body_instance_id: BODY_ID,
        assignment_id: ASSIGNMENT_ID,
        absent: false,
        endorsed_result_root: null,
      },
    ],
    actions: [
      {
        kind: "RECORD_ATTEMPT_ABSENCE",
        body: "rules-committee",
        election_attempt_id: null,
        body_instance_id: BODY_ID,
        assignment_id: ASSIGNMENT_ID,
        ballot_attempt_id: null,
        deadline_height: "24900",
      },
      {
        kind: "ENDORSE_PUBLIC_FINDING",
        body: "rules-committee",
        election_attempt_id: null,
        body_instance_id: BODY_ID,
        assignment_id: null,
        ballot_attempt_id: null,
        deadline_height: "24900",
      },
    ],
  });

export const escrow = (overrides: Partial<EscrowCase> = {}): EscrowCase => ({
  escrow_id: CASE_CODE,
  kind: "MARKETPLACE",
  status: "OPEN",
  seller: "seller-account",
  buyer: null,
  asset_definition_id: XOR,
  amount: "100",
  remaining_amount: "100",
  custody: "custody-account",
  release_authority: null,
  expires_at_ms: null,
  condition_count: 0,
  evidence_hashes: [],
  created_at_ms: "1766600000000",
  accepted_at_ms: null,
  payment_sent_at_ms: null,
  disputed_at_ms: null,
  closed_at_ms: null,
  resolution: null,
  caller_role: null,
  actions: ["ACCEPT_ASSET_ESCROW"],
  ...overrides,
});

export const disputedEscrow = (
  overrides: Partial<EscrowCase> = {},
): EscrowCase =>
  escrow({
    status: "DISPUTED",
    buyer: "buyer-account",
    accepted_at_ms: "1766600100000",
    payment_sent_at_ms: "1766600200000",
    disputed_at_ms: "1766600300000",
    evidence_hashes: [EVIDENCE],
    actions: [],
    ...overrides,
  });
