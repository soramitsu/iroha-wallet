import type { IrohaBridge } from "@/types/iroha";

const bridge = (): IrohaBridge => {
  if (!window.iroha) {
    throw new Error(
      "Iroha bridge is unavailable. Ensure preload script loaded correctly.",
    );
  }
  return window.iroha;
};

// Resolve preload at call time and infer each method's exact arguments and result.
const forward =
  <Args extends unknown[], Result>(
    method: (api: IrohaBridge) => (...args: Args) => Result,
  ) =>
  (...args: Args): Result => {
    const api = bridge();
    return method(api).apply(api, args);
  };

export const pingTorii = (toriiUrl: string) => bridge().ping({ toriiUrl });
export const inspectEndpoint = forward((api) => api.inspectEndpoint);
export const getSccpSnapshot = forward((api) => api.getSccpSnapshot);
export const getWalletSigningAlgorithms = forward(
  (api) => api.getWalletSigningAlgorithms,
);

export const deriveAccountFromRecoveryPhrase = forward(
  (api) => api.deriveAccountFromRecoveryPhrase,
);
export const storeAccountFromRecoveryPhrase = forward(
  (api) => api.storeAccountFromRecoveryPhrase,
);
export const generateKaigiSignalKeyPair = forward(
  (api) => api.generateKaigiSignalKeyPair,
);
export const isSecureVaultAvailable = forward(
  (api) => api.isSecureVaultAvailable,
);
export const storeKaigiHostSessionSecret = forward(
  (api) => api.storeKaigiHostSessionSecret,
);
export const getKaigiHostSessionSecret = forward(
  (api) => api.getKaigiHostSessionSecret,
);
export const deleteKaigiHostSessionSecret = forward(
  (api) => api.deleteKaigiHostSessionSecret,
);
export const listAccountSecretFlags = forward(
  (api) => api.listAccountSecretFlags,
);
export const copyTextToClipboard = (text: string) =>
  bridge().copyTextToClipboard({ text });
export const deriveAccountAddress = forward((api) => api.deriveAccountAddress);
export const normalizeAccountId = forward((api) => api.normalizeAccountId);
export const resolveAccountAlias = forward((api) => api.resolveAccountAlias);
export const registerAccount = forward((api) => api.registerAccount);

export const getPendingAssetTransfer = forward(
  (api) => api.getPendingAssetTransfer,
);
export const prepareAssetTransfer = forward((api) => api.prepareAssetTransfer);
export const confirmAssetTransfer = forward((api) => api.confirmAssetTransfer);
export const cancelAssetTransfer = (
  input: Parameters<IrohaBridge["cancelAssetTransfer"]>[0] = {},
) => bridge().cancelAssetTransfer(input);

export const getCitizenshipRelease = forward(
  (api) => api.getCitizenshipRelease,
);
export const listReferenda = forward((api) => api.listReferenda);
export const listParliamentAttempts = forward(
  (api) => api.listParliamentAttempts,
);
export const listEscrows = forward((api) => api.listEscrows);
export const getEscrow = forward((api) => api.getEscrow);
export const listCourtDisputes = forward((api) => api.listCourtDisputes);
export const getPendingCivicAction = forward(
  (api) => api.getPendingCivicAction,
);
export const prepareCivicAction = forward((api) => api.prepareCivicAction);
export const confirmCivicAction = forward((api) => api.confirmCivicAction);
export const cancelCivicAction = (
  input: Parameters<IrohaBridge["cancelCivicAction"]>[0] = {},
) => bridge().cancelCivicAction(input);

export const setIrohaConnectContext = forward(
  (api) => api.setIrohaConnectContext,
);
export const resetIrohaConnectBoundary = forward(
  (api) => api.resetIrohaConnectBoundary,
);
export const prepareIrohaConnectSession = forward(
  (api) => api.prepareIrohaConnectSession,
);
export const approveIrohaConnectSession = forward(
  (api) => api.approveIrohaConnectSession,
);
export const processIrohaConnectFrame = forward(
  (api) => api.processIrohaConnectFrame,
);
export const approveIrohaConnectRequest = forward(
  (api) => api.approveIrohaConnectRequest,
);
export const rejectIrohaConnectRequest = forward(
  (api) => api.rejectIrohaConnectRequest,
);
export const closeIrohaConnectSession = forward(
  (api) => api.closeIrohaConnectSession,
);

