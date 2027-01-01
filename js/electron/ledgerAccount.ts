import { ToriiHttpError, type Page } from "@iroha/iroha-js";
import { accountNotOnLedgerError } from "../src/utils/ledgerAccount";

/**
 * Whether Torii refused a signed read because the ledger does not hold the
 * signing account: a new account that was never used.
 *
 * The status and the code decide, never the message. Account and explorer reads
 * answer 401, governance and court reads 403, both with this one code. Any
 * other code is a different refusal, `query_validation_failed` above all: that
 * is a signature or a public key the node did not accept.
 */
export const isAccountNotRegistered = (refusal: {
  status?: unknown;
  code?: unknown;
}): boolean =>
  (refusal.status === 401 || refusal.status === 403) &&
  refusal.code === "canonical_account_not_registered";

/** The same for an answer whose body was not read yet. The body stays unread. */
export const isAccountNotRegisteredResponse = async (
  response: Response,
): Promise<boolean> => {
  if (response.status !== 401 && response.status !== 403) return false;
  const refusal: unknown = await response
    .clone()
    .json()
    .catch(() => null);
  return isAccountNotRegistered({
    status: response.status,
    code: (refusal as { code?: unknown } | null)?.code,
  });
};

/** Puts this refusal of an SDK read in the form that crosses the preload bridge. */
export const namingNewAccount = async <T>(
  read: () => Promise<T>,
): Promise<T> => {
  try {
    return await read();
  } catch (error) {
    if (error instanceof ToriiHttpError && isAccountNotRegistered(error))
      throw accountNotOnLedgerError();
    throw error;
  }
};

/** An account the ledger does not hold owns nothing and has done nothing. */
export const emptyUntilRegistered = async <T>(
  read: () => Promise<Page<T>>,
): Promise<Page<T>> => {
  try {
    return await read();
  } catch (error) {
    if (error instanceof ToriiHttpError && isAccountNotRegistered(error))
      return { items: [], nextCursor: null, total: 0 };
    throw error;
  }
};
