import { beforeEach, describe, expect, it, vi } from "vitest";
import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { createMemoryHistory, createRouter } from "vue-router";
import StatsView from "@/views/StatsView.vue";
import { useSessionStore } from "@/stores/session";
import { translate } from "@/i18n/messages";

const getNetworkStatsMock = vi.fn();
const ALICE_ACCOUNT_ID =
  "testQｺ6cﾌn8ﾋjagKｼヱﾄｸEﾒﾍCaｳ4ﾕiX9dﾆhiﾗcﾏn4CxKcnP7ﾋ8ﾚｻ9ｵtｿﾅｸYﾏtK1ｼEDA664";
const TAIRA_NETWORK_ID =
  "hash:4978D0BD15FC32B834672B27BBD8A03653B1DF060A1EEE7E9374D29AF3886D91#6774";

vi.mock("@/services/iroha", async () => ({
  ...(await import("./helpers/accountAddressBridge")).accountAddressBridge,
  getNetworkStats: (input: unknown) => getNetworkStatsMock(input),
}));

const router = createRouter({
  history: createMemoryHistory(),
  routes: [{ path: "/:page*", component: { template: "<div />" } }],
});

const t = (key: string, params?: Record<string, string | number>) =>
  translate("en-US", key, params);

const statsResponse = () => ({
  collectedAtMs: Date.UTC(2026, 4, 2, 12, 0, 0),
  xorAssetDefinitionId: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
  explorer: {
    peers: 3,
    domains: 4,
    accounts: 5,
    assets: 6,
    transactionsAccepted: 10,
    transactionsRejected: 1,
    blockHeight: 100,
    blockCreatedAt: null,
    finalizedBlockHeight: 98,
    averageCommitTimeMs: 1200,
    averageBlockTimeMs: 2400,
  },
  supply: {
    definitionId: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
    computedAtMs: Date.UTC(2026, 4, 2, 12, 0, 0),
    holdersTotal: 3,
    totalSupply: "1250000",
    topHolders: [
      {
        accountId: "testuAliceAccountWithAnIntentionallyLongIdentifier",
        balance: "500000",
      },
    ],
    distribution: {
      gini: 0.4,
      hhi: 0.2,
      nakamoto51: 2,
      top1: 0.4,
      top10: 0.75,
      median: "50",
      p99: "10000",
      lorenz: [
        { population: 0.5, share: 0.1 },
        { population: 1, share: 1 },
      ],
    },
  },
  econometrics: {
    definitionId: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
    computedAtMs: Date.UTC(2026, 4, 2, 12, 0, 0),
    velocityWindows: [
      {
        key: "24h",
        startMs: Date.UTC(2026, 4, 1, 12, 0, 0),
        endMs: Date.UTC(2026, 4, 2, 12, 0, 0),
        transfers: 8,
        uniqueSenders: 4,
        uniqueReceivers: 5,
        amount: "1200",
      },
    ],
    issuanceWindows: [
      {
        key: "24h",
        startMs: Date.UTC(2026, 4, 1, 12, 0, 0),
        endMs: Date.UTC(2026, 4, 2, 12, 0, 0),
        mintCount: 2,
        burnCount: 1,
        minted: "20",
        burned: "5",
        net: "15",
      },
    ],
    issuanceSeries: [
      {
        bucketStartMs: Date.UTC(2026, 4, 2, 0, 0, 0),
        minted: "20",
        burned: "5",
        net: "15",
      },
    ],
  },
  runtime: {
    queueSize: 1,
    queueCapacity: 10,
    commitTimeMs: 1200,
    effectiveBlockTimeMs: 2400,
    txQueueSaturated: false,
    highestQcHeight: 100,
    lockedQcHeight: 99,
    currentBlockHeight: 100,
    finalizedBlockHeight: 98,
    finalizationLag: 2,
  },
  governance: {
    laneCount: 1,
    dataspaceCount: 1,
    validatorCount: 2,
  },
  warnings: [] as string[],
  partial: false,
  accountNotOnLedger: false,
});

