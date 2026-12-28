import { useCivicContext } from "@/composables/useCivicContext";
import { ballotReleaseHeight } from "@/utils/convictionVoting";
import type {
  BallotChoice,
  CivicAction,
  PreparedCivicAction,
  EscrowStatus,
  LedgerClock,
  ReferendumStatus,
} from "@/types/parliament";
import type { UiTone } from "@/types/ui";

export interface CivicReviewLine {
  label: string;
  value: string;
  /** The exact ledger value behind a friendlier one. */
  detail?: string;
  monospace?: boolean;
  /** Free text that needs the full width. */
  long?: boolean;
}

/** What signing does to the person: gives something up, binds them, or neither. */
export type CivicActionWeight = "gives-up" | "final" | "plain";

const ACTION_WEIGHT: Record<CivicAction["kind"], CivicActionWeight> = {
  citizenship_bond: "plain",
  citizenship_release: "gives-up",
  referendum_create: "final",
  ballot_cast: "final",
  ballot_raise: "plain",
  invitation_respond: "plain",
  absence_record: "gives-up",
  finding_endorse: "final",
  escrow_open: "plain",
  escrow_accept: "plain",
  escrow_payment_sent: "final",
  escrow_release: "final",
  escrow_cancel: "final",
  dispute_open: "final",
  dispute_rule: "final",
};

export const civicActionWeight = (action: CivicAction): CivicActionWeight =>
  action.kind === "invitation_respond" && action.decision === "Decline"
    ? "gives-up"
    : ACTION_WEIGHT[action.kind];

