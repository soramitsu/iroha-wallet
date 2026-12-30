import { execFileSync } from "node:child_process";

/**
 * Close one Playwright Electron app and wait until it has exited. An app that
 * does not close within ten seconds is killed with its whole process group.
 */
export const closeElectronApp = async (instance) => {
  const child = instance.process();
  const exited =
    child.exitCode !== null || child.signalCode !== null
      ? Promise.resolve()
      : new Promise((resolve) => child.once("exit", resolve));
  let timeout;
  let forced = false;
  try {
    await Promise.race([
      Promise.all([instance.close().catch(() => undefined), exited]),
      new Promise((resolve) => {
        timeout = setTimeout(() => {
          forced = true;
          // Playwright owns a detached process group on Unix. Include its
          // network helpers, which otherwise retain stdio after main exits.
          try {
            if (process.platform === "win32") {
              execFileSync(
                "taskkill",
                ["/pid", String(child.pid), "/T", "/F"],
                { stdio: "ignore" },
              );
            } else {
              process.kill(-child.pid, "SIGKILL");
            }
          } catch (error) {
            if (error.code !== "ESRCH") throw error;
          }
          resolve();
        }, 10000);
      }),
    ]);
    // A kill request is asynchronous. Do not race a new launch against the
    // prior instance still holding this temporary profile's singleton lock.
    await exited;
    if (forced) {
      child.stdout?.destroy();
      child.stderr?.destroy();
    }
  } finally {
    clearTimeout(timeout);
  }
};
