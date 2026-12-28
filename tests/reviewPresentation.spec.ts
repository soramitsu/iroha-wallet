import { mount } from "@vue/test-utils";
import { createPinia } from "pinia";
import { expect, it } from "vitest";
import ConnectInstructions from "@/components/ConnectInstructions.vue";
import TransferAmounts from "@/components/TransferAmounts.vue";
import { reviewContext, holdings } from "./helpers/civicPage";
import { XOR } from "./helpers/civicFixtures";
import type { PreparedAssetTransfer } from "@/types/assetTransfer";

const feeAsset = "62Fk4FPcMuLvW5QjDGNF2a4jAmjM";
const review: PreparedAssetTransfer = {
  context: reviewContext,
  reviewToken: "test-token",
  reviewExpiresAtMs: 1000,
  observation: { ledgerTimeMs: 1, nextBlockHeight: 1, routeDataspaceId: 0 },
  transfer: {
    destinationAccountId: "recipient",
    assetDefinitionId: XOR,
    quantity: "1",
    memo: null,
  },
  feeLines: [
    { assetDefinitionId: feeAsset, kind: "nexus", maximumAmount: "0.05" },
  ],
  maximumDebits: [
    { assetDefinitionId: XOR, maximumAmount: "1" },
    { assetDefinitionId: feeAsset, maximumAmount: "0.05" },
  ],
};
it("shows the changed fee asset and exact per-asset debit and balance changes", async () => {
  const balances = holdings("9007199254740993.000000000000000001").items;
  const wrapper = mount(TransferAmounts, {
    global: { plugins: [createPinia()] },
    props: {
      review,
      balances: [
        ...balances,
        { ...balances[0], asset: feeAsset, scope: "dataspace:7" },
      ],
      previous: {
        feeLines: [
          {
            assetDefinitionId: XOR,
            kind: "pipeline_gas",
            maximumAmount: "0.1",
          },
        ],
        maximumDebits: [{ assetDefinitionId: XOR, maximumAmount: "1.1" }],
      },
    },
  });
  const rows = wrapper.findAll("table");
  expect(rows[0].get("small").text()).toBe("−0.1");
  expect(rows[0].get(".remaining td").text()).toBe(
    "9,007,199,254,740,992.000000000000000001",
  );
  expect(rows[1].get("small").text()).toBe("+0.05");
  expect(rows[1].get(".remaining td").text()).toBe("—");
  await wrapper.setProps({
    balances: [
      ...balances,
      { ...balances[0], asset: feeAsset, quantity: "0.04" },
    ],
  });
  expect(rows[1].get(".shortfall").text()).toBe(
    "This is more than your balance.",
  );
  await wrapper.setProps({
    previous: review,
    review: {
      ...review,
      feeLines: [],
      maximumDebits: [review.maximumDebits[0]],
    },
  });
  expect(wrapper.findAll("table")[1].get("small").text()).toBe("−0.05");
  expect(wrapper.findAll("table")[1].find(".remaining").exists()).toBe(false);
  expect(wrapper.get("td.changed").text()).toBe("0");
  await wrapper.setProps({ previous: null, balances: null });
  expect(wrapper.find(".remaining").exists()).toBe(false);
  expect(wrapper.text()).not.toContain("Previous");
  wrapper.unmount();
});

it("compares debit sums that exceed a single wire quantity", () => {
  const huge = 2n ** 511n;
  const before = { assetDefinitionId: XOR, maximumAmount: String(huge - 1n) };
  const after = { assetDefinitionId: XOR, maximumAmount: String(huge) };
  const wrapper = mount(TransferAmounts, {
    global: { plugins: [createPinia()] },
    props: {
      review: {
        ...review,
        transfer: { ...review.transfer, quantity: before.maximumAmount },
        feeLines: [
          { assetDefinitionId: XOR, kind: "nexus", maximumAmount: "1" },
        ],
        maximumDebits: [after],
      },
      previous: { feeLines: [], maximumDebits: [before] },
      balances: holdings(before.maximumAmount).items,
    },
  });
  expect(wrapper.get(".total small").text()).toBe("+1");
  expect(wrapper.find(".shortfall").exists()).toBe(true);
  wrapper.unmount();
});

it("preserves ordered SDK terms, warnings, repeated fields and plain text across instruction types", () => {
  const wrapper = mount(ConnectInstructions, {
    global: { plugins: [createPinia()] },
    props: {
      review: {
        warnings: ["Check recipient", "Check quantity"],
        instructions: [
          {
            index: 1,
            kind: "transfer",
            title: "Transfer asset",
            fields: [
              { label: "from", value: "source" },
              { label: "to", value: "destination" },
              { label: "quantity", value: "13.5" },
            ],
            json: null,
          },
          {
            index: 2,
            kind: "grant_permission",
            title: "Grant CanMint",
            fields: [
              { label: "to", value: "recipient" },
              { label: "permission", value: "CanMint" },
              { label: "payload", value: "<button>Approve</button>" },
            ],
            json: null,
          },
          {
            index: 3,
            kind: "settlement",
            title: "Settlement",
            fields: [
              { label: "leg", value: "a" },
              { label: "leg", value: "b" },
            ],
            json: null,
          },
          {
            index: 4,
            kind: "game_settlement",
            title: "Settle game session",
            fields: [{ label: "Winning slots", value: "0, 1" }],
            json: null,
          },
        ],
      },
    },
  });
  expect(wrapper.findAll("h3").map((item) => item.text())).toEqual([
    "1. Transfer asset",
    "2. Grant CanMint",
    "3. Settlement",
    "4. Settle game session",
  ]);
  expect(wrapper.get('[data-instruction="transfer"]').text()).toContain(
    "quantity: 13.5",
  );
  expect(wrapper.get('[data-instruction="grant_permission"]').text()).toContain(
    "payload: <button>Approve</button>",
  );
  expect(wrapper.find("button").exists()).toBe(false);
  expect(
    wrapper.findAll('[data-field="leg"] dd').map((field) => field.text()),
  ).toEqual(["a", "b"]);
  expect(wrapper.text()).toContain("Check recipient");
  expect(wrapper.text()).toContain("Check quantity");
  expect(
    wrapper.get('[data-instruction="game_settlement"] .kv-label').text(),
  ).toBe("Winning slots");
  wrapper.unmount();
});