describe("StatsView", () => {
  beforeEach(() => {
    getNetworkStatsMock.mockReset();
    getNetworkStatsMock.mockResolvedValue(statsResponse());
    setActivePinia(createPinia());
  });

  const mountView = () => {
    const pinia = createPinia();
    setActivePinia(pinia);
    const session = useSessionStore();
    session.$patch({
      connection: {
        toriiUrl: "http://localhost:8080",
        chainId: "chain",
        networkId: TAIRA_NETWORK_ID,
        assetDefinitionId: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
        networkPrefix: 369,
      },
      accounts: [
        {
          displayName: "Alice",
          domain: "default",
          accountId: ALICE_ACCOUNT_ID,
          publicKeyHex: "",
          signingAlgorithm: "ed25519",
          hasStoredSecret: true,
          localOnly: false,
        },
      ],
      activeAccountId: ALICE_ACCOUNT_ID,
    });
    return mount(StatsView, {
      global: {
        plugins: [pinia, router],
      },
    });
  };

  const getOverviewMetric = (wrapper: VueWrapper, label: string) => {
    const metric = wrapper
      .findAll(".stats-overview .ui-metric-item")
      .find((node) => node.text().includes(label));
    if (!metric) throw new Error(`Overview metric not found: ${label}`);
    return metric;
  };

  it("renders the successful live network summary", async () => {
    const wrapper = mountView();
    await flushPromises();

    expect(wrapper.get(".stats-supply-line").text()).toContain("1.3M");
    expect(wrapper.get(".stats-supply-line").text()).toContain("XOR");
    expect(getOverviewMetric(wrapper, t("Holders")).text()).toContain("3");

    const alert = wrapper.get('[data-testid="stats-readiness-alert"]');
    expect(alert.classes()).toContain("ui-tone-success");
    expect(alert.text()).toContain(t("Live telemetry"));
    expect(alert.text()).toContain(
      t(
        "The active network is publishing live explorer, supply, and consensus data for the XOR lane.",
      ),
    );

    expect(getNetworkStatsMock).toHaveBeenCalledWith({
      toriiUrl: "http://localhost:8080",
      networkId: TAIRA_NETWORK_ID,
      networkPrefix: 369,
      accountId: ALICE_ACCOUNT_ID,
      assetDefinitionId: "6TEAJqbb8oEPmLncoNiMRbLEK6tw",
    });
  });

  it("shows one concise loading state while telemetry is pending", async () => {
    let resolveStats!: (value: ReturnType<typeof statsResponse>) => void;
    getNetworkStatsMock.mockReturnValueOnce(
      new Promise<ReturnType<typeof statsResponse>>((resolve) => {
        resolveStats = resolve;
      }),
    );

    const wrapper = mountView();
    await wrapper.vm.$nextTick();

    expect(wrapper.get(".stats-shell").attributes("aria-busy")).toBe("true");
    const alert = wrapper.get('[data-testid="stats-readiness-alert"]');
    expect(alert.attributes("role")).toBe("status");
    expect(alert.text()).toContain(t("Booting telemetry"));
    expect(alert.text()).toContain(t("Querying explorer and status surfaces."));

    resolveStats(statsResponse());
    await flushPromises();
    expect(wrapper.get(".stats-shell").attributes("aria-busy")).toBeUndefined();
  });

  it("surfaces a failed stats request as the sole danger alert", async () => {
    getNetworkStatsMock.mockRejectedValueOnce(new Error("Torii timed out"));

    const wrapper = mountView();
    await flushPromises();

    const alert = wrapper.get('[data-testid="stats-readiness-alert"]');
    expect(alert.attributes("role")).toBe("alert");
    expect(alert.classes()).toContain("ui-tone-danger");
    expect(alert.text()).toContain(t("Unable to load network stats."));
    expect(alert.text()).toContain("Torii timed out");
    expect(wrapper.get(".stats-supply-line strong").text()).toBe(t("—"));
    expect(wrapper.findAll(".ui-alert")).toHaveLength(1);
  });

  it("names the missing parts in the reader's language", async () => {
    getNetworkStatsMock.mockResolvedValueOnce({
      ...statsResponse(),
      supply: null,
      econometrics: null,
      warnings: ["XOR supply snapshot is unavailable."],
      partial: true,
    });

    const wrapper = mountView();
    await flushPromises();

    const alert = wrapper.get('[data-testid="stats-readiness-alert"]');
    expect(alert.text()).toContain(
      `${t("Unavailable")}: ${t("XOR supply")} · ${t("Velocity and issuance")}`,
    );
    expect(alert.text()).not.toContain("snapshot is unavailable");
  });

  it("shows a new account the way to its first funds instead of a fault", async () => {
    getNetworkStatsMock.mockResolvedValueOnce({
      ...statsResponse(),
      explorer: null,
      supply: null,
      econometrics: null,
      warnings: ["Explorer metrics are unavailable."],
      partial: true,
      accountNotOnLedger: true,
    });

    const wrapper = mountView();
    await flushPromises();

    expect(wrapper.get('[data-testid="stats-new-account"]').text()).toContain(
      t("Your account is not on this network yet"),
    );
    expect(wrapper.find('[data-testid="new-account-receive"]').exists()).toBe(
      true,
    );
    expect(wrapper.find('[data-testid="stats-readiness-alert"]').exists()).toBe(
      false,
    );
  });

  it("keeps consensus, flow, and distribution collapsed until requested", async () => {
    const wrapper = mountView();
    await flushPromises();

    const disclosures = wrapper.findAll('[data-testid^="stats-disclosure-"]');
    expect(disclosures).toHaveLength(3);
    expect(disclosures.map((item) => item.attributes("open"))).toEqual([
      undefined,
      undefined,
      undefined,
    ]);
    expect(disclosures.map((item) => item.get("summary").text())).toEqual([
      t("Network load"),
      t("Velocity and issuance"),
      t("Holder concentration"),
    ]);

    await disclosures[1]?.get("summary").trigger("click");
    expect(disclosures[1]?.attributes("open")).toBeDefined();
    expect(disclosures[1]?.text()).toContain("24H");
    expect(disclosures[1]?.text()).toContain(t("Daily net issuance"));
  });

  it("inspects published windows without inventing a missing counterpart", async () => {
    const response = statsResponse();
    const { velocityWindows, issuanceWindows } = response.econometrics;
    velocityWindows.unshift({
      ...velocityWindows[0],
      key: "1h",
      amount: "10000000000000000.000000001",
      transfers: 3,
    });
    issuanceWindows.push({ ...issuanceWindows[0], key: "7d", net: "345" });
    getNetworkStatsMock.mockResolvedValue(response);
    const wrapper = mountView();
    await flushPromises();
    const windows = wrapper.findAll(".flow-heading .ui-segmented-option");
    expect(windows.map((item) => item.text())).toEqual(["1H", "24H", "7D"]);
    const summary = wrapper.get(".flow-summary");
    expect(windows[1].attributes("aria-pressed")).toBe("true");
    expect(summary.text()).toContain("15 XOR");
    await windows[0].trigger("click");
    expect(summary.text()).toContain("10,000,000,000,000,000.000000001 XOR");
    expect(summary.text()).toContain("3 transfers");
    expect(summary.text()).toContain(t("Unavailable"));
    expect(summary.text()).not.toContain("15 XOR");
    await windows[2].trigger("click");
    expect(summary.text()).toContain("345 XOR");
    expect(summary.text()).not.toContain("transfers");
    expect(getNetworkStatsMock).toHaveBeenCalledTimes(1);
  });

  it("explores exact rolling buckets, preserving the selected day when it is in both periods", async () => {
    const response = statsResponse();
    response.econometrics.issuanceSeries = Array.from(
      { length: 30 },
      (_, i) => ({
        bucketStartMs: Date.UTC(2026, 4, i + 1, 12),
        minted: i === 0 ? "0" : "1",
        burned: i === 0 ? "0" : i === 28 ? "1.000000001" : "0",
        net: i === 0 ? "0" : i === 28 ? "-0.000000001" : "1",
      }),
    );
    getNetworkStatsMock.mockResolvedValue(response);
    const wrapper = mountView();
    await flushPromises();
    const periods = wrapper.findAll(".series .ui-segmented-option");
    const detail = wrapper.get('[data-testid="stats-issuance-detail"]');
    const slider = wrapper.get(".series input[type=range]");
    expect(wrapper.findAll(".series-day")).toHaveLength(30);
    expect(detail.text()).toContain(t("More XOR was minted than burned."));
    await slider.setValue("28");
    expect(detail.text()).toContain("−0.000000001 XOR");
    expect(detail.text()).toContain("1.000000001 XOR");
    expect(detail.text()).toContain(t("More XOR was burned than minted."));
    expect(slider.attributes("aria-valuetext")).toContain("−0.000000001 XOR");
    await periods[0].trigger("click");
    expect(wrapper.findAll(".series-day")).toHaveLength(7);
    expect(detail.text()).toContain("−0.000000001 XOR");
    expect((slider.element as HTMLInputElement).value).toBe("5");
    await periods[1].trigger("click");
    await slider.setValue("0");
    expect(detail.text()).toContain(t("Minting and burning were equal."));
    await periods[0].trigger("click");
    expect(detail.text()).toContain(t("More XOR was minted than burned."));
    expect(getNetworkStatsMock).toHaveBeenCalledTimes(1);
  });

  it("explains the selected observed Lorenz point and removes stale data on a network switch", async () => {
    const response = statsResponse();
    response.supply.distribution.lorenz.unshift({
      population: 0.25,
      share: 0.0025,
    });
    getNetworkStatsMock.mockResolvedValueOnce(response);
    const wrapper = mountView();
    await flushPromises();
    const label = wrapper.get(".stats-lorenz-detail");
    expect(label.text()).toContain("50%");
    expect(label.text()).toContain("10%");
    const slider = wrapper.get(".stats-lorenz input[type=range]");
    await slider.setValue("0");
    expect(label.text()).toContain("25%");
    expect(label.text()).toContain("0.25%");
    expect(slider.attributes("aria-valuetext")).toEqual(label.text());
    getNetworkStatsMock.mockResolvedValueOnce({
      ...response,
      supply: null,
      econometrics: null,
      partial: true,
    });
    useSessionStore().connection.networkId = "new-network";
    await flushPromises();
    expect(wrapper.find(".stats-lorenz").exists()).toBe(false);
    expect(wrapper.find(".series").exists()).toBe(false);
    expect(wrapper.get(".flow-summary").text()).toContain(t("Unavailable"));
  });
});
