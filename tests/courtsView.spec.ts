import { File as NodeFile } from "node:buffer";
import { flushPromises, type VueWrapper } from "@vue/test-utils";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import CourtsView from "@/views/CourtsView.vue";
import type { EndpointFeature } from "@/types/endpointInspection";
import type { CivicAction, EscrowCase } from "@/types/parliament";
import { hashContent } from "@/utils/irohaHash";
import {
  CASE_CODE,
  EVIDENCE,
  SECOND_CASE_CODE,
  XOR,
  clock,
  disputedEscrow,
  escrow,
} from "./helpers/civicFixtures";
import {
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
import { accountNotOnLedgerError } from "@/utils/ledgerAccount";

const bridge = vi.hoisted(() => ({
  listEscrows: vi.fn(),
  getEscrow: vi.fn(),
  listCourtDisputes: vi.fn(),
  fetchAccountAssets: vi.fn(),
  getPendingCivicAction: vi.fn(),
  prepareCivicAction: vi.fn(),
  confirmCivicAction: vi.fn(),
  cancelCivicAction: vi.fn(),
  copyTextToClipboard: vi.fn(),
}));
vi.mock("@/services/iroha", async () => ({
  ...(await import("./helpers/singleAccountBridge")).singleAccountBridge,
  ...bridge,
}));

const escrowsPage = (...escrows: EscrowCase[]) => ({
  version: 1,
  clock,
  escrows,
  next_cursor: null,
});
const docketPage = (...disputes: EscrowCase[]) => ({
  version: 1,
  clock,
  status: "DISPUTED",
  disputes,
  next_cursor: null,
});
const judged = (overrides: Partial<EscrowCase> = {}) =>
  disputedEscrow({
    escrow_id: SECOND_CASE_CODE,
    amount: "480",
    remaining_amount: "480",
    actions: ["RESOLVE_ESCROW_DISPUTE"],
    ...overrides,
  });

const pickFile = async (content: string, name = "receipt.txt") => {
  const input = screen().get('[data-testid="evidence-input"]')
    .element as HTMLInputElement;
  Object.defineProperty(input, "files", {
    configurable: true,
    // jsdom cannot read a File; Chromium and Node can.
    value: [new NodeFile([content], name)],
  });
  input.dispatchEvent(new Event("change", { bubbles: true }));
  await vi.waitFor(() => expect(screen().text()).toContain(name));
  await flushPromises();
};

describe("CourtsView", () => {
  let wrapper: VueWrapper | null = null;

  beforeEach(() => {
    localStorage.clear();
    Object.values(bridge).forEach((mock) => mock.mockReset());
    bridge.listEscrows.mockResolvedValue(escrowsPage());
    bridge.getEscrow.mockResolvedValue(null);
    bridge.listCourtDisputes.mockResolvedValue(null);
    bridge.fetchAccountAssets.mockResolvedValue(holdings("2450.75"));
    bridge.getPendingCivicAction.mockResolvedValue(null);
    bridge.prepareCivicAction.mockImplementation(async (input) =>
      preparedReview(
        input,
        input.action.kind === "escrow_open" ? CASE_CODE : null,
      ),
    );
    bridge.confirmCivicAction.mockResolvedValue(finalized());
  });
  afterEach(() => {
    wrapper?.unmount();
    wrapper = null;
  });

  const open = async (
    options: {
      activeAccount?: typeof account | null;
      features?: EndpointFeature[];
      accessMode?: "read-write" | "read-only";
    } = {},
  ) => {
    const page = await mountCivicPage(CourtsView, {
      activeAccount: options.activeAccount,
      endpoint: inspection(
        options.features ?? ["courtWrites"],
        options.accessMode,
      ),
    });
    wrapper = page.wrapper;
    return page;
  };
  const preparedAction = (): CivicAction =>
    bridge.prepareCivicAction.mock.calls[0]?.[0].action;
  const lookUp = async (code: string) => {
    await screen().get('[data-testid="case-lookup"]').setValue(code);
    await screen().get(".courts-lookup").trigger("submit");
    await flushPromises();
  };
  const reviewDisabled = () =>
    screen().get('[data-testid="civic-review"]').attributes("disabled");

  it("hides the docket from a wallet that is not a court member", async () => {
    await open();
    expect(bridge.listCourtDisputes).toHaveBeenCalledExactlyOnceWith({
      ...readContext,
      status: "DISPUTED",
      cursor: undefined,
    });
    expect(screen().find('[data-testid="court-docket"]').exists()).toBe(false);
    expect(screen().find('[data-testid="courts-error"]').exists()).toBe(false);
    expect(screen().text()).toContain("No cases yet");
  });

  it("asks an older network for nothing it does not serve", async () => {
    await open({ features: ["governanceWrites"] });
    expect(screen().get('[data-testid="courts-gate"]').text()).toContain(
      "This network does not offer this feature yet.",
    );
    expect(bridge.listEscrows).not.toHaveBeenCalled();
    expect(bridge.listCourtDisputes).not.toHaveBeenCalled();
    expect(
      screen().get('[data-testid="escrow-start"]').attributes("disabled"),
    ).toBeDefined();
  });

  it("sends no signed read without a stored key", async () => {
    await open({ activeAccount: { ...account, hasStoredSecret: false } });
    expect(bridge.listEscrows).not.toHaveBeenCalled();
    expect(bridge.fetchAccountAssets).not.toHaveBeenCalled();
    expect(screen().text()).toContain("Create or restore a wallet first.");
  });

  it("drops case codes and unfinished sales on a network switch", async () => {
    const { session } = await open();
    await lookUp(CASE_CODE);
    await press("escrow-start");
    await screen().get('[data-testid="escrow-amount"]').setValue("123");
    session.updateConnection({ networkId: SECOND_NETWORK_ID });
    await flushPromises();
    expect(screen().find('[data-testid="civic-action-dialog"]').exists()).toBe(
      false,
    );
    expect(
      screen().get<HTMLInputElement>('[data-testid="case-lookup"]').element
        .value,
    ).toBe("");
    await press("escrow-start");
    expect(
      screen().get<HTMLInputElement>('[data-testid="escrow-amount"]').element
        .value,
    ).toBe("");
    expect(bridge.prepareCivicAction).not.toHaveBeenCalled();
  });

  it("selects the first holding when it arrives after the sale dialog opens", async () => {
    let resolve!: (result: ReturnType<typeof holdings>) => void;
    bridge.fetchAccountAssets.mockReturnValueOnce(
      new Promise((done) => {
        resolve = done;
      }),
    );
    await open();
    await press("escrow-start");
    await screen().get('[data-testid="escrow-amount"]').setValue("20");
    expect(reviewDisabled()).toBeDefined();
    resolve(holdings("100"));
    await flushPromises();
    await press("civic-review");
    expect(preparedAction()).toEqual({
      kind: "escrow_open",
      assetDefinitionId: XOR,
      amount: "20",
    });
  });

  it("locks the exact amount and hands over the case code", async () => {
    await open();
    await press("escrow-start");
    const amount = screen().get('[data-testid="escrow-amount"]');
    await amount.setValue("2450.76");
    await amount.trigger("blur");
    expect(dialogText()).toContain("This is more than your balance.");
    expect(reviewDisabled()).toBeDefined();
    await amount.setValue("100.25");
    await press("civic-review");
    expect(bridge.prepareCivicAction).toHaveBeenCalledExactlyOnceWith({
      ...reviewContext,
      action: { kind: "escrow_open", assetDefinitionId: XOR, amount: "100.25" },
    });
    await press("civic-confirm");
    expect(dialogText()).toContain("Send this case code to your buyer");
    expect(dialogText()).toContain(CASE_CODE);
    await press("copy-case-code");
    expect(bridge.copyTextToClipboard).toHaveBeenCalledWith(CASE_CODE);
    expect(bridge.listEscrows).toHaveBeenCalledTimes(2);
  });

  it("opens a case code from a seller and accepts it", async () => {
    bridge.getEscrow.mockResolvedValue({ version: 1, clock, escrow: escrow() });
    await open();
    await lookUp(`  ${CASE_CODE} `);
    expect(bridge.getEscrow).toHaveBeenCalledExactlyOnceWith({
      ...readContext,
      escrowId: CASE_CODE,
    });
    await press("case-accept-asset-escrow");
    expect(preparedAction()).toEqual({
      kind: "escrow_accept",
      escrowId: CASE_CODE,
    });
    // A buyer sees what they accept, not only a code.
    expect(dialogText()).toContain("100 XOR");
  });

  it("checks a case code before it asks the ledger", async () => {
    await open();
    await lookUp(CASE_CODE.replace("#FBE6", "#0000"));
    expect(bridge.getEscrow).not.toHaveBeenCalled();
    expect(screen().text()).toContain("This is not a complete case code.");
    await lookUp(CASE_CODE);
    expect(bridge.getEscrow).toHaveBeenCalledTimes(1);
    expect(screen().text()).toContain("No open case has this code.");
  });

  it.each([
    ["MARK_ESCROW_PAYMENT_SENT", "ACCEPTED", "escrow_payment_sent"],
    ["RELEASE_ASSET_ESCROW", "PAYMENT_SENT", "escrow_release"],
    ["CANCEL_ASSET_ESCROW", "OPEN", "escrow_cancel"],
  ] as const)("signs %s for its own case", async (action, status, kind) => {
    bridge.listEscrows.mockResolvedValue(
      escrowsPage(
        escrow({
          status,
          caller_role:
            action === "MARK_ESCROW_PAYMENT_SENT" ? "BUYER" : "SELLER",
          buyer: status === "OPEN" ? null : "buyer-account",
          actions: [action],
        }),
      ),
    );
    await open();
    await press(`case-${action.toLowerCase().replaceAll("_", "-")}`);
    expect(preparedAction()).toEqual({ kind, escrowId: CASE_CODE });
    // The instruction holds only a code, so the review adds what is at stake.
    expect(dialogText()).toContain("100 XOR");
    expect(dialogText()).toContain("You cannot take this back");
  });

  it("gives a seller the code that the buyer is waiting for", async () => {
    bridge.listEscrows.mockResolvedValue(
      escrowsPage(
        escrow({ caller_role: "SELLER", actions: ["CANCEL_ASSET_ESCROW"] }),
      ),
    );
    await open();
    const turn = screen().get(".case-turn");
    expect(turn.text()).toContain("Your move");
    expect(turn.text()).toContain(CASE_CODE);
    await press("copy-case-code");
    expect(bridge.copyTextToClipboard).toHaveBeenCalledWith(CASE_CODE);
  });

  it("explains a lock that it can show but not change", async () => {
    bridge.listEscrows.mockResolvedValue(
      escrowsPage(
        escrow({
          kind: "CONDITIONAL",
          status: "LOCKED",
          caller_role: "SELLER",
          remaining_amount: "40",
          condition_count: 3,
          release_authority: "authority-account",
          actions: [],
        }),
      ),
    );
    await open();
    const card = screen().get('.case[data-status="LOCKED"]').text();
    expect(card).toContain("This wallet shows the lock but cannot change it.");
    expect(card).toContain("40 XOR");
    expect(card).toContain("No end date");
    expect(card).toContain("Who can pay out");
  });

  it("sends a dispute with the fingerprint of the chosen file", async () => {
    bridge.listEscrows.mockResolvedValue(
      escrowsPage(
        escrow({
          status: "PAYMENT_SENT",
          caller_role: "BUYER",
          buyer: "buyer-account",
          actions: ["OPEN_ESCROW_DISPUTE"],
        }),
      ),
    );
    await open();
    await press("case-open-escrow-dispute");
    await pickFile("paid on Monday");
    await press("civic-review");
    expect(dialogText()).toContain(CASE_CODE);
    expect(dialogText()).toContain(
      hashContent(new TextEncoder().encode("paid on Monday")),
    );
    expect(preparedAction()).toEqual({
      kind: "dispute_open",
      escrowId: CASE_CODE,
      evidenceHashes: [hashContent(new TextEncoder().encode("paid on Monday"))],
    });
  });

  it("records a ruling that divides exactly the locked amount", async () => {
    bridge.listCourtDisputes.mockResolvedValue(docketPage(judged()));
    await open();
    expect(screen().get('[data-testid="court-docket"]').text()).toContain(
      "480 XOR",
    );
    await press("case-resolve-escrow-dispute");
    const buyer = screen().get('[data-testid="ruling-buyer"]');
    for (const value of ["", "-1", "480.0000001", "abc"]) {
      await buyer.setValue(value);
      expect(reviewDisabled()).toBeDefined();
    }
    await buyer.setValue("300.5");
    expect(screen().get('[data-testid="ruling-seller"]').text()).toBe(
      "179.5 XOR",
    );
    await press("civic-review");
    expect(preparedAction()).toEqual({
      kind: "dispute_rule",
      escrowId: SECOND_CASE_CODE,
      assetDefinitionId: XOR,
      buyerAmount: "300.5",
      sellerAmount: "179.5",
      evidenceHashes: [],
    });
    await press("civic-confirm");
    expect(bridge.listCourtDisputes).toHaveBeenCalledTimes(2);
  });

  it("can give everything to one side", async () => {
    bridge.listCourtDisputes.mockResolvedValue(docketPage(judged()));
    await open();
    await press("case-resolve-escrow-dispute");
    await screen()
      .findAll("button")
      .find((button) => button.text() === "All to the seller")!
      .trigger("click");
    await press("civic-review");
    expect(preparedAction()).toMatchObject({
      buyerAmount: "0",
      sellerAmount: "480",
    });
  });

  it("warns a court member who is part of the case", async () => {
    bridge.listCourtDisputes.mockResolvedValue(
      docketPage(judged({ caller_role: "SELLER" })),
    );
    await open();
    const docket = screen().get('[data-testid="court-docket"]');
    expect(docket.text()).toContain("You are part of this case.");
    // Still possible, as on the ledger, but never the suggested button.
    expect(
      docket.get('[data-testid="case-resolve-escrow-dispute"]').classes(),
    ).toContain("ui-button-secondary");
  });

  it("offers a ruling in the docket only, never among a member's own cases", async () => {
    const own = judged({ caller_role: "SELLER" });
    bridge.listCourtDisputes.mockResolvedValue(docketPage(own));
    bridge.listEscrows.mockResolvedValue(escrowsPage(own));
    await open();
    expect(screen().findAll(".case")).toHaveLength(2);
    expect(
      screen().findAll('[data-testid="case-resolve-escrow-dispute"]'),
    ).toHaveLength(1);
  });

  it("shows a court member both sides and the evidence before the decision", async () => {
    bridge.listCourtDisputes.mockResolvedValue(docketPage(judged()));
    await open();
    const card = screen().get('[data-testid="court-docket"] .case').text();
    expect(card).toContain("seller-account");
    expect(card).toContain("buyer-account");
    expect(card).toMatch(/Evidence files\s*1/u);
  });

  it("checks a file against the evidence on record", async () => {
    const content = "the original contract";
    bridge.listCourtDisputes.mockResolvedValue(
      docketPage(
        judged({
          evidence_hashes: [
            EVIDENCE,
            hashContent(new TextEncoder().encode(content)),
          ],
        }),
      ),
    );
    await open();
    await pickFile(content);
    expect(screen().get('[data-testid="evidence-match"]').text()).toBe(
      "This is exactly one of the files on record.",
    );
  });

  it("shows a finished ruling to both sides", async () => {
    bridge.listEscrows.mockResolvedValue(
      escrowsPage(
        judged({
          status: "RESOLVED",
          caller_role: "BUYER",
          closed_at_ms: "1766600400000",
          actions: [],
          resolution: {
            resolver: "judge-account",
            buyer_amount: "300",
            seller_amount: "180",
            evidence_hashes: [],
            resolved_at_ms: "1766600400000",
          },
        }),
      ),
    );
    await open();
    // No case is running, so the page opens on the finished ones.
    expect(screen().text()).toContain("Decision of the court");
    expect(screen().text()).toContain("300 XOR");
    expect(screen().text()).toContain("180 XOR");
  });

  it("tells a new account to receive funds before it can trade", async () => {
    [bridge.listEscrows, bridge.listCourtDisputes].forEach((read) =>
      read.mockRejectedValueOnce(accountNotOnLedgerError()),
    );
    bridge.fetchAccountAssets.mockRejectedValueOnce(new Error("refused"));
    await open();
    const card = screen().get('[data-testid="courts-new-account"]');
    expect(card.text()).toContain("Your account is not on this network yet");
    expect(card.text()).toContain("After that you can start a protected sale");
    expect(screen().find('[data-testid="courts-error"]').exists()).toBe(false);
    expect(screen().text()).not.toContain("No cases yet");
    expect(
      screen().get('[data-testid="escrow-start"]').attributes("disabled"),
    ).toBeDefined();

    await press("new-account-check");
    expect(screen().find('[data-testid="courts-new-account"]').exists()).toBe(
      false,
    );
    expect(screen().find('[data-testid="courts-error"]').exists()).toBe(false);
    expect(
      screen().get('[data-testid="escrow-start"]').attributes("disabled"),
    ).toBeUndefined();
  });

  it("reports a failed court read without hiding the page", async () => {
    bridge.listCourtDisputes.mockRejectedValue(new Error("court read failed"));
    bridge.listEscrows.mockResolvedValue(
      escrowsPage(escrow({ caller_role: "SELLER", actions: [] })),
    );
    await open();
    expect(screen().get('[data-testid="courts-error"]').text()).toContain(
      "court read failed",
    );
    expect(screen().text()).toContain("100 XOR");
  });
});
