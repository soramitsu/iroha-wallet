/** Survives the preload bridge, which keeps an error's message and nothing else. */
const ACCOUNT_NOT_ON_LEDGER = "ERR_ACCOUNT_NOT_ON_LEDGER";

/** A read refused because the ledger does not hold this account yet. */
export const accountNotOnLedgerError = () =>
  new Error(
    `${ACCOUNT_NOT_ON_LEDGER}: This account is not on this network yet.`,
  );

export const isAccountNotOnLedger = (cause: unknown): boolean =>
  cause instanceof Error && cause.message.includes(`${ACCOUNT_NOT_ON_LEDGER}:`);