export const fetchAccountAssets = forward((api) => api.fetchAccountAssets);
export const fetchAccountTransactions = forward(
  (api) => api.fetchAccountTransactions,
);
export const getGovernanceCapabilities = forward(
  (api) => api.getGovernanceCapabilities,
);
export const getExplorerMetrics = forward((api) => api.getExplorerMetrics);
export const getNetworkStats = forward((api) => api.getNetworkStats);
export const getExplorerAccountQr = forward((api) => api.getExplorerAccountQr);
export const encodePaymentRequest = forward((api) => api.encodePaymentRequest);
export const decodePaymentRequest = forward((api) => api.decodePaymentRequest);

export const getVpnAvailability = forward((api) => api.getVpnAvailability);
export const getVpnProfile = forward((api) => api.getVpnProfile);
export const getVpnStatus = forward((api) => api.getVpnStatus);
export const connectVpn = forward((api) => api.connectVpn);
export const disconnectVpn = forward((api) => api.disconnectVpn);
export const repairVpn = forward((api) => api.repairVpn);
export const listVpnReceipts = forward((api) => api.listVpnReceipts);

export const createKaigiMeeting = forward((api) => api.createKaigiMeeting);
export const getKaigiCall = forward((api) => api.getKaigiCall);
export const joinKaigiMeeting = forward((api) => api.joinKaigiMeeting);
export const pollKaigiMeetingSignals = forward(
  (api) => api.pollKaigiMeetingSignals,
);
export const endKaigiMeeting = forward((api) => api.endKaigiMeeting);

export const getNexusLifecycle = (toriiUrl: string) =>
  bridge().getNexusLifecycle({ toriiUrl });
export const getNexusPublicLaneValidators = forward(
  (api) => api.getNexusPublicLaneValidators,
);
export const getNexusPublicLaneStake = forward(
  (api) => api.getNexusPublicLaneStake,
);
export const getNexusPublicLaneRewards = forward(
  (api) => api.getNexusPublicLaneRewards,
);

export const listSubscriptionPlans = forward(
  (api) => api.listSubscriptionPlans,
);
export const listSubscriptions = forward((api) => api.listSubscriptions);
export const getSubscription = forward((api) => api.getSubscription);
export const createSubscription = forward((api) => api.createSubscription);
export const pauseSubscription = forward((api) => api.pauseSubscription);
export const resumeSubscription = forward((api) => api.resumeSubscription);
export const cancelSubscription = forward((api) => api.cancelSubscription);
export const keepSubscription = forward((api) => api.keepSubscription);
export const chargeSubscriptionNow = forward(
  (api) => api.chargeSubscriptionNow,
);
export const reconcileSubscriptionMutation = forward(
  (api) => api.reconcileSubscriptionMutation,
);

export const getSoraCloudHfLeaseStatus = forward(
  (api) => api.getSoraCloudHfLeaseStatus,
);
export const joinSoraCloudHfLease = forward((api) => api.joinSoraCloudHfLease);
export const leaveSoraCloudHfLease = forward(
  (api) => api.leaveSoraCloudHfLease,
);
export const renewSoraCloudHfLease = forward(
  (api) => api.renewSoraCloudHfLease,
);
export const getParameters = forward((api) => api.getParameters);

export const prepareStaking = forward((api) => api.prepareStaking);
export const confirmStaking = forward((api) => api.confirmStaking);
export const cancelStaking = forward((api) => api.cancelStaking);

export const getOfflineWalletOriginal = forward(
  (api) => api.getOfflineWalletOriginal,
);
export const takePendingIrohaConnectDeepLink = forward(
  (api) => api.takePendingIrohaConnectDeepLink,
);

/** DOM event the preload dispatches when a pairing link is waiting. */
export const IROHA_CONNECT_DEEP_LINK_EVENT = "iroha-connect-deep-link";
