/**
 * Whether Torii refused a signed governance or court read because the ledger
 * does not hold the signing account: a new account that was never used.
 *
 * The status and the code decide, never the message. 403 with any other code is
 * a different refusal, `query_validation_failed` above all: that is a signature
 * or a public key the node did not accept.
 */
export const isAccountNotRegistered = (refusal: {
  status?: unknown;
  code?: unknown;
}): boolean =>
  refusal.status === 403 && refusal.code === "canonical_account_not_registered";
