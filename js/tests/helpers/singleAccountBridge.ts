export const ACCOUNT_ID =
  "testQﾌbﾏUｴﾙNﾆcNｶ3a4ヱ7ｺuｳMpRﾃBﾑﾈｼｻGxｵﾄEG9pXi7ﾂﾓｱｸUUﾙJﾛKyFﾛヰjWKNﾋ8N74X8";
export const PUBLIC_KEY =
  "8A88E3DD7409F195FD52DB2D3CBA5D72CA6709BF1D94121BF3748801B40F6F5C";

/**
 * The address bridge, reduced to the one account the civic pages use. It must
 * import nothing from src: a mock factory that loads the session store would
 * wait for the very module it is replacing.
 */
export const singleAccountBridge = {
  deriveAccountAddress: () => ({
    accountId: ACCOUNT_ID,
    publicKeyHex: PUBLIC_KEY,
    signingAlgorithm: "ed25519",
  }),
  normalizeAccountId: (input: { accountId: string }) => input.accountId,
};
