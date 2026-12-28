import { beforeEach, describe, expect, it, vi } from "vitest";

const state = vi.hoisted(() => ({
  current: "a".repeat(40),
  native: "",
  bundle: "",
}));
vi.mock("../scripts/iroha-sdk-current.mjs", () => ({
  resolveCurrentIrohaSdkRoot: () => "/reviewed/iroha/javascript/iroha_js",
  resolveIrohaSourceGitRevision: () => state.current,
}));
vi.mock("node:fs", () => {
  const api = {
    existsSync: () => true,
    readFileSync: (path) =>
      path.endsWith("iroha_js_host.checksums.json")
        ? JSON.stringify({
            entries: {
              [`${process.platform}-${process.arch}`]: {
                source_git_revision: state.native,
              },
            },
          })
        : `export const revision = "${state.bundle}";`,
  };
  return { default: api, ...api };
});

const verify = () =>
  import("../scripts/verify-compiled-iroha-source-revision.mjs");

describe("final Electron and native revision check", () => {
  beforeEach(() => {
    vi.resetModules();
    state.bundle = state.native = state.current;
  });

  it("accepts the current checkout in all outputs", async () => {
    await verify();
  });

  it("rejects a native binding staged before a checkout change", async () => {
    state.native = "b".repeat(40);
    await expect(verify()).rejects.toThrow("staged native binding");
  });

  it("rejects an older Electron bundle beside a current native binding", async () => {
    state.bundle = "b".repeat(40);
    await expect(verify()).rejects.toThrow("Compiled Electron entry");
  });
});
