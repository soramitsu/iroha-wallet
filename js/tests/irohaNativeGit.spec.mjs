import { describe, expect, it } from "vitest";
import { isolateNativeGitTransport } from "../scripts/iroha-native-git.mjs";

const transport = {
  GIT_CONFIG_COUNT: "2",
  GIT_CONFIG_KEY_0: "credential.https://example.invalid.helper",
  GIT_CONFIG_VALUE_0: "example",
  GIT_CONFIG_KEY_1: "http.https://example.invalid.followRedirects",
  GIT_CONFIG_VALUE_1: "false",
};

describe("native source verification environment", () => {
  it("excludes a complete transport group without changing source or release settings", () => {
    const other = {
      GIT_DIR: "/unexpected",
      GIT_CONFIG_GLOBAL: "/unexpected-config",
      IROHA_JS_NATIVE_BUILD_PROFILE: "release",
      IROHA_JS_NATIVE_SOURCE_GIT_REVISION: "a".repeat(40),
    };
    const env = { ...other, ...transport };
    isolateNativeGitTransport(env);
    isolateNativeGitTransport(env);
    expect(env).toEqual(other);
  });

  it.each([
    { GIT_CONFIG_KEY_1: "core.worktree" },
    { GIT_CONFIG_KEY_1: "httpx.extraheader" },
    { GIT_CONFIG_COUNT: "3" },
    { GIT_CONFIG_COUNT: "2x" },
    { GIT_CONFIG_VALUE_2: "unexpected" },
  ])("keeps other overrides visible to the SDK for refusal (%j)", (extra) => {
    const env = { ...transport, ...extra };
    isolateNativeGitTransport(env);
    expect(env).toEqual({ ...transport, ...extra });
  });
});
