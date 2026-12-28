import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import ValidatorStakingView from "@/views/ValidatorStakingView.vue";
import StakingView from "@/views/StakingView.vue";
import { translate } from "@/i18n/messages";
import { useEndpointStore } from "@/stores/endpoint";
import { useSessionStore } from "@/stores/session";

const getNexusLifecycleMock = vi.fn();
const fetchAccountAssetsMock = vi.fn();
const getNexusPublicLaneValidatorsMock = vi.fn();
const getNexusPublicLaneRewardsMock = vi.fn();
const getNexusPublicLaneStakeMock = vi.fn();
const prepareStakingMock = vi.fn();
const confirmStakingMock = vi.fn();
const cancelStakingMock = vi.fn();
const terms = {
  operator_commission_bps: 250,
};
const XOR_ASSET_DEFINITION_ID = "6TEAJqbb8oEPmLncoNiMRbLEK6tw";
const NETWORK_ID =
  "hash:4978D0BD15FC32B834672B27BBD8A03653B1DF060A1EEE7E9374D29AF3886D91#6774";
const finalizedTransaction = (hashCharacter: string) => {
  const hash = hashCharacter.repeat(64);
  return {
    hash,
    finality: {
      status: "finalized" as const,
      transactionHash: hash,
      blockHeight: 17,
      blockHash: "f".repeat(64),
      finalizedBlockHeight: 19,
    },
  };
};

vi.mock("@/services/iroha", async () => ({
  ...(await import("./helpers/accountAddressBridge")).accountAddressBridge,
  getNexusLifecycle: (toriiUrl: string) => getNexusLifecycleMock(toriiUrl),
  fetchAccountAssets: (input: unknown) => fetchAccountAssetsMock(input),
  getNexusPublicLaneValidators: (input: unknown) =>
    getNexusPublicLaneValidatorsMock(input),
  getNexusPublicLaneRewards: (input: unknown) =>
    getNexusPublicLaneRewardsMock(input),
  getNexusPublicLaneStake: (input: unknown) =>
    getNexusPublicLaneStakeMock(input),
  prepareStaking: (input: unknown) => prepareStakingMock(input),
  confirmStaking: (input: unknown) => confirmStakingMock(input),
  cancelStaking: () => cancelStakingMock(),
}));

const t = (key: string, params?: Record<string, string | number>) =>
  translate("en-US", key, params);

const StakingViewHarness = defineComponent({
  components: { StakingView, ValidatorStakingView },
  props: { npos: Boolean },
  template: `
    <div data-testid="staking-view-harness">
      <header aria-label="Route header">
        <div id="route-header-actions"></div>
      </header>
      <main><ValidatorStakingView v-if="npos"/><StakingView v-else/></main>
    </div>
  `,
});

const mountedWrappers: Array<{ unmount: () => void }> = [];

