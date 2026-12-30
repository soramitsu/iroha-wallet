import { createPinia, setActivePinia } from "pinia";
import { beforeEach, describe, expect, it } from "vitest";
import { useCivicFailure } from "@/composables/useCivicFailure";

const rejected = (reason: string) =>
  `Transaction ${"ab".repeat(32)} rejected before finalized success. ${reason}`;

describe("civic failures in plain words", () => {
  beforeEach(() => setActivePinia(createPinia()));

  // Each reason is the text that the ledger returns for that refusal.
  it.each([
    [
      "the proposer's referendum `park-lights` has not closed",
      "Your last question is still running.",
    ],
    [
      "citizenship bond cannot be released while the citizen's referendum `park-lights` has not closed",
      "Your own question is still running. You can leave when it closes.",
    ],
    ["citizen not found", "Only citizens can do this."],
    ["bond amount below minimum", "a larger amount or a longer lock"],
    ["lock duration shorter than minimum", "a larger amount or a longer lock"],
    ["referendum not active", "Voting on this question is not open now."],
    ["referendum closed", "Voting on this question is not open now."],
    ["the invitation window closed", "The time to answer has passed."],
    ["the finding window closed", "The time to answer has passed."],
    ["not permitted: CanResolveEscrowDispute", "does not have permission"],
    ["only disputed escrows can be resolved", "This case has moved on"],
    ["escrow not found", "This case has moved on"],
    ["plain voting mode disabled by policy", "Voting is switched off"],
  ])("explains %s", (reason, sentence) => {
    const { explainFailure } = useCivicFailure();
    const text = explainFailure(rejected(reason), "rejected");
    expect(text).toContain(sentence);
    expect(text).not.toContain(reason);
  });

  it("separates what the ledger refused from what was never sent", () => {
    const { explainFailure } = useCivicFailure();
    expect(explainFailure("something new", "rejected")).toContain(
      "The network checked this and refused it.",
    );
    expect(explainFailure("something new", "failed")).toContain(
      "Nothing was signed.",
    );
  });
});