/** Plain-language names, consequences and review lines for every civic action. */
export const useCivicActionCopy = () => {
  const {
    t,
    amount,
    count,
    shortId,
    blocksDuration,
    blockLabel,
    heightDate,
    aboutHeight,
  } = useCivicContext();

  const choiceLabel = (choice: BallotChoice): string =>
    ({ AYE: t("Aye"), NAY: t("Nay"), ABSTAIN: t("Abstain") })[choice];

  const referendumStatus = (
    status: ReferendumStatus,
  ): { label: string; tone: UiTone } =>
    ({
      PROPOSED: { label: t("Opens soon"), tone: "neutral" as const },
      OPEN: { label: t("Voting open"), tone: "accent" as const },
      CLOSED: { label: t("Closed"), tone: "neutral" as const },
    })[status];

  const escrowStatus = (
    status: EscrowStatus,
  ): { label: string; tone: UiTone } =>
    ({
      OPEN: { label: t("Waiting for buyer"), tone: "neutral" as const },
      ACCEPTED: { label: t("Waiting for payment"), tone: "accent" as const },
      PAYMENT_SENT: { label: t("Payment sent"), tone: "accent" as const },
      RELEASED: { label: t("Paid to buyer"), tone: "success" as const },
      CANCELLED: { label: t("Cancelled"), tone: "neutral" as const },
      DISPUTED: { label: t("In court"), tone: "warning" as const },
      RESOLVED: { label: t("Decided"), tone: "success" as const },
      LOCKED: { label: t("Locked"), tone: "neutral" as const },
      DRAWN_DOWN: { label: t("Paid out"), tone: "success" as const },
      EXPIRED: { label: t("Expired"), tone: "neutral" as const },
    })[status];

  /** Capabilities write `rules_committee`; attempts write `rules-committee`. */
  const bodyLabel = (body: string): string =>
    (
      ({
        "rules-committee": t("Rules Committee"),
        "agenda-council": t("Agenda Council"),
        "interest-panel": t("Interest Panel"),
        "review-panel": t("Review Panel"),
        "coordination-council": t("Coordination Council"),
        "mpc-committee": t("Key Committee"),
        "fma-committee": t("Finance Committee"),
        "oversight-committee": t("Oversight Committee"),
        "policy-jury": t("Policy Jury"),
        "confirmation-jury": t("Confirmation Jury"),
      }) as Record<string, string>
    )[body.replaceAll("_", "-")] ?? body;

  const stageLabel = (stage: string): string =>
    (
      ({
        QUALIFICATION: t("Checking the proposal"),
        RULES: t("Rules Committee"),
        AGENDA: t("Agenda Council"),
        INTEREST: t("Interest Panel"),
        REVIEW: t("Review Panel"),
        COORDINATION: t("Coordination Council"),
        MPC: t("Key Committee"),
        FMA: t("Finance Committee"),
        OVERSIGHT: t("Oversight Committee"),
        POLICY_JURY: t("Policy Jury"),
        CONFIRMATION_JURY: t("Confirmation Jury"),
        CERTIFICATION: t("Certifying the result"),
        ENACTMENT: t("Taking effect"),
      }) as Record<string, string>
    )[stage] ?? stage;

  const attemptStatus = (status: string): { label: string; tone: UiTone } =>
    (
      ({
        ACTIVE: { label: t("In progress"), tone: "neutral" },
        CERTIFIED: { label: t("Certified"), tone: "success" },
        REJECTED: { label: t("Rejected"), tone: "danger" },
        ENACTED: { label: t("In effect"), tone: "success" },
        SUPERSEDED: { label: t("Replaced"), tone: "neutral" },
        EXECUTION_FAILED: { label: t("Failed"), tone: "danger" },
      }) as Record<string, { label: string; tone: UiTone }>
    )[status] ?? { label: status, tone: "neutral" };

  /** What a body is doing now, in the words of its members. */
  const bodyStatus = (status: string | null, phase: string | null): string => {
    if (status === null) return t("Not started");
    const phases: Record<string, string> = {
      ORIENTATION: t("Getting to know the proposal"),
      EVIDENCE: t("Collecting evidence"),
      QUESTIONS: t("Asking questions"),
      RESPONSES: t("Reading the answers"),
      DELIBERATION: t("Discussing"),
      REFLECTION: t("Thinking it over"),
      VOTE: t("Agreeing on a finding"),
    };
    if (status === "DELIBERATING" && phase !== null) {
      return phases[phase] ?? t("Discussing");
    }
    return (
      (
        {
          AWAITING_SORTITION: t("Waiting for the draw"),
          ACCEPTING_INVITATIONS: t("Members are being invited"),
          ROSTER_SEALED: t("Members are confirmed"),
          DELIBERATING: t("Discussing"),
          BALLOTING: t("Voting in private"),
          APPROVED: t("Approved"),
          REJECTED: t("Not approved"),
          NO_QUORUM: t("Too few members took part"),
          NO_RESULT: t("Ended without a result"),
          SUPERSEDED: t("Replaced"),
        } as Record<string, string>
      )[status] ?? status
    );
  };

  /** Proposal kinds are an open ledger inventory; an unknown one stays as words. */
  const proposalKind = (kind: string): string => {
    const known: Record<string, string> = {
      DEPLOY_CONTRACT: t("New smart contract"),
      RUNTIME_UPGRADE: t("Network upgrade"),
      SCCP_ROUTE_GOVERNANCE: t("Bridge route change"),
      VALIDATION_FEE_POLICY: t("Validator fee rules"),
      VALIDATION_FEE_PAYOUT_LIFECYCLE: t("Validator fee payouts"),
      MUSUBI_REGISTRY_GOVERNANCE: t("Software package registry"),
      SORAFS_PROVIDER_GOVERNANCE: t("File storage providers"),
      CONTRACT_LIFECYCLE_GOVERNANCE: t("Smart contract change"),
      CONTRACT_EMERGENCY_HOLD: t("Emergency stop of a smart contract"),
      GLOBAL_DATA_TRIGGER_PERMISSION_GOVERNANCE: t(
        "Permission for automatic actions",
      ),
    };
    const words = kind.toLowerCase().replaceAll("_", " ");
    return known[kind] ?? words.charAt(0).toUpperCase() + words.slice(1);
  };

  /** The one consequence a person must know before signing. */
  const consequence = (action: CivicAction): string => {
    switch (action.kind) {
      case "citizenship_bond":
        return t(
          "Your bond stays yours. It is locked while you are a citizen and returned in full when you leave.",
        );
      case "citizenship_release":
        return t(
          "Your full bond returns to this wallet. You can no longer vote or serve until you join again.",
        );
      case "referendum_create":
        return t(
          "The question and its dates cannot be changed after this. Your bond stays locked until voting closes, so you cannot leave Parliament or publish another question before that.",
        );
      case "ballot_cast":
        return t(
          "Your choice is final. You can add funds or time later, but you cannot change sides.",
        );
      case "ballot_raise":
        return t(
          "Your choice stays the same. Your vote gets stronger and cannot be reduced later.",
        );
      case "invitation_respond":
        return action.decision === "Accept"
          ? t(
              "You agree to serve until this body finishes. Your citizenship bond stays locked until then.",
            )
          : t("You give up this seat. Another citizen may be asked instead.");
      case "absence_record":
        return t(
          "You will not take part in this decision, and you cannot return to it. Your seat still counts toward the number needed.",
        );
      case "finding_endorse":
        return t(
          "You confirm that this body reached this result. Your account is recorded with it.",
        );
      case "escrow_open":
        return t(
          "The funds are locked on the ledger. Anyone who has the case code can accept, so send it only to your buyer.",
        );
      case "escrow_accept":
        return t(
          "You become the buyer. Pay the seller as you agreed, then mark the payment as sent.",
        );
      case "escrow_payment_sent":
        return t(
          "Do this only after you have really paid. The seller can no longer cancel.",
        );
      case "escrow_release":
        return t(
          "The locked funds go to the buyer right away. Do this only after the payment has arrived.",
        );
      case "escrow_cancel":
        return t(
          "The locked funds return to you and this case closes. Do not cancel if the buyer may have paid already.",
        );
      case "dispute_open":
        return t(
          "The funds stay locked until a court decides. Nobody can release or cancel them before that.",
        );
      case "dispute_rule":
        return t(
          "Both sides are paid right away and the case closes. This decision cannot be changed.",
        );
    }
  };

  /** What happens now that the ledger has recorded the action. */
  const nextStep = (action: CivicAction): string => {
    switch (action.kind) {
      case "citizenship_bond":
        return action.currentAmount === "0"
          ? t("Welcome. You can now vote and propose questions.")
          : t(
              "Your bond is complete again. You can vote and propose questions.",
            );
      case "citizenship_release":
        return t(
          "Your bond is back in this wallet. You can join again at any time.",
        );
      case "referendum_create":
        return t(
          "Your question is published. Citizens can vote as soon as voting opens.",
        );
      case "ballot_cast":
      case "ballot_raise":
        return t(
          "Your vote is counted. The result is recorded when voting closes.",
        );
      case "invitation_respond":
        return action.decision === "Accept"
          ? t(
              "Your answer is recorded. The body forms when the invitations close.",
            )
          : t("Your answer is recorded. You do not need to do anything else.");
      case "absence_record":
        return t(
          "Your absence is recorded. You do not need to do anything else.",
        );
      case "finding_endorse":
        return t(
          "Your endorsement is recorded. The body decides when enough members endorse the same file.",
        );
      case "escrow_open":
        return t("Send this case code to your buyer so they can accept.");
      case "escrow_accept":
        return t(
          "You are the buyer now. Pay the seller as you agreed, then mark the payment as sent.",
        );
      case "escrow_payment_sent":
        return t(
          "The seller now checks that the payment arrived and releases the funds.",
        );
      case "escrow_release":
        return t("The buyer has the funds. This sale is finished.");
      case "escrow_cancel":
        return t("The funds are back in this wallet. This sale is finished.");
      case "dispute_open":
        return t(
          "A court member now decides. Keep the original files, because only they match the record.",
        );
      case "dispute_rule":
        return t(
          "Both sides are paid. They can both see your decision in the case.",
        );
    }
  };

  const evidenceLine = (hashes: readonly string[]): CivicReviewLine => ({
    label: t("Evidence files"),
    value: count(String(hashes.length)),
  });
  const caseLine = (escrowId: string): CivicReviewLine => ({
    label: t("Case code"),
    value: shortId(escrowId),
    monospace: true,
  });

  const referendumLine = (referendumId: string): CivicReviewLine => ({
    label: t("Vote reference"),
    value: referendumId,
    monospace: true,
  });
  /** A lock is counted from the block that records it, so its end is estimated. */
  const lockLines = (
    blocks: string,
    nextBlockHeight: PreparedCivicAction["observation"]["nextBlockHeight"],
    clock: LedgerClock | null,
  ): CivicReviewLine[] => {
    const exact = t("{count} blocks, counted from when it is recorded", {
      count: count(blocks),
    });
    if (!clock) return [{ label: t("Lock length"), value: exact }];
    const unlocks = ballotReleaseHeight(BigInt(nextBlockHeight), blocks);
    return [
      {
        label: t("Lock length"),
        value: t("About {time}", {
          time: blocksDuration(BigInt(blocks), clock),
        }),
        detail: exact,
      },
      {
        label: t("Unlocks"),
        value: aboutHeight(unlocks, clock) || heightDate(unlocks, clock),
      },
    ];
  };
  const heightLine = (
    label: string,
    height: string,
    clock: LedgerClock | null,
  ): CivicReviewLine => ({
    label,
    value: blockLabel(height),
    detail: clock ? aboutHeight(height, clock) : "",
  });
  const amountLine = (
    label: string,
    quantity: string,
    assetDefinitionId: string,
  ): CivicReviewLine => ({ label, value: amount(quantity, assetDefinitionId) });

  /**
   * What the signed instruction contains, line by line. The clock only adds
   * estimated times next to the exact blocks.
   */
  const reviewLines = (
    { action, debit, observation }: PreparedCivicAction,
    clock: LedgerClock | null = null,
  ): CivicReviewLine[] => {
    /** A raise signs the new total, but only the difference leaves the wallet. */
    const addedLines = debit
      ? [
          amountLine(
            t("Added from this wallet now"),
            debit.quantity,
            debit.assetDefinitionId,
          ),
        ]
      : [];
    switch (action.kind) {
      case "citizenship_bond":
        return action.currentAmount === "0"
          ? [
              amountLine(
                t("Citizenship bond"),
                action.amount,
                action.assetDefinitionId,
              ),
            ]
          : [
              amountLine(
                t("Bond held now"),
                action.currentAmount,
                action.assetDefinitionId,
              ),
              ...addedLines,
              amountLine(
                t("New total bond"),
                action.amount,
                action.assetDefinitionId,
              ),
            ];
      case "citizenship_release":
        return [];
      case "referendum_create":
        return [
          { label: t("Title"), value: action.title, long: true },
          { label: t("Question"), value: action.question, long: true },
          heightLine(t("Voting opens"), action.startHeight, clock),
          heightLine(t("Voting closes"), action.endHeight, clock),
        ];
      case "ballot_cast":
        return [
          { label: t("Your vote"), value: choiceLabel(action.choice) },
          amountLine(
            t("Locked with your vote"),
            action.amount,
            action.assetDefinitionId,
          ),
          ...lockLines(
            action.durationBlocks,
            observation.nextBlockHeight,
            clock,
          ),
          referendumLine(action.referendumId),
        ];
      case "ballot_raise":
        return [
          ...addedLines,
          amountLine(
            t("New total lock"),
            action.amount,
            action.assetDefinitionId,
          ),
          ...lockLines(
            action.durationBlocks,
            observation.nextBlockHeight,
            clock,
          ),
          referendumLine(action.referendumId),
        ];
      case "invitation_respond":
        return [
          { label: t("Body"), value: bodyLabel(action.body) },
          {
            label: t("Your answer"),
            value: action.decision === "Accept" ? t("Accept") : t("Decline"),
          },
        ];
      case "absence_record":
        return [
          {
            label: t("Seat"),
            value: shortId(action.assignmentId),
            monospace: true,
          },
        ];
      case "finding_endorse":
        return [
          {
            label: t("Result reference"),
            value: action.resultRoot,
            monospace: true,
            long: true,
          },
        ];
      case "escrow_open":
        return [
          amountLine(
            t("Locked amount"),
            action.amount,
            action.assetDefinitionId,
          ),
        ];
      case "dispute_open":
        return [caseLine(action.escrowId), evidenceLine(action.evidenceHashes)];
      case "dispute_rule":
        return [
          amountLine(
            t("Buyer receives"),
            action.buyerAmount,
            action.assetDefinitionId,
          ),
          amountLine(
            t("Seller receives"),
            action.sellerAmount,
            action.assetDefinitionId,
          ),
          evidenceLine(action.evidenceHashes),
          caseLine(action.escrowId),
        ];
      default:
        return [caseLine(action.escrowId)];
    }
  };

  return {
    bodyLabel,
    stageLabel,
    attemptStatus,
    bodyStatus,
    proposalKind,
    choiceLabel,
    referendumStatus,
    escrowStatus,
    consequence,
    nextStep,
    reviewLines,
  };
};