describe("StakingView", () => {
  beforeEach(() => {
    document.body.replaceChildren();
    getNexusLifecycleMock.mockReset();
    fetchAccountAssetsMock.mockReset();
    getNexusPublicLaneValidatorsMock.mockReset();
    getNexusPublicLaneRewardsMock.mockReset();
    getNexusPublicLaneStakeMock.mockReset();
    prepareStakingMock
      .mockReset()
      .mockImplementation(async ({ context, action }) => ({
        context,
        action,
        amount: action.amount ?? "1.5",
        token: "review",
        validUntilHeight: "21",
        fees: [
          { assetDefinitionId: XOR_ASSET_DEFINITION_ID, maximumAmount: "0.01" },
        ],
        maximumDebits: [
          { assetDefinitionId: XOR_ASSET_DEFINITION_ID, maximumAmount: "3.01" },
        ],
      }));
    confirmStakingMock.mockReset();
    cancelStakingMock.mockReset();

    getNexusLifecycleMock.mockResolvedValue({
      version: 1,
      runtime_catalog_hash: null,
      // lane_count is the exclusive lane-id bound, not the number of entries.
      lane_count: 8,
      lanes: [
        {
          id: 7,
          shard_id: null,
          dataspace_id: "1",
          alias: "Primary",
          description: "Primary lane",
          visibility: "public",
          lane_type: "default_public",
          governance: null,
          settlement: "xor",
          storage: "full_replica",
          proof_scheme: "sorafs_por_blake3",
          manifest_policy: "strict",
          confidential_compute: null,
          scheduler: null,
          settlement_buffer: null,
          metadata: {},
        },
      ],
      catalog_hash:
        "hash:59121A39E8EADD78D47F29F8E0DC978971ADA23E08D595D5AE24933768B5EAF1#7396",
      incarnations: [
        {
          lane_id: 7,
          incarnation:
            "hash:B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3B3#F840",
        },
      ],
      incarnation_root:
        "hash:C2EC402EDAC329D36F7BF97859AE1CFA335439EF0B73354DAB8162CF139CE14D#ED0D",
    });
    fetchAccountAssetsMock.mockResolvedValue({
      items: [
        {
          asset: XOR_ASSET_DEFINITION_ID,
          account_id: "test-holder",
          scope: "global",
          quantity: "10",
        },
      ],
      nextCursor: null,
    });
    getNexusPublicLaneValidatorsMock.mockResolvedValue({
      lane_id: 7,
      total: 1,
      items: [
        {
          lane_id: 7,
          validator: "validator@wonderland",
          peer_id: "peer:validator",
          stake_account: "stake@wonderland",
          total_stake: "100",
          self_stake: "10",
          status: {
            type: "Active",
          },
          activation_height: 1,
          election_exit_height: null,
          deactivation_height: null,
          authority_source: "staking",
          metadata: terms,
        },
      ],
    });
    getNexusPublicLaneRewardsMock.mockResolvedValue({
      lane_id: 7,
      total: 0,
      items: [],
    });
    getNexusPublicLaneStakeMock.mockResolvedValue({
      lane_id: 7,
      total: 0,
      items: [],
    });

    setActivePinia(createPinia());
  });

  afterEach(() => {
    for (const wrapper of mountedWrappers.splice(0)) {
      wrapper.unmount();
    }
    document.body.replaceChildren();
  });

  const mountView = (
    accountId = "alice@wonderland",
    endpointOptions?: {
      npos?: boolean;
      stakingWrites?: boolean;
      writeAllowed?: boolean;
      assetDefinitionId?: string;
      chainId?: string;
      networkId?: string;
      networkPrefix?: number;
    },
  ) => {
    const pinia = createPinia();
    setActivePinia(pinia);
    const session = useSessionStore();
    session.$patch({
      connection: {
        toriiUrl: "http://localhost:8080",
        chainId: endpointOptions?.chainId ?? "chain",
        networkId: endpointOptions?.networkId ?? NETWORK_ID,
        assetDefinitionId:
          endpointOptions?.assetDefinitionId ?? XOR_ASSET_DEFINITION_ID,
        networkPrefix: endpointOptions?.networkPrefix ?? 369,
      },
      accounts: [
        {
          displayName: "Alice",
          domain: "wonderland",
          accountId,
          publicKeyHex: "ab".repeat(32),
        },
      ],
      activeAccountId: accountId,
    });
    const writeAllowed = endpointOptions?.writeAllowed !== false;
    const stakingWrites = endpointOptions?.stakingWrites !== false;
    useEndpointStore().$patch({
      state: "ready",
      inspection: {
        schema: "iroha.wallet.endpoint-inspection.v1",
        toriiUrl: "http://localhost:8080",
        expected: {
          chainId: endpointOptions?.chainId ?? "chain",
          networkId: endpointOptions?.networkId ?? NETWORK_ID,
          networkPrefix: endpointOptions?.networkPrefix ?? 369,
        },
        observed: writeAllowed
          ? {
              chainId: endpointOptions?.chainId ?? "chain",
              networkId: endpointOptions?.networkId ?? NETWORK_ID,
              networkPrefix: endpointOptions?.networkPrefix ?? 369,
            }
          : null,
        identityStatus: writeAllowed ? "matched" : "unverified",
        accessMode: writeAllowed ? "read-write" : "read-only",
        checkedAtMs: 1,
        evidence: [],
        diagnostic: {
          code: writeAllowed
            ? "endpoint_identity_matched"
            : "endpoint_identity_unverified",
          message: writeAllowed
            ? "Endpoint identity matched."
            : "Endpoint identity is not verified.",
        },
        features: {
          stakingWrites: {
            supported: stakingWrites,
            source: "openapi",
            requiredOperations: ["POST /v1/pipeline/transactions"],
            missingOperations: stakingWrites
              ? []
              : ["POST /v1/pipeline/transactions"],
          },
        },
      },
    } as any);
    const wrapper = mount(StakingViewHarness, {
      props: { npos: endpointOptions?.npos },
      attachTo: document.body,
      global: {
        plugins: [pinia],
        stubs: {
          RouterLink: {
            props: ["to", "custom"],
            template: '<slot :href="to" :navigate="()=>{}" />',
          },
        },
      },
    });
    mountedWrappers.push(wrapper);
    return wrapper;
  };

  const switchToBob = async () => {
    const session = useSessionStore();
    session.$patch({
      accounts: [
        ...session.accounts,
        {
          displayName: "Bob",
          domain: "wonderland",
          accountId: "bob@wonderland",
          publicKeyHex: "ef".repeat(32),
        },
      ],
      activeAccountId: "bob@wonderland",
    });
    await flushPromises();
  };

  const getStakeBalanceRow = (wrapper: ReturnType<typeof mount>) =>
    wrapper.get('[data-testid="staking-available-balance"]');

  const getRewardsAmountCell = (wrapper: ReturnType<typeof mount>) => {
    const row = wrapper.find(".staking-rewards-card tbody tr");
    if (!row.exists()) {
      throw new Error("Rewards row not found");
    }
    return row.findAll("td")[1];
  };

  // Retired default-view copy: jargon, the duplicate balance row, the
  // always-unavailable unbond delay, and the dead-end unbond tab.
  const RETIRED_DEFAULT_COPY = [
    "Nominated proof of stake",
    "Bonded across lane",
    "Stake Token Balance",
    "Unbond Delay",
    "Pending Unbonds",
    "Validator nominations",
    "Unbond scheduling is unavailable because policy is not public.",
  ];
  // Visible copy says Stake / Unstake / Withdraw, never bond or finalize.
  const PROTOCOL_ACTION_JARGON =
    /\b(?:un)?bond(?:ed|ing|s)?\b|\bfinali[sz]e\b/iu;

  const stakingAccountShare = (
    overrides: Partial<{
      validator: string;
      bonded: string;
      pending_unbonds: Array<{
        request_id: string;
        amount: string;
        release_at_ms: number;
      }>;
    }> = {},
  ) => ({
    lane_id: 7,
    validator: "validator@wonderland",
    staker: "alice@wonderland",
    bonded: "4",
    metadata: {},
    pending_unbonds: [],
    ...overrides,
  });

  const getStatForLabel = (
    wrapper: ReturnType<typeof mount>,
    labelText: string,
  ) => {
    const stat = wrapper
      .findAll(".staking-stat")
      .find((node) => node.text().includes(labelText));
    if (!stat) {
      throw new Error(`${labelText} stat not found`);
    }
    return stat;
  };

  const getInputForLabel = (
    wrapper: ReturnType<typeof mount>,
    labelText: string,
  ) => {
    const label = wrapper
      .findAll("label")
      .find((node) => node.text().includes(labelText));
    if (!label) {
      throw new Error(`${labelText} label not found`);
    }
    const input = label.find("input");
    if (!input.exists()) {
      throw new Error(`${labelText} input not found`);
    }
    return input;
  };

  it("renders one refresh action in the route header without an inline title", async () => {
    const wrapper = mountView();
    await flushPromises();

    const headerActions = wrapper.get("#route-header-actions");
    expect(headerActions.get("a").attributes("href")).toBe(
      "/staking/validators",
    );
    const refreshButtons = wrapper
      .findAll("button")
      .filter((button) => button.text() === t("Refresh"));

    expect(refreshButtons).toHaveLength(1);
    expect(headerActions.get("button").text()).toBe(t("Refresh"));
    expect(
      wrapper.find(".staking-shell > .ui-route-header-action").exists(),
    ).toBe(false);
    expect(wrapper.find(".staking-shell h1").exists()).toBe(false);

    await headerActions.get("button").trigger("click");
    await flushPromises();
    expect(fetchAccountAssetsMock).toHaveBeenCalledTimes(2);
  });

  it("ignores stale refresh payload after active account switch", async () => {
    let resolveAliceAssets: (value: unknown) => void = () => {};
    const aliceAssetsDeferred = new Promise((resolve) => {
      resolveAliceAssets = resolve;
    });
    fetchAccountAssetsMock.mockReturnValueOnce(aliceAssetsDeferred);
    fetchAccountAssetsMock.mockResolvedValueOnce({
      items: [
        {
          asset: XOR_ASSET_DEFINITION_ID,
          account_id: "test-holder",
          scope: "global",
          quantity: "20",
        },
      ],
      nextCursor: null,
    });

    const wrapper = mountView();
    await flushPromises();

    await switchToBob();
    await flushPromises();
    expect(getStakeBalanceRow(wrapper).text()).toContain("20 XOR");

    resolveAliceAssets({
      items: [
        {
          asset: XOR_ASSET_DEFINITION_ID,
          account_id: "test-holder",
          scope: "global",
          quantity: "1",
        },
      ],
      nextCursor: null,
    });
    await flushPromises();
    await flushPromises();

    expect(getStakeBalanceRow(wrapper).text()).toContain("20 XOR");
    expect(wrapper.text()).toContain("bob@wonderland");
  });

  it("ignores stale refresh error after active account switch", async () => {
    let rejectAliceAssets: (reason: unknown) => void = () => {};
    const aliceAssetsDeferred = new Promise((_, reject) => {
      rejectAliceAssets = reject;
    });
    fetchAccountAssetsMock.mockReturnValueOnce(aliceAssetsDeferred);
    fetchAccountAssetsMock.mockResolvedValueOnce({
      items: [
        {
          asset: XOR_ASSET_DEFINITION_ID,
          account_id: "test-holder",
          scope: "global",
          quantity: "20",
        },
      ],
      nextCursor: null,
    });

    const wrapper = mountView();
    await flushPromises();

    await switchToBob();
    await flushPromises();
    expect(getStakeBalanceRow(wrapper).text()).toContain("20 XOR");

    rejectAliceAssets(new Error("assets down"));
    await flushPromises();
    await flushPromises();

    expect(getStakeBalanceRow(wrapper).text()).toContain("20 XOR");
    expect(wrapper.text()).not.toContain("assets down");
  });

  it("ignores stale lane-data payload after active account switch", async () => {
    fetchAccountAssetsMock.mockResolvedValue({
      items: [
        {
          asset: XOR_ASSET_DEFINITION_ID,
          account_id: "test-holder",
          scope: "global",
          quantity: "20",
        },
      ],
      nextCursor: null,
    });
    let resolveAliceRewards: (value: unknown) => void = () => {};
    const aliceRewardsDeferred = new Promise((resolve) => {
      resolveAliceRewards = resolve;
    });
    getNexusPublicLaneRewardsMock.mockReturnValueOnce(aliceRewardsDeferred);
    getNexusPublicLaneRewardsMock.mockResolvedValueOnce({
      lane_id: 7,
      total: 1,
      items: [
        {
          lane_id: 7,
          account: "bob@wonderland",
          asset: XOR_ASSET_DEFINITION_ID,
          claimable: true,
          amount: "20",
        },
      ],
    });
    getNexusPublicLaneStakeMock.mockResolvedValue({
      lane_id: 7,
      total: 0,
      items: [],
    });

    const wrapper = mountView();
    await flushPromises();

    await switchToBob();
    await flushPromises();

    expect(getRewardsAmountCell(wrapper)?.text()).toBe("20");
    expect(wrapper.text()).toContain("bob@wonderland");

    resolveAliceRewards({
      lane_id: 7,
      total: 1,
      items: [
        {
          lane_id: 7,
          account: "alice@wonderland",
          asset: XOR_ASSET_DEFINITION_ID,
          claimable: true,
          amount: "1",
        },
      ],
    });
    await flushPromises();
    await flushPromises();

    expect(getRewardsAmountCell(wrapper)?.text()).toBe("20");
    expect(wrapper.text()).toContain("bob@wonderland");
  });

  it("clears stale staking bootstrap state when account context is missing", async () => {
    const wrapper = mountView();
    await flushPromises();

    expect(getStakeBalanceRow(wrapper).text()).toContain("10 XOR");

    const session = useSessionStore();
    session.$patch({ activeAccountId: null });
    await flushPromises();
    await flushPromises();

    expect(wrapper.text()).toContain(t("Set up network and wallet first."));
    expect(getStakeBalanceRow(wrapper).text()).toContain(t("Unavailable"));
    expect(
      wrapper.get("#staking-group-select").attributes("disabled"),
    ).toBeDefined();
    expect(
      wrapper.get('[data-testid="staking-validator-summary"]').text(),
    ).not.toContain("validato");
  });

  it("keeps public lane data when the wallet balance request fails", async () => {
    const wrapper = mountView();
    await flushPromises();

    expect(getStakeBalanceRow(wrapper).text()).toContain("10 XOR");

    fetchAccountAssetsMock.mockRejectedValueOnce(new Error("assets down"));
    const refreshButton = wrapper
      .findAll("button")
      .find((node) => node.text() === t("Refresh"));
    if (!refreshButton) {
      throw new Error("Refresh button not found");
    }

    await refreshButton.trigger("click");
    await flushPromises();
    await flushPromises();

    expect(wrapper.text()).toContain(t("Wallet stake balance is unavailable."));
    expect(getStakeBalanceRow(wrapper).text()).toContain(t("Unavailable"));
    expect(getStakeBalanceRow(wrapper).text()).not.toContain("0 XOR");
    expect(wrapper.get('[data-testid="staking-assets-error"]').text()).toBe(
      "assets down",
    );
    expect(wrapper.text()).toContain("validator@wonderland");
    expect(
      wrapper.get("#staking-group-select").attributes("disabled"),
    ).toBeUndefined();
  });

  it("uses the pinned SORA XOR definition even when the default transfer asset is blank", async () => {
    const wrapper = mountView("alice@wonderland", { assetDefinitionId: "" });
    await flushPromises();
    expect(getStakeBalanceRow(wrapper).text()).toContain("10 XOR");
    fetchAccountAssetsMock.mockResolvedValue({
      items: [
        {
          asset: "62Fk4FPcMuLvW5QjDGNF2a4jAmjM",
          quantity: "20",
          scope: "global",
        },
      ],
      nextCursor: null,
    });
    await wrapper.get("#route-header-actions button").trigger("click");
    await flushPromises();
    expect(getStakeBalanceRow(wrapper).text()).toContain(t("Unavailable"));
  });

  it("renders lifecycle validators while unstaking policy is unavailable", async () => {
    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(wrapper.text()).toContain("validator@wonderland");
    expect(wrapper.get(".stake-unstake-note").text()).toBe(
      t(
        "Unstaking is not available yet because the network has not published its unstaking rules.",
      ),
    );
    expect(wrapper.find(".staking-status-message").exists()).toBe(false);
    for (const key of RETIRED_DEFAULT_COPY) {
      expect(wrapper.text(), key).not.toContain(t(key));
    }
    expect(wrapper.text()).not.toMatch(PROTOCOL_ACTION_JARGON);

    // New unbond scheduling stays disabled: nothing can start an unstake,
    // and Withdraw only appears for an existing pending request.
    expect(wrapper.find('[role="tablist"]').exists()).toBe(false);
    expect(wrapper.find('[data-testid="staking-withdraw"]').exists()).toBe(
      false,
    );
    expect(
      wrapper
        .findAll("button")
        .filter((button) => /unstake|unbond/iu.test(button.text())),
    ).toHaveLength(0);
  });

  it("keeps validators visible when lane rewards are unavailable", async () => {
    getNexusPublicLaneRewardsMock.mockRejectedValue(
      new Error("503 route_unavailable"),
    );

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(wrapper.text()).toContain("validator@wonderland");
    expect(wrapper.text()).toContain("503 route_unavailable");
    expect(wrapper.find('[role="listbox"]').exists()).toBe(true);
    expect(wrapper.get('[data-testid="staking-rewards-error"]').text()).toBe(
      "503 route_unavailable",
    );
    expect(wrapper.get(".staking-rewards-card").text()).toContain(
      t("Unavailable"),
    );
    expect(wrapper.get(".staking-rewards-card").text()).not.toContain(
      t("No pending rewards for this lane/account."),
    );
  });

  it("does not render a failed validator read as an empty live lane", async () => {
    getNexusPublicLaneValidatorsMock.mockRejectedValue(
      new Error("validator route down"),
    );

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(wrapper.get('[data-testid="staking-validators-error"]').text()).toBe(
      "validator route down",
    );
    expect(wrapper.text()).not.toContain(
      t("No validators found for this lane."),
    );
    expect(wrapper.find('[role="listbox"]').exists()).toBe(false);
  });

  it("preserves same-context validators and their error when another lane read succeeds", async () => {
    const wrapper = mountView();
    await flushPromises();
    await flushPromises();
    expect(wrapper.text()).toContain("validator@wonderland");

    getNexusPublicLaneValidatorsMock.mockRejectedValueOnce(
      new Error("validator refresh down"),
    );
    const refreshButton = wrapper
      .findAll("button")
      .find((node) => node.text() === t("Refresh"));
    if (!refreshButton) {
      throw new Error("Refresh button not found");
    }
    await refreshButton.trigger("click");
    await flushPromises();
    await flushPromises();

    expect(getNexusPublicLaneRewardsMock).toHaveBeenCalledTimes(2);
    expect(wrapper.text()).toContain("validator@wonderland");
    expect(wrapper.get('[data-testid="staking-validators-error"]').text()).toBe(
      "validator refresh down",
    );
  });

  it("marks lane stake unavailable instead of showing a false zero", async () => {
    getNexusPublicLaneStakeMock.mockImplementation(
      (input: { validator?: string }) =>
        input.validator
          ? Promise.resolve({
              lane_id: 7,
              total: 0,
              items: [],
            })
          : Promise.reject(new Error("lane stake down")),
    );

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(wrapper.get('[data-testid="staking-lane-stake-error"]').text()).toBe(
      "lane stake down",
    );
    const stakedStat = getStatForLabel(wrapper, t("Staked"));
    expect(stakedStat.text()).toContain(t("Unavailable"));
    expect(stakedStat.text()).not.toContain("0 XOR");
  });

  it("marks selected-validator stake unavailable instead of showing an empty position", async () => {
    getNexusPublicLaneStakeMock.mockImplementation(
      (input: { validator?: string }) =>
        input.validator
          ? Promise.reject(new Error("wallet stake down"))
          : Promise.resolve({
              lane_id: 7,
              total: 0,
              items: [],
            }),
    );

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(
      wrapper.get('[data-testid="staking-selected-stake-error"]').text(),
    ).toBe("wallet stake down");
    const stakedWithValidator = wrapper
      .get('[data-testid="staking-selected-validator-facts"]')
      .findAll("div")
      .find((node) => node.text().includes(t("Staked with this validator")));
    expect(stakedWithValidator?.text()).toContain(t("Unavailable"));
    expect(stakedWithValidator?.text()).not.toContain("0 XOR");
    expect(wrapper.find('[data-testid="staking-withdraw"]').exists()).toBe(
      false,
    );
    expect(wrapper.text()).not.toContain(
      t("No pending unbond requests for the selected validator."),
    );
  });

  it("keeps staking reads available but blocks writes missing from endpoint capabilities", async () => {
    const wrapper = mountView("alice@wonderland", {
      stakingWrites: false,
    });
    await flushPromises();
    await flushPromises();

    expect(getNexusPublicLaneValidatorsMock).toHaveBeenCalled();
    expect(getNexusPublicLaneStakeMock).toHaveBeenCalled();
    expect(wrapper.text()).toContain("validator@wonderland");
    expect(
      wrapper.get('[data-testid="staking-write-prerequisite"]').text(),
    ).toBe(
      t(
        "This endpoint does not advertise the required staking write operations.",
      ),
    );

    const bondButton = wrapper
      .get("#staking-panel-bond")
      .get("[data-ui-primary-action]");
    expect(bondButton.attributes("disabled")).toBeDefined();

    (bondButton.element as HTMLButtonElement).disabled = false;
    await bondButton.trigger("click");
    await flushPromises();
    expect(prepareStakingMock).not.toHaveBeenCalled();
  });

  it("blocks staking mutations when endpoint identity is read-only", async () => {
    const wrapper = mountView("alice@wonderland", {
      writeAllowed: false,
    });
    await flushPromises();
    await flushPromises();

    expect(getNexusPublicLaneValidatorsMock).toHaveBeenCalled();
    expect(
      wrapper.get('[data-testid="staking-write-prerequisite"]').text(),
    ).toBe("Endpoint identity is not verified.");
    expect(
      wrapper
        .get("#staking-panel-bond")
        .get("[data-ui-primary-action]")
        .attributes("disabled"),
    ).toBeDefined();
    expect(prepareStakingMock).not.toHaveBeenCalled();
  });

  it("does not treat a separate stake account as this wallet's validator authority", async () => {
    const wrapper = mountView("stake@wonderland");
    await flushPromises();
    await flushPromises();

    expect(wrapper.find(".validator-operator-card .status-pill").text()).toBe(
      t("Not registered"),
    );
    const selectButton = wrapper
      .findAll("button")
      .find((node) => node.text() === t("Select my validator"));
    if (!selectButton) {
      throw new Error("Select my validator button not found");
    }
    expect(selectButton.attributes("disabled")).toBeDefined();
  });

  const expectedContext = {
    toriiUrl: "http://localhost:8080",
    chainId: "chain",
    networkId: NETWORK_ID,
    networkPrefix: 369,
    laneId: 7,
    accountId: "alice@wonderland",
  };
  const confirm = async () => {
    expect(confirmStakingMock).not.toHaveBeenCalled();
    const button = document.querySelector<HTMLButtonElement>(
      '[data-testid="staking-confirm"]',
    );
    expect(button).toBeTruthy();
    button!.click();
    await flushPromises();
  };
  it("submits a NetworkId- and lane-bound stake request", async () => {
    confirmStakingMock.mockResolvedValue(finalizedTransaction("b"));

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    const amountInput = getInputForLabel(wrapper, t("Amount (XOR)"));
    await amountInput.setValue("2");
    const stakeButton = wrapper
      .get("#staking-panel-bond")
      .get("[data-ui-primary-action]");
    expect(stakeButton.text()).toBe(t("Stake XOR"));
    await stakeButton.trigger("click");
    await flushPromises();

    expect(prepareStakingMock).toHaveBeenCalledWith({
      context: expectedContext,
      action: {
        kind: "bond",
        validator: "validator@wonderland",
        peerId: "peer:validator",
        amount: "2",
        delegation: { commissionBps: 250 },
      },
    });
    expect(document.querySelector("dialog")?.textContent).toContain("0.01 XOR");
    await confirm();
    expect(confirmStakingMock).toHaveBeenCalledWith({
      token: "review",
      context: expectedContext,
    });
    expect(fetchAccountAssetsMock).toHaveBeenCalledTimes(2);
    expect(wrapper.text()).toContain(
      t("Stake finalized in block {block}: {hash}", {
        block: 17,
        hash: "b".repeat(64),
      }),
    );
    expect((amountInput.element as HTMLInputElement).value).toBe("");
  });

  it("rejects a zero stake amount before any transaction is built", async () => {
    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    await getInputForLabel(wrapper, t("Amount (XOR)")).setValue("0");
    await wrapper
      .get("#staking-panel-bond")
      .get("[data-ui-primary-action]")
      .trigger("click");
    await flushPromises();

    expect(prepareStakingMock).not.toHaveBeenCalled();
    expect(wrapper.text()).toContain(
      t("{label} must be greater than zero.", { label: t("Amount") }),
    );
  });

  it("puts the amount, Max, and Stake XOR first with an eligible validator", async () => {
    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    const firstCard = wrapper.get(".staking-overview > section:first-child");
    expect(firstCard.classes()).toContain("staking-command-card");
    const controls = firstCard
      .findAll("input, button")
      .map((node) => node.element);
    const amountInput = getInputForLabel(wrapper, t("Amount (XOR)")).element;
    const maxButton = firstCard
      .findAll("button")
      .find((node) => node.text() === t("Max"))?.element;
    const stakeButton = firstCard.get("[data-ui-primary-action]").element;
    const changeButton = firstCard.get(
      '[data-testid="staking-change-validator"]',
    ).element;
    expect(controls.slice(0, 4)).toEqual([
      amountInput,
      maxButton,
      stakeButton,
      changeButton,
    ]);

    const summary = wrapper.get('[data-testid="staking-validator-summary"]');
    expect(summary.text()).toContain(t("Validator"));
    expect(summary.text()).toContain("validato…nderland");
    expect(summary.text()).not.toContain(t("(recommended)"));
    expect(summary.get("strong").attributes("title")).toBe(
      "validator@wonderland",
    );
    expect(changeButton.textContent?.trim()).toBe(t("Change"));

    // Lane, dataspace, validator list, and validator facts stay behind Change.
    const chooser = wrapper.get("#staking-validator-chooser");
    expect(chooser.isVisible()).toBe(false);
    expect(chooser.find("#staking-group-select").exists()).toBe(true);
    expect(chooser.find('[role="listbox"]').exists()).toBe(true);
    expect(
      chooser.find('[data-testid="staking-selected-validator-facts"]').exists(),
    ).toBe(true);

    await firstCard
      .findAll("button")
      .find((node) => node.text() === t("Max"))
      ?.trigger("click");
    expect((amountInput as HTMLInputElement).value).toBe("10");
  });

  it("blocks staking and still shows positions when an exiting validator is chosen", async () => {
    const activeValidator = {
      lane_id: 7,
      validator: "validator@wonderland",
      peer_id: "peer:validator",
      stake_account: "stake@wonderland",
      total_stake: "100",
      self_stake: "10",
      status: {
        type: "Active" as const,
      },
      activation_height: 1,
      election_exit_height: null,
      deactivation_height: null,
      authority_source: "staking",
      metadata: terms,
    };
    getNexusPublicLaneValidatorsMock.mockResolvedValue({
      lane_id: 7,
      total: 2,
      items: [
        activeValidator,
        {
          ...activeValidator,
          validator: "exiting@wonderland",
          peer_id: "peer:exiting",
          status: { ...activeValidator.status, type: "Exiting" as const },
        },
      ],
    });

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    const summary = () =>
      wrapper.get('[data-testid="staking-validator-summary"]');
    expect(wrapper.get(".stake-submit").attributes("disabled")).toBeUndefined();

    await wrapper
      .get('[data-testid="staking-change-validator"]')
      .trigger("click");
    const exitingOption = wrapper
      .findAll('[role="option"]')
      .find((node) => node.text().includes("exiting@wonderland"));
    await exitingOption?.trigger("click");
    await flushPromises();

    expect(wrapper.get(".stake-submit").attributes("disabled")).toBeDefined();
    expect(exitingOption?.attributes("aria-selected")).toBe("true");
    expect(summary().get("strong").attributes("title")).toBe(
      "exiting@wonderland",
    );
    expect(summary().text()).not.toContain(t("(recommended)"));
    expect(summary().get(".status-pill").text()).toBe(t("Exiting"));
    expect(getNexusPublicLaneStakeMock).toHaveBeenCalledWith({
      toriiUrl: "http://localhost:8080",
      laneId: 7,
      validator: "exiting@wonderland",
    });
  });

  it("submits the current account-wide lane reward claim", async () => {
    getNexusPublicLaneRewardsMock.mockResolvedValue({
      lane_id: 7,
      total: 1,
      items: [
        {
          lane_id: 7,
          account: "alice@wonderland",
          asset: XOR_ASSET_DEFINITION_ID,
          claimable: true,
          amount: "3",
        },
      ],
    });
    confirmStakingMock.mockResolvedValue(finalizedTransaction("c"));

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(getStatForLabel(wrapper, t("Rewards")).text()).toContain("3 XOR");
    const claimButton = wrapper
      .get("#staking-panel-rewards")
      .get("[data-ui-primary-action]");
    expect(claimButton.text()).toBe(t("Claim Rewards"));
    await claimButton.trigger("click");
    await flushPromises();

    expect(prepareStakingMock).toHaveBeenCalledWith({
      context: expectedContext,
      action: { kind: "claim_rewards" },
    });
    await confirm();
    expect(confirmStakingMock).toHaveBeenCalledOnce();
  });

  it.each([
    ["", null],
    ["0", 0],
    ["0.01", 1],
    ["0.29", 29],
    ["2,5", 250],
    ["99.99", 9999],
    ["100", 10000],
    ["100.00", 10000],
  ] as const)(
    "submits validator registration with commission input '%s'",
    async (commission, commissionBps) => {
      confirmStakingMock.mockResolvedValue(finalizedTransaction("a"));

      const wrapper = mountView();
      await flushPromises();
      await flushPromises();

      await getInputForLabel(wrapper, t("Consensus peer ID")).setValue(
        "peer:alice",
      );
      await getInputForLabel(wrapper, t("Validator endpoint")).setValue(
        "https://validator.example",
      );
      await getInputForLabel(wrapper, t("Commission (%)")).setValue(commission);
      await getInputForLabel(wrapper, t("Self stake (XOR)")).setValue("3");

      const joinButton = wrapper
        .findAll("button")
        .find((node) => node.text() === t("Join consensus"));
      if (!joinButton) {
        throw new Error("Join consensus button not found");
      }
      await joinButton.trigger("click");
      await flushPromises();

      expect(prepareStakingMock).toHaveBeenCalledWith({
        context: expectedContext,
        action: {
          kind: "registration",
          peerId: "peer:alice",
          amount: "3",
          endpoint: "https://validator.example",
          delegation: commissionBps === null ? null : { commissionBps },
        },
      });
      expect(document.querySelector("dialog")?.textContent).toContain(
        commissionBps === null
          ? t("Not accepting stake")
          : `${commissionBps / 100}%`,
      );
      await confirm();
      expect(wrapper.text()).toContain("a".repeat(64));
      expect(wrapper.text()).toContain("finalized in block 17");
    },
  );

  it.each(["-1", "0.001", "100.01", "101", "1e2", "10000"])(
    "rejects invalid registration commission '%s'",
    async (commission) => {
      const wrapper = mountView();
      await flushPromises();
      await getInputForLabel(wrapper, t("Consensus peer ID")).setValue(
        "peer:alice",
      );
      await getInputForLabel(wrapper, t("Self stake (XOR)")).setValue("3");
      await getInputForLabel(wrapper, t("Commission (%)")).setValue(commission);
      const join = wrapper
        .findAll("button")
        .find((node) => node.text() === t("Join consensus"));
      await join!.trigger("click");
      await flushPromises();
      expect(prepareStakingMock).not.toHaveBeenCalled();
      expect(wrapper.text()).toContain(
        t("Enter a commission from 0% to 100% with up to two decimal places."),
      );
    },
  );

  it("opens an accessible validator chooser from Change and keeps operator tools closed", async () => {
    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    const changeButton = wrapper.get(
      '[data-testid="staking-change-validator"]',
    );
    const chooser = wrapper.get("#staking-validator-chooser");
    expect(changeButton.attributes("aria-controls")).toBe(
      chooser.attributes("id"),
    );
    expect(changeButton.attributes("aria-expanded")).toBe("false");
    expect(changeButton.attributes("aria-describedby")).toBe(
      "staking-validator-summary",
    );
    expect(chooser.isVisible()).toBe(false);

    await changeButton.trigger("click");
    expect(changeButton.attributes("aria-expanded")).toBe("true");
    expect(changeButton.text()).toBe(t("Done"));
    expect(chooser.isVisible()).toBe(true);

    const validatorList = chooser.get('[role="listbox"]');
    expect(validatorList.attributes("aria-labelledby")).toBe(
      "validators-heading",
    );
    expect(
      validatorList.get('[role="option"]').attributes("aria-selected"),
    ).toBe("true");

    await changeButton.trigger("click");
    expect(changeButton.attributes("aria-expanded")).toBe("false");
    expect(changeButton.text()).toBe(t("Change"));
    expect(chooser.isVisible()).toBe(false);

    expect(wrapper.find('[role="tablist"]').exists()).toBe(false);
    expect(wrapper.get(".staking-advanced").attributes("open")).toBeUndefined();
    expect(
      wrapper.find(".staking-advanced .validator-operator-card").exists(),
    ).toBe(true);
  });

  it("offers Withdraw only for a pending unstake request and finalizes it unchanged", async () => {
    getNexusPublicLaneStakeMock.mockImplementation(
      (input: { validator?: string }) =>
        Promise.resolve({
          lane_id: 7,
          total: 1,
          items: [
            stakingAccountShare({
              pending_unbonds: input.validator
                ? [
                    {
                      request_id: "unbond-1",
                      amount: "1.5",
                      release_at_ms: Date.UTC(2026, 10, 9),
                    },
                  ]
                : [],
            }),
          ],
        }),
    );
    confirmStakingMock.mockResolvedValue(finalizedTransaction("d"));

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(getStatForLabel(wrapper, t("Staked")).text()).toContain("4 XOR");
    const withdraw = wrapper.get('[data-testid="staking-withdraw"]');
    expect(withdraw.get("h3").text()).toBe(t("Withdraw unstaked XOR"));
    const requestSelect = withdraw.get("select");
    expect((requestSelect.element as HTMLSelectElement).value).toBe("unbond-1");
    expect(requestSelect.text()).toContain("1.5 XOR");

    const withdrawButton = withdraw
      .findAll("button")
      .find((node) => node.text() === t("Withdraw"));
    if (!withdrawButton) {
      throw new Error("Withdraw button not found");
    }
    await withdrawButton.trigger("click");
    await flushPromises();

    expect(prepareStakingMock).toHaveBeenCalledWith({
      context: expectedContext,
      action: {
        kind: "finalize_unbond",
        validator: "validator@wonderland",
        requestId: "unbond-1",
      },
    });
    await confirm();
    expect(wrapper.text()).toContain(
      t("Withdrawal finalized in block {block}: {hash}", {
        block: 17,
        hash: "d".repeat(64),
      }),
    );
  });

  it("keeps the NPoS page on lane zero and never falls back to a committee", async () => {
    const wrapper = mountView("alice@wonderland", { npos: true });
    await flushPromises();
    expect(wrapper.text()).toContain(t("NPoS staking requires public lane 0."));
    expect(getNexusPublicLaneValidatorsMock).not.toHaveBeenCalled();
    expect(wrapper.get(".stake-submit").attributes("disabled")).toBeDefined();
  });

  const configureNpos = () => {
    getNexusLifecycleMock.mockResolvedValue({
      lanes: [
        { id: 4, dataspace_id: "1", visibility: "public", alias: "Local" },
        { id: 0, dataspace_id: "5", visibility: "public", alias: "Global" },
      ],
    });
    const validator = {
      lane_id: 0,
      authority_source: "staking",
      peer_id: "peer:closed",
      validator: "closed",
      total_stake: "40",
      self_stake: "10",
      status: { type: "Active" },
      metadata: {},
    };
    getNexusPublicLaneValidatorsMock.mockResolvedValue({
      lane_id: 0,
      total: 3,
      items: [
        validator,
        {
          ...validator,
          validator: "alpha",
          peer_id: "peer:first",
          metadata: terms,
        },
        {
          ...validator,
          validator: "beta",
          peer_id: "peer:second",
          metadata: {
            operator_commission_bps: 0,
          },
        },
      ],
    });
    getNexusPublicLaneStakeMock.mockResolvedValue({
      lane_id: 0,
      total: 0,
      items: [],
    });
  };
  it("focuses the rewards summary only once when opened from Wallet", async () => {
    const previousHash = window.location.hash;
    window.location.hash = "#/staking#staking-rewards";
    try {
      const wrapper = mountView();
      await flushPromises();
      expect(document.activeElement).toBe(
        wrapper.get("#staking-rewards").element,
      );
      const amount = getInputForLabel(wrapper, t("Amount (XOR)"))
        .element as HTMLInputElement;
      amount.focus();
      await switchToBob();
      expect(document.activeElement).toBe(amount);
    } finally {
      window.location.hash = previousHash;
    }
  });

  it.each([true, false])(
    "compares across searches without changing the staking target or Max (npos=%s)",
    async (npos) => {
      configureNpos();
      getNexusPublicLaneStakeMock.mockResolvedValue({
        lane_id: 0,
        total: 1,
        items: [
          {
            validator: "beta",
            staker: "alice@wonderland",
            bonded: "1.000000001",
            pending_unbonds: [],
          },
        ],
      });
      const wrapper = mountView("alice@wonderland", { npos });
      await flushPromises();
      await wrapper.get(".amount-max").trigger("click");
      if (!npos)
        await wrapper
          .get('[data-testid="staking-change-validator"]')
          .trigger("click");
      const compare = wrapper.get('[data-testid="compare-validators"]');
      await compare.trigger("click");
      await wrapper.get('input[type="search"]').setValue("second");
      await wrapper.get('[role="option"]').trigger("click");
      const table = wrapper.get('[data-testid="validator-comparison"]');
      expect(
        table.findAll('th[scope="col"] bdi').map((el) => el.text()),
      ).toEqual(["alpha", "beta"]);
      expect(table.text()).toContain("2.5%");
      expect(table.text()).toContain("0%");
      expect(table.text()).toContain("33.33%");
      expect(table.text()).toContain("1.000000001 XOR");
      expect(document.activeElement).toBe(table.element);
      await table.get("button").trigger("click");
      await wrapper.get('input[type="search"]').setValue("closed");
      await wrapper.get('[role="option"]').trigger("click");
      expect(
        wrapper.get('[data-testid="validator-comparison"]').text(),
      ).toContain(t("Not accepting stake"));
      await compare.trigger("click");
      expect(
        (
          getInputForLabel(wrapper, t("Amount (XOR)"))
            .element as HTMLInputElement
        ).value,
      ).toBe("10");
      expect(prepareStakingMock).not.toHaveBeenCalled();
      expect(getNexusPublicLaneStakeMock).toHaveBeenCalledTimes(2);
      await wrapper.get(".stake-submit").trigger("click");
      await flushPromises();
      expect(prepareStakingMock.mock.calls[0][0].action).toMatchObject({
        amount: "10",
        validator: "alpha",
        delegation: { commissionBps: 250 },
      });
    },
  );

  it("distinguishes missing stake evidence from zero and clears comparisons on account switches", async () => {
    configureNpos();
    getNexusPublicLaneStakeMock.mockRejectedValue(
      new Error("Stake unavailable"),
    );
    const wrapper = mountView("alice@wonderland", { npos: true });
    await flushPromises();
    await wrapper.get('[data-testid="compare-validators"]').trigger("click");
    await wrapper.get('[role="option"]').trigger("click");
    const table = wrapper.get('[data-testid="validator-comparison"]');
    const row = table
      .findAll("tbody tr")
      .find((el) => el.text().includes(t("Your stake")));
    expect(row?.findAll("td").map((el) => el.text())).toEqual([
      t("Unavailable"),
      t("Unavailable"),
    ]);
    await switchToBob();
    expect(wrapper.find('[data-testid="validator-comparison"]').exists()).toBe(
      false,
    );
    expect(
      wrapper
        .get('[data-testid="compare-validators"]')
        .attributes("aria-expanded"),
    ).toBe("false");
  });

  it("searches the directory and prepares only the selected validator's exact terms", async () => {
    configureNpos();
    const wrapper = mountView("alice@wonderland", { npos: true });
    await flushPromises();
    expect(getNexusPublicLaneValidatorsMock).toHaveBeenCalledWith({
      toriiUrl: expectedContext.toriiUrl,
      laneId: 0,
    });
    expect(wrapper.get(".selected-identity").text()).toContain("alpha");
    await wrapper.get('input[type="checkbox"]').setValue(true);
    expect(wrapper.findAll('[role="option"]')).toHaveLength(2);
    const search = wrapper.get('input[type="search"]');
    await search.setValue("nothing");
    expect(wrapper.text()).toContain(t("No matching validators."));
    await search.setValue("SECOND");
    expect(wrapper.findAll('[role="option"]')).toHaveLength(1);
    await wrapper.get('[role="option"]').trigger("click");
    await flushPromises();
    const amount = getInputForLabel(wrapper, t("Amount (XOR)"));
    await wrapper.get(".amount-max").trigger("click");
    expect((amount.element as HTMLInputElement).value).toBe("10");
    await amount.setValue("10.000000001");
    await wrapper.get(".stake-submit").trigger("click");
    expect(prepareStakingMock).not.toHaveBeenCalled();
    await amount.setValue("9.00");
    await wrapper.get(".stake-submit").trigger("click");
    await flushPromises();
    expect(prepareStakingMock).toHaveBeenCalledWith({
      context: { ...expectedContext, laneId: 0 },
      action: {
        kind: "bond",
        amount: "9",
        validator: "beta",
        peerId: "peer:second",
        delegation: { commissionBps: 0 },
      },
    });
    expect(document.querySelector("dialog")?.textContent).toContain("beta");
    expect(document.querySelector("dialog")?.textContent).toContain("0%");
    await switchToBob();
    expect(document.querySelector("dialog")).toBeNull();
    expect(cancelStakingMock).toHaveBeenCalledOnce();
    expect(confirmStakingMock).not.toHaveBeenCalled();
  });

  it("re-quotes Max after reserving the maximum fee, and never silently reduces a typed amount", async () => {
    configureNpos();
    const wrapper = mountView("alice@wonderland", { npos: true });
    await flushPromises();
    const withFee = ({ context, action }: any) => ({
      context,
      action,
      token: "max",
      amount: action.amount,
      fees: [],
      validUntilHeight: "33",
      maximumDebits: [
        {
          assetDefinitionId: XOR_ASSET_DEFINITION_ID,
          maximumAmount: action.amount === "10" ? "10.01" : "10",
        },
      ],
    });
    prepareStakingMock.mockImplementation(withFee);
    await getInputForLabel(wrapper, t("Amount (XOR)")).setValue("10");
    await wrapper.get(".stake-submit").trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain(
      t("Stake and fees exceed your available XOR."),
    );
    expect(prepareStakingMock).toHaveBeenCalledTimes(1);
    await wrapper.get(".amount-max").trigger("click");
    await wrapper.get(".stake-submit").trigger("click");
    await flushPromises();
    expect(
      prepareStakingMock.mock.calls.map(([input]) => input.action.amount),
    ).toEqual(["10", "10", "9.99"]);
    expect(document.querySelector("dialog")?.textContent).toContain("9.99 XOR");
    expect(confirmStakingMock).not.toHaveBeenCalled();
  });

  it("rejects excess precision and queued receipts, and omits delegation on self stake", async () => {
    configureNpos();
    const wrapper = mountView("alpha", { npos: true });
    await flushPromises();
    const amount = getInputForLabel(wrapper, t("Amount (XOR)"));
    await amount.setValue("0.0000000001");
    await wrapper.get(".stake-submit").trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain(t("Use up to 9 decimal places."));
    expect(prepareStakingMock).not.toHaveBeenCalled();
    await amount.setValue("1");
    await wrapper.get(".stake-submit").trigger("click");
    await flushPromises();
    expect(prepareStakingMock.mock.calls[0][0].action.delegation).toBeNull();
    confirmStakingMock.mockResolvedValue({
      hash: "a".repeat(64),
      finality: { status: "queued" },
    });
    await confirm();
    expect(wrapper.find(".message.success").exists()).toBe(false);
    expect(wrapper.find(".message.error").exists()).toBe(true);
  });

  it("does not accept a positive pending reward below the claim threshold", async () => {
    getNexusPublicLaneRewardsMock.mockResolvedValue({
      items: [
        { claimable: false, amount: "0.001", asset: XOR_ASSET_DEFINITION_ID },
      ],
    });
    const wrapper = mountView();
    await flushPromises();
    expect(
      wrapper.get("#staking-panel-rewards button").attributes("disabled"),
    ).toBeDefined();
    expect(getStatForLabel(wrapper, t("Claimable amount")).text()).toContain(
      "0 XOR",
    );
  });

  it("progressively renders validators and resets the window for a new account context", async () => {
    const validatorItems = Array.from({ length: 30 }, (_, index) => ({
      lane_id: 7,
      validator: `validator-${index}@wonderland`,
      peer_id: `peer:validator-${index}`,
      stake_account: `stake-${index}@wonderland`,
      total_stake: String(100 + index),
      self_stake: "10",
      status: {
        type: "Active" as const,
      },
      activation_height: 1,
      election_exit_height: null,
      deactivation_height: null,
      authority_source: "staking",
      metadata: terms,
    }));
    getNexusPublicLaneValidatorsMock.mockResolvedValue({
      lane_id: 7,
      total: validatorItems.length,
      items: validatorItems,
    });

    const wrapper = mountView();
    await flushPromises();
    await flushPromises();

    expect(wrapper.findAll(".validator-row")).toHaveLength(24);
    expect(wrapper.text()).toContain("30");
    const loadMore = wrapper.get('[data-testid="load-more-validators"]');
    expect(loadMore.text()).toBe(t("Load more"));
    expect(loadMore.attributes("aria-controls")).toBe("staking-validator-list");

    await loadMore.trigger("click");
    expect(wrapper.findAll(".validator-row")).toHaveLength(30);
    expect(wrapper.find('[data-testid="load-more-validators"]').exists()).toBe(
      false,
    );

    await switchToBob();
    await flushPromises();

    expect(wrapper.findAll(".validator-row")).toHaveLength(24);
    expect(wrapper.find('[data-testid="load-more-validators"]').exists()).toBe(
      true,
    );
  });
});
