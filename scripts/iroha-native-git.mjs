// Desktop launchers may attach HTTP and credential settings to every child.
// Local source verification never uses a Git transport. Drop that whole group
// before spawning the SDK, including any nested verifier it starts at load time.
// Leave malformed groups and any source-affecting overrides for the SDK to reject.
export function isolateNativeGitTransport(env = process.env) {
  const count = env.GIT_CONFIG_COUNT;
  if (!/^(?:0|[1-9]\d*)$/u.test(count)) return;
  const names = Object.keys(env).filter((name) =>
    /^GIT_CONFIG_(?:KEY|VALUE)_/u.test(name),
  );
  if (names.length !== 2 * Number(count)) return;
  for (let index = 0; index < Number(count); index++) {
    if (
      !/^(?:http|credential)\./iu.test(env[`GIT_CONFIG_KEY_${index}`]) ||
      !Object.hasOwn(env, `GIT_CONFIG_VALUE_${index}`)
    ) {
      return;
    }
  }
  for (const name of names) delete env[name];
  delete env.GIT_CONFIG_COUNT;
}
