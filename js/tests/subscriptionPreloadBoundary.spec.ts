import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

const preloadSource = readFileSync(
  resolve(process.cwd(), "electron/preload.ts"),
  "utf8",
);

const sourceBetween = (start: string, end: string): string => {
  const startIndex = preloadSource.indexOf(start);
  const endIndex = preloadSource.indexOf(end, startIndex + start.length);
  expect(startIndex).toBeGreaterThanOrEqual(0);
  expect(endIndex).toBeGreaterThan(startIndex);
  return preloadSource.slice(startIndex, endIndex);
};

describe("subscription preload boundary", () => {
  it("decodes exact raw current list and detail responses", () => {
    const reads = sourceBetween(
      "const buildCollectionEndpoint",
      "const postExactSubscriptionDraft",
    );

    expect(reads).toContain("ListQuery.from({");
    expect(reads).not.toMatch(/count_mode|offset/u);
    expect(reads).toContain("decodeSubscriptionPlanListResponse(");
    expect(reads).toContain("decodeSubscriptionListResponse(");
    expect(reads).toContain("decodeSubscriptionListItemResponse(");
    expect(reads).not.toContain(".listSubscriptionPlans(");
    expect(reads).not.toContain(".listSubscriptions(");
    expect(reads).not.toContain(".getSubscription(");
  });

  it("validates exact authenticated drafts before fee quoting and signing", () => {
    const create = sourceBetween(
      "const createSubscriptionOnTorii",
      "const postSubscriptionActionToTorii",
    );
    const action = sourceBetween(
      "const postSubscriptionActionToTorii",
      "const reconcileSubscriptionMutationOnTorii",
    );

    expect(create).toContain("postExactSubscriptionDraft({");
    expect(action).toContain("postExactSubscriptionDraft({");
    expect(create).not.toContain(".createSubscription(");
    expect(action).not.toMatch(
      /\.(?:pauseSubscription|resumeSubscription|cancelSubscription|keepSubscription|chargeSubscriptionNow)\(/u,
    );
    for (const [mutation, decoder] of [
      [create, "decodeSubscriptionCreateMutationDraft("],
      [action, "decodeSubscriptionActionMutationDraft("],
    ]) {
      expect(mutation).toContain("subscriptionMutations.execute(scopeKey");
      expect(mutation).toContain(
        "...subscriptionMutationSteps(writeConnection,",
      );
      expect(mutation.indexOf(decoder)).toBeGreaterThan(
        mutation.indexOf("postExactSubscriptionDraft({"),
      );
      expect(mutation.indexOf("return { draft, plan:")).toBeGreaterThan(
        mutation.indexOf(decoder),
      );
      expect(mutation).not.toContain("quoteAndSubmitInstructions(");
    }
    const steps = sourceBetween(
      "const subscriptionMutationSteps",
      "const normalizeSubscriptionMutationAction",
    );
    expect(steps).toContain("quoteAndSubmitInstructions({");
    expect(steps).toContain("instructions: draft.decoded_instructions");
    expect(preloadSource).not.toContain("/v1/pipeline/preflight");
  });

  it("decodes draft account identities with the verified network prefix", () => {
    for (const [start, end] of [
      [
        "const createSubscriptionOnTorii",
        "const postSubscriptionActionToTorii",
      ],
      [
        "const postSubscriptionActionToTorii",
        "const reconcileSubscriptionMutationOnTorii",
      ],
    ]) {
      const mutation = sourceBetween(start, end);
      expect(mutation).toMatch(
        /decodeDraftInstruction\(\s*instruction,\s*writeConnection\.networkPrefix,?\s*\)/u,
      );
      expect(mutation).toMatch(
        /inspectSubscriptionTriggerAction\(\s*encodedAction,\s*writeConnection\.networkPrefix,?\s*\)/u,
      );
    }
  });
});
