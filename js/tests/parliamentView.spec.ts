import { flushPromises, type VueWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import ParliamentView from "@/views/ParliamentView.vue";
import { useCivicActionStore } from "@/stores/civicAction";
import type { EndpointFeature } from "@/types/endpointInspection";
import type { GovernanceCapabilitiesV1 } from "@/types/iroha";
import type { BallotRules, CivicAction } from "@/types/parliament";
import {
  ASSIGNMENT_ID,
  ATTEMPT_ID,
  BODY_ID,
  ELECTION_ID,
  XOR,
  attempt,
  citizenship,
  clock,
  governanceCapabilities,
  invitedAttempt,
  policy,
  privateBallotAttempt,
  referendaPage,
  referendum,
  seatedAttempt,
  visitor,
} from "./helpers/civicFixtures";
import {
  NETWORK_ID,
  NETWORK_PREFIX,
  SECOND_NETWORK_ID,
  account,
  dialogText,
  finalized,
  holdings,
  inspection,
  mountCivicPage,
  preparedReview,
  press,
  readContext,
  reviewContext,
  screen,
} from "./helpers/civicPage";
import { ACCOUNT_ID } from "./helpers/singleAccountBridge";
import { accountNotOnLedgerError } from "@/utils/ledgerAccount";

const bridge = vi.hoisted(() => ({
  getGovernanceCapabilities: vi.fn(),
  getCitizenshipRelease: vi.fn(),
  listReferenda: vi.fn(),
  listParliamentAttempts: vi.fn(),
  fetchAccountAssets: vi.fn(),
  getPendingCivicAction: vi.fn(),
  prepareCivicAction: vi.fn(),
  confirmCivicAction: vi.fn(),
  cancelCivicAction: vi.fn(),
}));
vi.mock("@/services/iroha", async () => ({
  ...(await import("./helpers/singleAccountBridge")).singleAccountBridge,
  ...bridge,
}));

const deferred = () => {
  let resolve!: (value: unknown) => void;
  const promise = new Promise<unknown>((done) => {
    resolve = done;
  });
  return { promise, resolve };
};

const attemptsPage = (
  ...attempts: ReturnType<typeof attempt>[]
): Awaited<ReturnType<typeof bridge.listParliamentAttempts>> => ({
  version: 1,
  clock,
  attempts,
  next_cursor: null,
});

describe("ParliamentView", () => {
  let wrapper: VueWrapper | null = null;

  beforeEach(() => {
    localStorage.clear();
    Object.values(bridge).forEach((mock) => mock.mockReset());
    bridge.getGovernanceCapabilities.mockResolvedValue(
      governanceCapabilities(NETWORK_ID, NETWORK_PREFIX),
    );
    bridge.getCitizenshipRelease.mockResolvedValue(citizenship(ACCOUNT_ID));
    bridge.listReferenda.mockResolvedValue(referendaPage());
    bridge.listParliamentAttempts.mockResolvedValue(attemptsPage());
    bridge.fetchAccountAssets.mockResolvedValue(holdings("2450.75"));
    bridge.getPendingCivicAction.mockResolvedValue(null);
    bridge.prepareCivicAction.mockImplementation(async (input) =>
      preparedReview(input),
    );
    bridge.confirmCivicAction.mockResolvedValue(finalized());
  });
  afterEach(() => {
    wrapper?.unmount();
    wrapper = null;
    vi.useRealTimers();
  });

  const open = async (
    options: {
      activeAccount?: typeof account | null;
      features?: EndpointFeature[];
      accessMode?: "read-write" | "read-only";
    } = {},
  ) => {
    const page = await mountCivicPage(ParliamentView, {
      activeAccount: options.activeAccount,
      endpoint: inspection(
        options.features ?? ["governanceWrites"],
        options.accessMode,
      ),
    });
    wrapper = page.wrapper;
    return page;
  };
  const preparedAction = (): CivicAction =>
    bridge.prepareCivicAction.mock.calls[0]?.[0].action;

  it("reads the ledger for the exact wallet and network", async () => {
    await open();
    for (const read of [
      bridge.getGovernanceCapabilities,
      bridge.getCitizenshipRelease,
    ]) {
      expect(read).toHaveBeenCalledExactlyOnceWith(readContext);
    }
    expect(bridge.listReferenda).toHaveBeenCalledExactlyOnceWith({
      ...readContext,
      cursor: undefined,
    });
    expect(screen().text()).toContain("You have a voice in Parliament");
    expect(screen().text()).toContain("Keep the park lights on");
    expect(screen().text()).toContain("On track to be approved");
  });

  it.each([
    ["no wallet", null],
    ["no stored key", { ...account, hasStoredSecret: false }],
  ])("sends no signed read with %s", async (_label, activeAccount) => {
    await open({ activeAccount });
    expect(bridge.getGovernanceCapabilities).not.toHaveBeenCalled();
    expect(bridge.listReferenda).not.toHaveBeenCalled();
    expect(bridge.fetchAccountAssets).not.toHaveBeenCalled();
    expect(screen().text()).toContain("Create or restore a wallet first.");
  });

  it.each([
    [
      "NetworkId",
      governanceCapabilities(SECOND_NETWORK_ID, NETWORK_PREFIX),
      "Governance NetworkId does not match the active wallet connection.",
    ],
    [
      "network prefix",
      governanceCapabilities(NETWORK_ID, 42),
      "Active session context mismatch",
    ],
  ])("refuses capabilities with another %s", async (_label, value, message) => {
    bridge.getGovernanceCapabilities.mockResolvedValue(value);
    await open();
    expect(screen().get('[data-testid="parliament-error"]').text()).toContain(
      message,
    );
    expect(screen().find('[data-testid="citizenship-join"]').exists()).toBe(
      false,
    );
  });

  it("asks an older network for nothing it does not serve", async () => {
    await open({ features: [] });
    expect(screen().get('[data-testid="parliament-gate"]').text()).toContain(
      "This network does not offer this feature yet.",
    );
    expect(bridge.getCitizenshipRelease).not.toHaveBeenCalled();
    expect(bridge.listReferenda).not.toHaveBeenCalled();
    expect(bridge.listParliamentAttempts).not.toHaveBeenCalled();
  });

  it("shows votes but takes no signature on an unverified network", async () => {
    await open({ accessMode: "read-only" });
    expect(screen().get('[data-testid="parliament-gate"]').text()).toContain(
      "This is a different network.",
    );
    expect(
      screen().get('[data-testid="referendum-vote"]').attributes("disabled"),
    ).toBeDefined();
  });

  it("clears the last network and ignores its late answer", async () => {
    let answerOld!: (value: GovernanceCapabilitiesV1) => void;
    bridge.getGovernanceCapabilities
      .mockReset()
      .mockReturnValueOnce(
        new Promise((resolve) => {
          answerOld = resolve;
        }),
      )
      .mockResolvedValue({
        ...governanceCapabilities(SECOND_NETWORK_ID, NETWORK_PREFIX),
        citizenshipBondAmount: "777",
      });
    const { session } = await open();
    session.updateConnection({ networkId: SECOND_NETWORK_ID });
    await flushPromises();
    expect(bridge.getGovernanceCapabilities).toHaveBeenLastCalledWith({
      ...readContext,
      networkId: SECOND_NETWORK_ID,
    });
    answerOld({
      ...governanceCapabilities(NETWORK_ID, NETWORK_PREFIX),
      citizenshipBondAmount: "999",
    });
    await flushPromises();
    expect(screen().html()).not.toContain("999");
  });

  it("cancels an open ballot review before switching accounts", async () => {
    const { session } = await open();
    await press("referendum-vote");
    await screen().get('[data-testid="ballot-aye"]').setValue();
    await press("civic-review");
    expect(screen().find('[data-testid="civic-confirm"]').exists()).toBe(true);

    const other =
      "testQﾌﾎﾏｿMGzｸｵd3ｸｷｲhtdnｱSﾏs6hpHｻﾌｳﾙEｲm7ｽﾖｴヱﾋ6ﾖﾛbhﾆNAｹPﾂﾖnbYｳSｶ4A49BPS";
    session.accounts.push({
      ...account,
      accountId: other,
      publicKeyHex:
        "8139770EA87D175F56A35466C34C7ECCCB8D8A91B4EE37A25DF60F5B8FC9B394",
    });
    bridge.getCitizenshipRelease.mockResolvedValue(citizenship(other));
    session.setActiveAccount(other);
    expect(bridge.cancelCivicAction).toHaveBeenCalledExactlyOnceWith({
      reviewToken: "review-1",
    });
    await flushPromises();
    expect(screen().find('[data-testid="civic-action-dialog"]').exists()).toBe(
      false,
    );
    expect(bridge.confirmCivicAction).not.toHaveBeenCalled();

    await press("citizenship-leave");
    await press("civic-confirm");
    expect(bridge.confirmCivicAction).toHaveBeenCalledExactlyOnceWith({
      reviewToken: "review-1",
      expectedContext: { ...reviewContext, accountId: other },
    });
  });

  it("drops an in-flight confirmation and a late fee review on a network switch", async () => {
    const { session } = await open();
    const reply = deferred();
    bridge.confirmCivicAction.mockReturnValueOnce(reply.promise);
    await press("citizenship-leave");
    await press("civic-confirm");
    expect(useCivicActionStore().phase).toBe("confirming");

    session.updateConnection({ networkId: SECOND_NETWORK_ID });
    expect(bridge.cancelCivicAction).toHaveBeenCalledWith({
      reviewToken: "review-1",
    });
    reply.resolve({
      kind: "review_changed",
      review: {
        ...preparedReview({
          ...reviewContext,
          action: { kind: "citizenship_release" },
        }),
        reviewToken: "review-2",
      },
    });
    await flushPromises();
    expect(bridge.cancelCivicAction).toHaveBeenLastCalledWith({
      reviewToken: "review-2",
    });
    expect(useCivicActionStore().phase).toBe("idle");
    expect(screen().find('[data-testid="civic-action-dialog"]').exists()).toBe(
      false,
    );
  });

  it("cancels a preparation when navigating away and discards a late response", async () => {
    const reply = deferred();
    bridge.prepareCivicAction.mockReturnValueOnce(reply.promise);
    const page = await open();
    await press("citizenship-leave");
    const store = useCivicActionStore();
    expect(store.phase).toBe("preparing");
    page.wrapper.unmount();
    wrapper = null;
    expect(bridge.cancelCivicAction).toHaveBeenCalledExactlyOnceWith({});

    reply.resolve(
      preparedReview({
        ...reviewContext,
        action: { kind: "citizenship_release" },
      }),
    );
    await flushPromises();
    expect(bridge.cancelCivicAction).toHaveBeenLastCalledWith({
      reviewToken: "review-1",
    });
    expect(store.phase).toBe("idle");
    expect(store.review).toBeNull();
  });

  it("checks an existing transaction only for the wallet that submitted it", async () => {
    const submitted = {
      review: preparedReview({
        ...reviewContext,
        action: { kind: "citizenship_release" },
      }),
      transactionHash: "ab".repeat(32),
    };
    bridge.getPendingCivicAction.mockImplementation(async (context) =>
      context.networkId === NETWORK_ID ? submitted : null,
    );
    const { session } = await open();
    const notice = '[data-testid="civic-pending-notice"]';
    expect(screen().find(notice).exists()).toBe(true);
    session.updateConnection({ networkId: SECOND_NETWORK_ID });
    await flushPromises();
    expect(screen().find(notice).exists()).toBe(false);
    session.updateConnection({ networkId: NETWORK_ID });
    await flushPromises();
    await screen().get(notice).get("button").trigger("click");
    await flushPromises();
    expect(bridge.prepareCivicAction).not.toHaveBeenCalled();
    expect(bridge.confirmCivicAction).toHaveBeenCalledExactlyOnceWith({
      reviewToken: submitted.review.reviewToken,
      expectedContext: reviewContext,
    });
    expect(dialogText()).toContain("Confirmed by the network");
  });

  it("locks the exact bond the network requires", async () => {
    bridge.getCitizenshipRelease.mockResolvedValue(visitor(ACCOUNT_ID));
    bridge.fetchAccountAssets.mockResolvedValue(holdings("1000001"));
    await open();
    await press("citizenship-join");
    expect(bridge.prepareCivicAction).toHaveBeenCalledExactlyOnceWith({
      ...reviewContext,
      action: {
        kind: "citizenship_bond",
        assetDefinitionId: XOR,
        amount: "1000000",
        currentAmount: "0",
      },
    });
    expect(dialogText()).toContain("1,000,000 XOR");
    await press("civic-confirm");
    expect(bridge.confirmCivicAction).toHaveBeenCalledExactlyOnceWith({
      reviewToken: "review-1",
      expectedContext: reviewContext,
    });
    expect(dialogText()).toContain("Recorded in block 22,600.");
    // The page follows the ledger, not its own guess about the outcome.
    expect(bridge.getCitizenshipRelease).toHaveBeenCalledTimes(2);
  });

  it("explains a balance below the bond", async () => {
    bridge.getCitizenshipRelease.mockResolvedValue(visitor(ACCOUNT_ID));
    bridge.listReferenda.mockResolvedValue(
      referendaPage([referendum()], {
        available: false,
        refusal: "CITIZENSHIP_REQUIRED",
      }),
    );
    await open();
    expect(
      screen().get('[data-testid="citizenship-join"]').attributes("disabled"),
    ).toBeDefined();
    expect(screen().text()).toContain("This wallet needs 1,000,000 XOR");
    expect(screen().text()).toContain("Become a citizen to propose a question");
  });

  it("returns the bond when nothing holds it", async () => {
    await open();
    await press("citizenship-leave");
    expect(preparedAction()).toEqual({ kind: "citizenship_release" });
    expect(dialogText()).toContain("1,000,000 XOR");
  });

  it("names what still holds the bond", async () => {
    bridge.getCitizenshipRelease.mockResolvedValue(
      citizenship(ACCOUNT_ID, {
        releasable: false,
        blockers: [
          {
            code: "OPEN_REFERENDUM_BALLOT",
            referendum_id: "park-lights-2026",
            governance_attempt_id: null,
          },
        ],
      }),
    );
    await open();
    expect(
      screen().get('[data-testid="citizenship-leave"]').attributes("disabled"),
    ).toBeDefined();
    // The question has a title and a closing block, so neither is an ID.
    expect(screen().text()).toContain("Your vote: Keep the park lights on");
    expect(screen().text()).toContain("Closes at block 26,099");
  });

  it("keeps a proposer in Parliament until their own question closes", async () => {
    bridge.getCitizenshipRelease.mockResolvedValue(
      citizenship(ACCOUNT_ID, {
        releasable: false,
        blockers: [
          {
            code: "OPEN_REFERENDUM_PROPOSAL",
            referendum_id: "park-lights-2026",
            governance_attempt_id: null,
          },
        ],
      }),
    );
    await open();
    expect(
      screen().get('[data-testid="citizenship-leave"]').attributes("disabled"),
    ).toBeDefined();
    const hold = screen().get(".bond-hold");
    expect(hold.text()).toContain("Your question: Keep the park lights on");
    expect(hold.text()).toContain("Closes at block 26,099 · About ");
    await press("bond-hold-show");
    expect(document.activeElement?.id).toBe("referendum-park-lights-2026");
  });

  it("offers no link to a question that this page did not load", async () => {
    bridge.listReferenda.mockResolvedValue(referendaPage([]));
    bridge.getCitizenshipRelease.mockResolvedValue(
      citizenship(ACCOUNT_ID, {
        releasable: false,
        blockers: [
          {
            code: "OPEN_REFERENDUM_PROPOSAL",
            referendum_id: "park-lights-2026",
            governance_attempt_id: null,
          },
        ],
      }),
    );
    await open();
    expect(screen().get(".bond-hold").text()).toContain("Until voting closes");
    expect(screen().find('[data-testid="bond-hold-show"]').exists()).toBe(
      false,
    );
  });

  it("asks for the difference when the bond no longer covers the rules", async () => {
    bridge.getCitizenshipRelease.mockResolvedValue(
      citizenship(ACCOUNT_ID, { is_citizen: false, bonded_amount: "999000" }),
    );
    bridge.listReferenda.mockResolvedValue(
      referendaPage(
        [
          referendum({
            ballot: {
              ...referendum().ballot!,
              action: null,
              refusal: "CITIZENSHIP_REQUIRED",
            },
          }),
        ],
        { available: false, refusal: "CITIZENSHIP_REQUIRED" },
      ),
    );
    await open();
    expect(screen().get('[data-testid="next-step"]').text()).toContain(
      "Add 1,000 XOR to your bond",
    );
    // A bond is already held, even though it no longer grants voting rights.
    expect(screen().text()).not.toContain("Become a citizen");
    expect(screen().text()).toContain(
      "Your bond is below what the network asks for now.",
    );
    await press("citizenship-join");
    expect(preparedAction()).toMatchObject({
      amount: "1000000",
      currentAmount: "999000",
    });
    expect(dialogText()).toContain("Bond held now");
  });

  it("offers the actual releasable bond even when it no longer grants citizenship", async () => {
    bridge.getCitizenshipRelease.mockResolvedValue(
      citizenship(ACCOUNT_ID, { is_citizen: false, bonded_amount: "999000" }),
    );
    await open();
    expect(screen().text()).toContain("Bond too low");
    await press("citizenship-leave");
    expect(preparedAction()).toEqual({ kind: "citizenship_release" });
    expect(dialogText()).toContain("999,000 XOR");
  });

  it("focuses the requested Wallet duty only after the signed read, without opening a review", async () => {
    let answer!: (page: ReturnType<typeof attemptsPage>) => void;
    bridge.listParliamentAttempts.mockReturnValueOnce(
      new Promise((resolve) => {
        answer = resolve;
      }),
    );
    const page = await open();
    await page.wrapper.vm.$router.push({
      path: "/governance",
      query: { duty: ATTEMPT_ID },
    });
    expect(document.activeElement?.id).not.toBe(`duty-${ATTEMPT_ID}`);
    answer(attemptsPage(invitedAttempt()));
    await flushPromises();
    expect(document.activeElement?.id).toBe(`duty-${ATTEMPT_ID}`);
    expect(bridge.prepareCivicAction).not.toHaveBeenCalled();
  });

  it("puts an answer with a deadline before a vote", async () => {
    bridge.listParliamentAttempts.mockResolvedValue(
      attemptsPage(invitedAttempt()),
    );
    await open();
    const next = screen().get('[data-testid="next-step"]').text();
    expect(next).toContain("You were chosen for the Rules Committee");
    expect(next).toContain("Possible until block 23,000");
    await press("next-step-open");
    expect(document.activeElement?.id).toBe(`duty-${ATTEMPT_ID}`);
  });

  it("opens the vote that closes first as the next step", async () => {
    await open();
    expect(screen().get('[data-testid="next-step"]').text()).toContain(
      "Waiting for your vote: Keep the park lights on",
    );
    await press("next-step-open");
    expect(dialogText()).toContain("Keep the park lights on");
    expect(dialogText()).toContain(
      "Should the park lights stay on until midnight?",
    );
    expect(screen().find('[data-testid="ballot-aye"]').exists()).toBe(true);
  });

  it("keeps a question written from right to left in one piece", async () => {
    const title = "להשאיר את האורות בפארק?";
    bridge.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({ proposal: { ...referendum().proposal!, title } }),
      ]),
    );
    await open();
    expect(screen().get('[data-testid="next-step"]').text()).toContain(
      `Waiting for your vote: \u2068${title}\u2069`,
    );
    expect(screen().get(".referendum h3").attributes("dir")).toBe("auto");
  });

  it("suggests a question when nothing else is open", async () => {
    bridge.listReferenda.mockResolvedValue(referendaPage([]));
    await open();
    expect(screen().get('[data-testid="next-step"]').text()).toContain(
      "Nothing needs you right now",
    );
    await press("next-step-open");
    expect(screen().find('[data-testid="referendum-title"]').exists()).toBe(
      true,
    );
  });

  it("casts the reviewed ballot", async () => {
    await open();
    await press("referendum-vote");
    const review = () =>
      screen().get('[data-testid="civic-review"]').attributes("disabled");
    // A ballot has no default side.
    expect(review()).toBeDefined();
    await screen().get('[data-testid="ballot-nay"]').setValue();
    await screen().get('[data-testid="ballot-lock-6"]').setValue();
    await screen().get('[data-testid="ballot-amount"]').setValue("200.5");
    expect(review()).toBeUndefined();
    await press("civic-review");
    expect(preparedAction()).toEqual({
      kind: "ballot_cast",
      referendumId: "park-lights-2026",
      assetDefinitionId: XOR,
      amount: "200.5",
      durationBlocks: "6000",
      choice: "NAY",
    });
    expect(dialogText()).toContain("Keep the park lights on");
    expect(dialogText()).toContain(
      "Should the park lights stay on until midnight?",
    );
    expect(dialogText()).toContain(NETWORK_ID);
    expect(dialogText()).toContain(ACCOUNT_ID);
    expect(dialogText()).toContain("Nay");
    expect(dialogText()).toContain("200.5 XOR");
    expect(dialogText()).toContain("6,000 blocks");
    expect(dialogText()).toContain("You cannot take this back");
    // The form is gone, so the keyboard has to start in what replaced it.
    expect(document.activeElement?.className).toContain("civic-panel");
    await press("civic-confirm");
    expect(dialogText()).toContain("Your vote is counted.");
    expect(bridge.listReferenda).toHaveBeenCalledTimes(2);
  });

  it.each([
    ["149.999", "Lock at least 150 XOR."],
    ["2450.76", "This is more than your balance."],
    ["1e3", "Enter an amount such as 150 or 150.5."],
  ])("refuses a ballot amount of %s", async (value, message) => {
    await open();
    await press("referendum-vote");
    await screen().get('[data-testid="ballot-aye"]').setValue();
    const amount = screen().get('[data-testid="ballot-amount"]');
    await amount.setValue(value);
    await amount.trigger("blur");
    expect(dialogText()).toContain(message);
    await press("civic-review");
    expect(bridge.prepareCivicAction).not.toHaveBeenCalled();
  });

  it.each([
    ["26100", "300 XOR locked until block 26,101"],
    ["26101", "The lock has ended."],
  ])(
    "holds a ballot through its inclusive expiry at block %s",
    async (height, message) => {
      const page = referendaPage([
        referendum({
          status: "CLOSED",
          ballot: null,
          own_ballot: {
            direction: "AYE",
            amount: "300",
            weight: "69282032302",
            duration_blocks: "3600",
            expiry_height: "26100",
            slashed: "0",
          },
        }),
      ]);
      bridge.listReferenda.mockResolvedValue({
        ...page,
        clock: { ...clock, current_height: height },
      });
      await open();
      expect(screen().text()).toContain(message);
    },
  );

  it("raises an earlier ballot without offering another side", async () => {
    bridge.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({
          own_ballot: {
            direction: "AYE",
            amount: "300",
            weight: "69282032302",
            duration_blocks: "3600",
            expiry_height: "26100",
            slashed: "0",
          },
          ballot: {
            action: "UPDATE_PLAIN_CONVICTION",
            refusal: null,
            minimum_amount: "300",
            minimum_duration_blocks: "3600",
          },
        }),
      ]),
    );
    await open();
    await press("referendum-vote");
    expect(screen().find('[data-testid="ballot-nay"]').exists()).toBe(false);
    expect(dialogText()).toContain("Your side stays the same.");
    await screen().get('[data-testid="ballot-amount"]').setValue("450");
    await press("civic-review");
    // The instruction names no side, so the review has to.
    expect(screen().get('[data-testid="civic-lines"]').text()).toContain("Aye");
    expect(preparedAction()).toEqual({
      kind: "ballot_raise",
      referendumId: "park-lights-2026",
      assetDefinitionId: XOR,
      amount: "450",
      durationBlocks: "3600",
      currentAmount: "300",
    });
  });

  it("publishes a question with clean text and an allowed schedule", async () => {
    await open();
    await press("referendum-propose");
    await screen()
      .get('[data-testid="referendum-title"]')
      .setValue("  Plant trees on Main Street ");
    await screen()
      .get('[data-testid="referendum-question"]')
      .setValue("Should the city plant 40 trees?\r\nAye means yes.\n");
    await press("civic-review");
    expect(dialogText()).toContain(
      "Your bond stays locked until voting closes, so you cannot leave Parliament",
    );
    const action = preparedAction();
    expect(action).toMatchObject({
      kind: "referendum_create",
      title: "Plant trees on Main Street",
      question: "Should the city plant 40 trees?\nAye means yes.",
    });
    if (action.kind !== "referendum_create") throw new Error("wrong action");
    const {
      earliest_start_height,
      latest_start_height,
      maximum_window_blocks,
    } = referendaPage().creation;
    const start = BigInt(action.startHeight);
    expect(start > BigInt(earliest_start_height)).toBe(true);
    expect(start <= BigInt(latest_start_height)).toBe(true);
    expect(BigInt(action.endHeight) - start + 1n).toBe(
      BigInt(maximum_window_blocks),
    );
  });

  it("explains why a citizen cannot propose a second question", async () => {
    bridge.listReferenda.mockResolvedValue(
      referendaPage([referendum()], {
        available: false,
        refusal: "ACTIVE_REFERENDUM_EXISTS",
        active_referendum_id: "park-lights-2026",
      }),
    );
    await open();
    expect(
      screen().get('[data-testid="referendum-propose"]').attributes("disabled"),
    ).toBeDefined();
    expect(screen().get("#creation-blocked").text()).toContain(
      "You can propose another question when your current one closes: Keep the park lights on · Closes at block 26,099 · About ",
    );
  });

  it.each([
    ["FEATURE_NOT_ACTIVE", "Parliament has to approve them first."],
    ["PLAIN_VOTING_DISABLED", "Voting is switched off on this network"],
    ["CITIZENSHIP_REQUIRED", "Become a citizen to propose a question."],
    // The active question can be on a page that this wallet did not read.
    [
      "ACTIVE_REFERENDUM_EXISTS",
      "You can propose another question when your current one ends.",
    ],
  ] as const)("explains the creation refusal %s", async (refusal, message) => {
    bridge.getCitizenshipRelease.mockResolvedValue(
      refusal === "CITIZENSHIP_REQUIRED"
        ? visitor(ACCOUNT_ID)
        : citizenship(ACCOUNT_ID),
    );
    bridge.listReferenda.mockResolvedValue(
      referendaPage([], { available: false, refusal }),
    );
    await open();
    expect(screen().get("#creation-blocked").text()).toContain(message);
    expect(screen().text()).not.toContain(refusal);
  });

  it.each([
    ["CITIZENSHIP_REQUIRED", "Only citizens can vote."],
    ["BALLOT_PERMISSION_REQUIRED", "accounts that the network has invited"],
    ["BALLOT_SLASHED", "Part of your lock was taken as a penalty"],
    [
      "BALLOT_CAPACITY_REACHED",
      "Voting is full for the moment. This is a limit of the network, not something you did. You can vote when the locks of earlier votes are released.",
    ],
    ["PLAIN_VOTING_DISABLED", "Voting is switched off on this network."],
    ["NOT_OPEN_YET", "You can vote from block 22,500."],
  ] as const)("explains the ballot refusal %s", async (refusal, message) => {
    bridge.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({
          status: refusal === "NOT_OPEN_YET" ? "PROPOSED" : "OPEN",
          // A penalty only ever hits someone who has voted.
          own_ballot:
            refusal === "BALLOT_SLASHED"
              ? {
                  direction: "AYE",
                  amount: "225",
                  weight: "69282032302",
                  duration_blocks: "3600",
                  expiry_height: "26100",
                  slashed: "75",
                }
              : null,
          ballot: { ...referendum().ballot!, action: null, refusal },
        }),
      ]),
    );
    await open();
    const card = screen().get(".referendum").text();
    expect(card).toContain(message);
    expect(card).not.toContain(refusal);
    expect(screen().find('[data-testid="referendum-vote"]').exists()).toBe(
      false,
    );
  });

  it("never sends a citizen to a vote while voting is full", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval", "Date"] });
    const full = {
      ...referendum().ballot!,
      action: null,
      refusal: "BALLOT_CAPACITY_REACHED" as const,
    };
    const empty = { approve: "0", reject: "0", abstain: "0", ballots: "0" };
    bridge.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({ ballot: full }),
        referendum({ referendum_id: "b-no-votes", ballot: full, tally: empty }),
      ]),
    );
    await open();
    const next = () => screen().get('[data-testid="next-step"]').text();
    expect(next()).toContain("Nothing needs you right now");
    expect(next()).not.toContain("Waiting for your vote");
    // Nobody can be first either, whatever the question's own count says.
    expect(screen().text()).not.toContain("Be the first");

    bridge.listReferenda.mockResolvedValue(
      referendaPage([referendum({ tally: empty })]),
    );
    vi.advanceTimersByTime(60_000);
    await flushPromises();
    expect(next()).toContain("Waiting for your vote: Keep the park lights on");
    expect(screen().text()).toContain("No votes yet. Be the first.");
  });

  it("joins every page and puts open votes first", async () => {
    const soon = referendum({
      referendum_id: "a-soon",
      status: "PROPOSED",
      start_height: "23000",
      end_height: "23100",
      ballot: null,
      proposal: { ...referendum().proposal!, title: "Opens later" },
    });
    bridge.listReferenda
      .mockResolvedValueOnce({ ...referendaPage([soon]), next_cursor: "more" })
      .mockResolvedValueOnce(referendaPage([referendum()]));
    await open();
    expect(
      bridge.listReferenda.mock.calls.map(([input]) => input.cursor),
    ).toEqual([undefined, "more"]);
    const text = screen().text();
    expect(text.indexOf("Keep the park lights on")).toBeLessThan(
      text.indexOf("Opens later"),
    );
  });

  it("accepts a seat offered by lot", async () => {
    bridge.listParliamentAttempts.mockResolvedValue(
      attemptsPage(invitedAttempt()),
    );
    await open();
    expect(screen().text()).toContain(
      "You were chosen for the Rules Committee",
    );
    await press("invitation-accept");
    expect(preparedAction()).toEqual({
      kind: "invitation_respond",
      attemptId: ATTEMPT_ID,
      electionAttemptId: ELECTION_ID,
      body: "rules-committee",
      decision: "Accept",
    });
  });

  it("records an absence for the exact seat", async () => {
    bridge.listParliamentAttempts.mockResolvedValue(
      attemptsPage(seatedAttempt()),
    );
    await open();
    await screen()
      .findAll("button")
      .find((button) => button.text() === "I cannot take part")!
      .trigger("click");
    await flushPromises();
    expect(preparedAction()).toEqual({
      kind: "absence_record",
      attemptId: ATTEMPT_ID,
      bodyInstanceId: BODY_ID,
      assignmentId: ASSIGNMENT_ID,
    });
  });

  it("shows a private ballot without offering what it cannot sign", async () => {
    bridge.listParliamentAttempts.mockResolvedValue(
      attemptsPage(privateBallotAttempt()),
    );
    await open();
    const duty = screen().get(`#duty-${ATTEMPT_ID}`);
    expect(duty.text()).toContain(
      "Register for the private ballot of the Policy Jury",
    );
    expect(duty.text()).toContain(
      "This wallet cannot take part in private ballots yet",
    );
    expect(duty.findAll("button")).toHaveLength(0);
  });

  it("moves decisions that are over out of the way", async () => {
    bridge.listParliamentAttempts.mockResolvedValue(
      attemptsPage({
        ...seatedAttempt(),
        status: "ENACTED",
        terminal_height: "22000",
        actions: [],
      }),
    );
    await open();
    expect(screen().text()).toContain("No duties right now");
    expect(screen().get(".duty-others").text()).toContain("In effect");
  });

  it("endorses only a complete result reference", async () => {
    bridge.listParliamentAttempts.mockResolvedValue(
      attemptsPage(seatedAttempt()),
    );
    await open();
    await press("finding-endorse");
    const reference = screen().get(
      '[data-testid="civic-action-dialog"] input[type="text"]',
    );
    for (const value of ["ab", "0".repeat(64), "g".repeat(64)]) {
      await reference.setValue(value);
      expect(
        screen().get('[data-testid="civic-review"]').attributes("disabled"),
      ).toBeDefined();
    }
    await reference.setValue("AB".repeat(32));
    await press("civic-review");
    expect(preparedAction()).toEqual({
      kind: "finding_endorse",
      attemptId: ATTEMPT_ID,
      bodyInstanceId: BODY_ID,
      resultRoot: "ab".repeat(32),
    });
  });

  it("keeps a sent but unconfirmed action checkable", async () => {
    bridge.confirmCivicAction
      .mockResolvedValueOnce({
        kind: "pending",
        transactionHash: "ab".repeat(32),
      })
      .mockResolvedValueOnce(finalized());
    await open();
    await press("citizenship-leave");
    await press("civic-confirm");
    expect(dialogText()).toContain("Waiting for confirmation");
    await press("civic-check-again");
    expect(bridge.prepareCivicAction).toHaveBeenCalledTimes(1);
    expect(dialogText()).toContain("Confirmed by the network");
  });

  it("says in plain words why the network refused", async () => {
    const reason =
      "Transaction abab rejected before finalized success. referendum closed";
    bridge.confirmCivicAction.mockRejectedValue(new Error(reason));
    await open();
    await press("citizenship-leave");
    await press("civic-confirm");
    const alert = screen().get(
      '[data-testid="civic-action-dialog"] [role="alert"]',
    );
    expect(alert.text()).toContain("Voting on this question is not open now.");
    expect(alert.text()).not.toContain("referendum closed");
    // The original answer stays available for a report.
    expect(dialogText()).toContain(reason);
  });

  it("keeps the rest of the page when one read fails, and reads again", async () => {
    bridge.listReferenda.mockRejectedValueOnce(new Error("503 from the node"));
    await open();
    const error = screen().get('[data-testid="parliament-error"]');
    expect(error.text()).toContain("Parliament data could not be loaded.");
    expect(error.get("details").text()).toContain("503 from the node");
    expect(screen().text()).toContain("You have a voice in Parliament");
    expect(screen().text()).toContain(
      "This part is not here because it could not be loaded.",
    );
    await error.get("button").trigger("click");
    await flushPromises();
    expect(screen().find('[data-testid="parliament-error"]').exists()).toBe(
      false,
    );
    expect(screen().text()).toContain("Keep the park lights on");
  });

  it("tells a new account to receive funds, then opens by itself", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval", "Date"] });
    const refusedReads = [
      bridge.getCitizenshipRelease,
      bridge.listReferenda,
      bridge.listParliamentAttempts,
    ];
    refusedReads.forEach((read) =>
      read.mockRejectedValueOnce(accountNotOnLedgerError()),
    );
    // The older signed reads of the page fail for the same reason, unnamed.
    [bridge.getGovernanceCapabilities, bridge.fetchAccountAssets].forEach(
      (read) => read.mockRejectedValueOnce(new Error("refused")),
    );
    await open();
    const card = screen().get('[data-testid="parliament-new-account"]');
    expect(card.text()).toContain("Your account is not on this network yet");
    expect(card.text()).toContain("you also need the citizenship bond");
    expect(card.get('[aria-current="step"]').text()).toContain("Receive funds");
    expect(card.find('[data-testid="new-account-receive"]').exists()).toBe(
      true,
    );
    expect(screen().find('[data-testid="parliament-error"]').exists()).toBe(
      false,
    );
    expect(screen().find('[data-testid="referendum-propose"]').exists()).toBe(
      false,
    );

    vi.advanceTimersByTime(60_000);
    await flushPromises();
    expect(
      screen().find('[data-testid="parliament-new-account"]').exists(),
    ).toBe(false);
    expect(screen().text()).toContain("You have a voice in Parliament");
    expect(screen().text()).toContain("2,450.75 XOR");
  });

  it("calls a refused signature a failed read, not a new account", async () => {
    bridge.getCitizenshipRelease.mockRejectedValue(
      new Error(
        "Torii responded with HTTP 403 (expected 200): query_validation_failed — Operation is not permitted: canonical request account is not registered",
      ),
    );
    await open();
    expect(
      screen().find('[data-testid="parliament-new-account"]').exists(),
    ).toBe(false);
    expect(screen().get('[data-testid="parliament-error"]').text()).toContain(
      "Parliament data could not be loaded.",
    );
  });

  it("says so when there are more decisions than it reads", async () => {
    let pages = 0;
    bridge.listParliamentAttempts.mockImplementation(async () => ({
      ...attemptsPage(attempt()),
      next_cursor: `page-${(pages += 1)}`,
    }));
    await open();
    expect(screen().text()).toContain(
      "There are more decisions than this page can show.",
    );
  });

  it("asks again when the network fee changed", async () => {
    bridge.confirmCivicAction.mockResolvedValueOnce({
      kind: "review_changed",
      review: preparedReview({
        ...reviewContext,
        action: { kind: "citizenship_release" },
      }),
    });
    await open();
    await press("citizenship-leave");
    await press("civic-confirm");
    expect(dialogText()).toContain("The network fee changed.");
    expect(screen().find('[data-testid="civic-confirm"]').exists()).toBe(true);
  });

  it("follows the ledger quietly while the page stays open", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval", "Date"] });
    await open();
    await press("referendum-vote");
    await screen().get('[data-testid="ballot-lock-5"]').setValue();
    const later = referendum({
      ballot: { ...referendum().ballot!, minimum_duration_blocks: "3540" },
    });
    bridge.listReferenda.mockResolvedValue(referendaPage([later]));
    vi.advanceTimersByTime(60_000);
    await flushPromises();
    expect(bridge.listReferenda).toHaveBeenCalledTimes(2);
    // The same strength stays chosen although its blocks were read again.
    await screen().get('[data-testid="ballot-aye"]').setValue();
    await press("civic-review");
    expect(preparedAction()).toMatchObject({ durationBlocks: "4800" });
    // Nothing moves under a person who is checking what they sign.
    vi.advanceTimersByTime(60_000);
    await flushPromises();
    expect(bridge.listReferenda).toHaveBeenCalledTimes(2);
  });

  it.each([
    // For example an answer from a validator that is a few blocks behind.
    ["NOT_OPEN_YET", "You can vote from block 22,500."],
    ["BALLOT_CAPACITY_REACHED", "Voting is full for the moment."],
    ["CLOSED", "Voting on this question is not open now."],
  ] as const)(
    "builds no ballot from an answer that says %s",
    async (refusal, message) => {
      vi.useFakeTimers({ toFake: ["setInterval", "clearInterval", "Date"] });
      const answer = async (changes: Partial<BallotRules>) => {
        bridge.listReferenda.mockResolvedValue(
          referendaPage([
            referendum({ ballot: { ...referendum().ballot!, ...changes } }),
          ]),
        );
        vi.advanceTimersByTime(60_000);
        await flushPromises();
      };
      await open();
      await press("referendum-vote");
      await screen().get('[data-testid="ballot-aye"]').setValue();
      const review = () =>
        screen().get<HTMLButtonElement>('[data-testid="civic-review"]').element;
      expect(review().disabled).toBe(false);

      await answer({
        action: null,
        refusal,
        minimum_duration_blocks: "99999",
      });
      expect(dialogText()).toContain(message);
      expect(review().disabled).toBe(true);
      await screen().get(".civic-form").trigger("submit");
      expect(bridge.prepareCivicAction).not.toHaveBeenCalled();

      // The chosen strength is kept; its blocks come from the new offer.
      await answer({ minimum_duration_blocks: "3660" });
      expect(dialogText()).not.toContain(message);
      await press("civic-review");
      expect(preparedAction()).toMatchObject({
        kind: "ballot_cast",
        choice: "AYE",
        durationBlocks: "3660",
      });
    },
  );

  it("shows the final result of a closed vote", async () => {
    bridge.listReferenda.mockResolvedValue(
      referendaPage([
        referendum({
          status: "CLOSED",
          ballot: null,
          policy,
          decision: {
            approve: "48989794854",
            reject: "24494897427",
            abstain: "4898979485",
            approved: true,
          },
        }),
      ]),
    );
    await open();
    // With no vote running, the latest result is what there is to see.
    const card = screen().get('.referendum[data-status="CLOSED"]').text();
    expect(card).toContain("Approved");
    expect(card).toContain("Closed at block 26,099");
    await screen()
      .findAll("button")
      .find((item) => item.text() === "Current")!
      .trigger("click");
    expect(screen().text()).toContain("Nothing to vote on right now");
  });
});
