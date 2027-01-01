import type { StakingBridge } from "./staking";
import type { ConnectTransactionReview } from "./connectTransactionReview";
import type { OfflineBridge } from "./offline";
import type { SccpBridge } from "./sccp";
import type { BackupBridge } from "./backup";
import type { ActivityBridge } from "./activity";
import type { AppearanceBridge } from "./appearance";
import type {
  AssetTransferContext,
  PendingAssetTransfer,
  PrepareAssetTransferInput,
  PreparedAssetTransfer,
  ConfirmAssetTransferInput,
  AssetTransferConfirmation,
  CancelAssetTransferInput,
} from "./assetTransfer";
import type {
  CancelCivicActionInput,
  CitizenshipRelease,
  CivicActionConfirmation,
  CivicReadContext,
  ConfirmCivicActionInput,
  CourtDocketPage,
  DocketStatus,
  EscrowRead,
  EscrowsPage,
  ParliamentAttemptsPage,
  PendingCivicAction,
  PrepareCivicActionInput,
  PreparedCivicAction,
  ReferendaPage,
} from "./parliament";
import type { TransactionReviewContext } from "./transactionReview";
import type {
  EndpointInspection,
  EndpointNetworkContext,
} from "@/types/endpointInspection";
import type {
  Page,
  ToriiAccountAssetRow,
  ToriiExplorerAccountQrSnapshot,
  ToriiExplorerMetricsSnapshot,
  ToriiHealthStatus,
  ToriiTransactionRow,
} from "@iroha/iroha-js";

export type ToriiHealth = ToriiHealthStatus | null;

export interface WalletSigningContext {
  toriiUrl: string;
  networkId: string;
  networkPrefix: number;
}

export interface AuthenticatedAccountReadInput extends WalletSigningContext {
  accountId: string;
}

export interface WalletAccountContext extends AuthenticatedAccountReadInput {
  chainId: string;
}

export interface AccountPageInput extends AuthenticatedAccountReadInput {
  limit?: number;
  cursor?: string;
}

export interface AccountAssetsInput extends AccountPageInput {
  assetDefinitionId?: string;
}

export interface AccountAddressView {
  accountId: string;
  publicKeyHex: string;
  signingAlgorithm: string;
}

export interface RecoveryAccountInput {
  recoveryPhrase: string;
  signingAlgorithm: string;
  networkPrefix: number;
}

export interface AccountAliasResolutionResponse {
  alias: string;
  accountId: string;
  resolved: boolean;
  source?: string;
}

export type AccountAssetItem = ToriiAccountAssetRow;
export type AccountAssetsResponse = Page<AccountAssetItem>;
export type AccountTransactionItem = ToriiTransactionRow;
export type AccountTransactionsResponse = Page<AccountTransactionItem>;

export type ExplorerMetricsResponse = ToriiExplorerMetricsSnapshot;

export interface ExplorerEconometricsTopHolder {
  accountId: string;
  balance: string;
}

export interface ExplorerEconometricsLorenzPoint {
  population: number;
  share: number;
}

export interface ExplorerDistributionSnapshot {
  gini: number;
  hhi: number;
  theil: number;
  entropy: number;
  entropyNormalized: number;
  nakamoto33: number;
  nakamoto51: number;
  nakamoto67: number;
  top1: number;
  top5: number;
  top10: number;
  median: string | null;
  p90: string | null;
  p99: string | null;
  lorenz: ExplorerEconometricsLorenzPoint[];
}

export interface ExplorerAssetDefinitionSnapshotResponse {
  definitionId: string;
  computedAtMs: number;
  holdersTotal: number;
  totalSupply: string;
  topHolders: ExplorerEconometricsTopHolder[];
  distribution: ExplorerDistributionSnapshot;
}

export interface ExplorerEconometricsVelocityWindow {
  key: string;
  startMs: number;
  endMs: number;
  transfers: number;
  uniqueSenders: number;
  uniqueReceivers: number;
  amount: string;
}

export interface ExplorerEconometricsIssuanceWindow {
  key: string;
  startMs: number;
  endMs: number;
  mintCount: number;
  burnCount: number;
  minted: string;
  burned: string;
  net: string;
}

export interface ExplorerEconometricsIssuanceSeriesPoint {
  bucketStartMs: number;
  minted: string;
  burned: string;
  net: string;
}

export interface ExplorerAssetDefinitionEconometricsResponse {
  definitionId: string;
  computedAtMs: number;
  velocityWindows: ExplorerEconometricsVelocityWindow[];
  issuanceWindows: ExplorerEconometricsIssuanceWindow[];
  issuanceSeries: ExplorerEconometricsIssuanceSeriesPoint[];
}

export interface NetworkRuntimeStats {
  queueSize: number | null;
  queueCapacity: number | null;
  commitTimeMs: number | null;
  effectiveBlockTimeMs: number | null;
  txQueueSaturated: boolean | null;
  highestQcHeight: number | null;
  lockedQcHeight: number | null;
  currentBlockHeight: number | null;
  finalizedBlockHeight: number | null;
  finalizationLag: number | null;
}

export interface NetworkGovernanceStats {
  laneCount: number | null;
  dataspaceCount: number | null;
  validatorCount: number | null;
}

export interface NetworkStatsResponse {
  collectedAtMs: number;
  xorAssetDefinitionId: string;
  explorer: ExplorerMetricsResponse | null;
  supply: ExplorerAssetDefinitionSnapshotResponse | null;
  econometrics: ExplorerAssetDefinitionEconometricsResponse | null;
  runtime: NetworkRuntimeStats;
  governance: NetworkGovernanceStats;
  warnings: string[];
  partial: boolean;
  /** The explorer answers only accounts that the ledger holds. */
  accountNotOnLedger: boolean;
}

/** What a payee asks for. Nothing in it is signed, so the payer reviews all of it. */
export interface PaymentRequest {
  accountId: string;
  assetDefinitionId: string | null;
  amount: string | null;
  note: string | null;
}

export interface PaymentRequestNetwork {
  networkId: string;
  networkPrefix: number;
}

export type ExplorerAccountQrResponse = ToriiExplorerAccountQrSnapshot;

export type VpnExitClass = "standard" | "low-latency" | "high-security";
export type VpnReceiptSource = "torii" | "relay" | "wsv";
export type VpnReceiptStatus =
  | "disconnected"
  | "expired"
  | "replaced"
  | "settlement_pending"
  | "settled";

export interface VpnAuthContext {
  toriiUrl: string;
  accountId: string;
  chainId?: string;
  networkId?: string;
  networkPrefix?: number;
}

export interface VpnAvailability {
  platformSupported: boolean;
  helperManaged: boolean;
  helperReady: boolean;
  serverReachable: boolean;
  profileAvailable: boolean;
  actionsEnabled: boolean;
  status: "ready" | "unsupported" | "unavailable" | "error";
  message: string;
  helperVersion: string;
  platform: string;
  controllerInstalled: boolean;
  controllerVersion: string | null;
  controllerKind: string | null;
  controllerPath: string | null;
  repairRequired: boolean;
  systemTunnelConfigured: boolean;
  systemTunnelActive: boolean;
  systemTunnelKind: string | null;
  systemTunnelInterface: string | null;
  systemTunnelService: string | null;
}

export interface VpnProfile {
  available: boolean;
  relayEndpoint: string;
  supportedExitClasses: VpnExitClass[];
  defaultExitClass: VpnExitClass;
  leaseSecs: number;
  dnsPushIntervalSecs: number;
  meterFamily: string;
  routePushes: string[];
  excludedRoutes: string[];
  dnsServers: string[];
  tunnelAddresses: string[];
  mtuBytes: number;
  displayBillingLabel: string;
}

export interface VpnReceipt {
  sessionId: string;
  accountId: string;
  exitClass: VpnExitClass;
  relayEndpoint: string;
  meterFamily: string;
  connectedAtMs: number;
  disconnectedAtMs: number;
  durationMs: number;
  bytesIn: number;
  bytesOut: number;
  status: VpnReceiptStatus;
  receiptSource: VpnReceiptSource;
  quoteId: string;
  paymentTxHash: string;
  feeAssetId: string;
  escrowAccountId: string;
  operatorAccountId: string;
  leaseFee: string;
  earnedFee: string;
  refundedFee: string;
  leaseIdHex: string;
  settleLeaseInstruction: {
    wireId: string;
    payloadHex: string;
  } | null;
}

export interface VpnStatus {
  state:
    | "idle"
    | "connecting"
    | "connected"
    | "disconnecting"
    | "reconciling"
    | "settlement-pending"
    | "repair-needed"
    | "error";
  sessionId: string | null;
  exitClass: VpnExitClass | null;
  relayEndpoint: string | null;
  connectedAtMs: number | null;
  expiresAtMs: number | null;
  durationMs: number;
  bytesIn: number;
  bytesOut: number;
  routePushes: string[];
  excludedRoutes: string[];
  dnsServers: string[];
  tunnelAddresses: string[];
  mtuBytes: number;
  helperStatus: string;
  controllerInstalled: boolean;
  controllerVersion: string | null;
  controllerKind: string | null;
  reconcileState: string | null;
  repairRequired: boolean;
  remoteSessionActive: boolean;
  systemTunnelActive: boolean;
  systemTunnelKind: string | null;
  systemTunnelInterface: string | null;
  systemTunnelService: string | null;
  errorMessage: string | null;
  lastReceipt: VpnReceipt | null;
}

export interface TransactionFeeView {
  amount: string;
  assetId: string;
}

export interface TransactionFinalityProof {
  status: "finalized";
  transactionHash: string;
  blockHeight: number;
  blockHash: string;
  finalizedBlockHeight: number;
}

export interface TransactionSubmissionResult {
  hash: string;
  finality: TransactionFinalityProof;
  fee?: TransactionFeeView | null;
}

/** The session's endpoint-derived NetworkId is pinned and reverified before signing. */
export type IrohaConnectWalletContext = WalletAccountContext;

export interface IrohaConnectPermissions {
  methods: string[];
  events: string[];
  resources: string[] | null;
}

export type IrohaConnectProcessedFrame =
  | { kind: "server_event" }
  | { kind: "closed"; reason: string }
  | { kind: "response"; frameBase64: string; error: string }
  | {
      kind: "request";
      requestToken: string;
      requestType: "sign_request_raw" | "sign_request_tx";
      domainTag: string | null;
      byteLength: number;
      payloadPreviewHex: string;
      /** Decoded payload review for `sign_request_tx`; null for raw requests. */
      review: ConnectTransactionReview | null;
    }
  | { kind: "ignored" };

export interface KaigiSignalKeyPair {
  publicKeyBase64Url: string;
  privateKeyBase64Url: string;
}

export interface KaigiHostSessionSecretMaterial {
  inviteSecretBase64Url: string;
  hostKaigiKeys: KaigiSignalKeyPair;
}

export type KaigiMeetingPrivacy = "transparent";
export type KaigiPeerIdentityReveal = "RevealAfterJoin";

export interface KaigiOfferDescription {
  type: "offer";
  sdp: string;
}

export interface KaigiAnswerDescription {
  type: "answer";
  sdp: string;
}

export interface KaigiMeetingView {
  callId: string;
  meetingCode: string;
  title?: string;
  hostAccountId?: string;
  hostDisplayName?: string;
  hostParticipantId?: string;
  hostKaigiPublicKeyBase64Url: string;
  scheduledStartMs: number;
  expiresAtMs: number;
  createdAtMs: number;
  live: boolean;
  ended: boolean;
  endedAtMs?: number;
  privacyMode: KaigiMeetingPrivacy;
  peerIdentityReveal: KaigiPeerIdentityReveal;
  rosterRootHex: string;
  offerDescription: KaigiOfferDescription;
}

export interface KaigiMeetingSignalRecord {
  entrypointHash: string;
  authority?: string;
  timestampMs?: number;
  callId: string;
  participantAccountId?: string;
  participantId: string;
  participantName: string;
  walletIdentity?: string;
  roomId?: string;
  createdAtMs: number;
  answerDescription: KaigiAnswerDescription;
}

export interface KaigiMeetingSignalsPage {
  items: KaigiMeetingSignalRecord[];
  nextCursor?: string;
}

export interface NexusLaneGovernanceSnapshot {
  lane_id: number;
  alias: string;
  dataspace_id: number;
  validator_ids: string[];
  [key: string]: unknown;
}

export interface NexusDataspaceCommitmentSnapshot {
  lane_id: number;
  dataspace_id: number;
  [key: string]: unknown;
}

export interface NexusLifecycleLaneView {
  id: number;
  shard_id: number | null;
  dataspace_id: string;
  alias: string;
  description: string | null;
  visibility: "public" | "restricted";
  lane_type: string | null;
  governance: string | null;
  settlement: string | null;
  storage: "full_replica" | "commitment_only" | "split_replica";
  proof_scheme: "sorafs_por_blake3";
  manifest_policy: "strict" | "audit";
  confidential_compute: {
    mechanism: "encryption" | "secret_sharing";
    key_version: number;
    allowed_audiences: string[];
  } | null;
  scheduler: {
    teu_capacity: number | null;
    starvation_bound_slots: number | null;
  } | null;
  settlement_buffer: {
    account_id: string;
    asset_definition_id: string;
    capacity: string;
  } | null;
  metadata: Record<string, string>;
}

export interface NexusLifecycleIncarnationView {
  lane_id: number;
  incarnation: string;
}

export interface NexusLifecycleView {
  version: number;
  lane_count: number;
  lanes: NexusLifecycleLaneView[];
  catalog_hash: string;
  incarnations: NexusLifecycleIncarnationView[];
  incarnation_root: string;
  runtime_catalog_hash: string | null;
}

export type PublicLaneValidatorStatusView =
  | { type: "PendingActivation"; activates_at_height: number }
  | { type: "Active" }
  | { type: "AwaitingReadiness"; missed_target_epoch: number }
  | { type: "Exiting"; releases_at_ms: number }
  | { type: "Exited" }
  | { type: "Slashed"; slash_id: string };

export interface PublicLaneValidatorRecordView {
  lane_id: number;
  validator: string;
  peer_id: string;
  stake_account: string;
  total_stake: string;
  self_stake: string;
  status: PublicLaneValidatorStatusView;
  activation_height: number | null;
  deactivation_height: number | null;
  election_exit_height: number | null;
  authority_source: "staking" | "manifest";
  metadata: Record<string, unknown>;
}

export interface PublicLaneValidatorsResponseView {
  lane_id: number;
  total: number;
  items: PublicLaneValidatorRecordView[];
}

export interface PublicLaneStakeLotView {
  liability_start_height: number;
  amount: string;
}

export interface PublicLaneUnbondingView {
  request_id: string;
  amount: string;
  lots: PublicLaneStakeLotView[];
  release_at_ms: number;
  slashable_through_height: number;
  liability_release_height: number;
}

export interface PublicLaneStakeShareView {
  lane_id: number;
  validator: string;
  staker: string;
  bonded: string;
  lots: PublicLaneStakeLotView[];
  metadata: Record<string, unknown>;
  pending_unbonds: PublicLaneUnbondingView[];
}

export interface PublicLaneStakeResponseView {
  lane_id: number;
  total: number;
  items: PublicLaneStakeShareView[];
}

export interface PublicLanePendingRewardView {
  lane_id: number;
  account: string;
  asset: string;
  beneficiary_id: string;
  beneficiary_revision: number | bigint;
  expected_claim_sequence: number | bigint;
  lifecycle_seal: string;
  claimable: boolean;
  amount: string;
}

export interface PublicLaneRewardsResponseView {
  lane_id: number;
  total: number;
  items: PublicLanePendingRewardView[];
}

export interface SubscriptionPageInput {
  toriiUrl: string;
  provider?: string;
  limit?: number;
  cursor?: string;
}

export interface SubscriptionPlanPageInput extends SubscriptionPageInput {
  planId?: string;
}

export interface SubscriptionListInput extends SubscriptionPageInput {
  ownedBy?: string;
  status?: SubscriptionStatusView;
}

export interface SubscriptionMutationInput extends WalletAccountContext {
  subscriptionId: string;
}

export interface SubscriptionCreateInput extends SubscriptionMutationInput {
  planId: string;
  firstChargeMs?: number;
}

export interface SubscriptionChargeInput extends SubscriptionMutationInput {
  chargeAtMs?: number;
}

export interface SubscriptionCancelInput extends SubscriptionMutationInput {
  cancelMode: "immediate" | "period_end";
}

export interface SubscriptionReconcileInput extends SubscriptionMutationInput {
  action: SubscriptionMutationActionView;
  transactionHash: string;
}

export type SubscriptionStatusView =
  | "active"
  | "paused"
  | "past_due"
  | "canceled"
  | "suspended";

export interface SubscriptionPlanListItemView {
  plan_id: string;
  plan: Record<string, unknown>;
}

export interface SubscriptionPlanListResponseView {
  items: SubscriptionPlanListItemView[];
  nextCursor: string | null;
}

export interface SubscriptionListItemView {
  subscription_id: string;
  subscription: Record<string, unknown>;
  invoice: Record<string, unknown> | null;
  plan: Record<string, unknown> | null;
}

export interface SubscriptionListResponseView {
  items: SubscriptionListItemView[];
  nextCursor: string | null;
}

export type SubscriptionMutationActionView =
  | "create"
  | "pause"
  | "resume"
  | "cancel"
  | "keep"
  | "charge_now";

export interface SubscriptionActionResponseView {
  ok: boolean;
  action: SubscriptionMutationActionView;
  subscription_id: string;
  tx_hash_hex: string;
  finality: TransactionFinalityProof;
  state_status: "confirmed" | "advanced" | "indexing";
  reconciliation_message?: string;
  fee?: TransactionFeeView | null;
  billing_trigger_id?: string;
  usage_trigger_id?: string | null;
  first_charge_ms?: number;
}

export interface SoraCloudHfLeaseStatusInput
  extends AuthenticatedAccountReadInput {
  repoId: string;
  revision: string;
  storageClass: SoraCloudStorageClassView;
  leaseTermMs: number;
}

export interface SoraCloudHfLeaseJoinInput extends SoraCloudHfLeaseStatusInput {
  chainId: string;
  serviceName: string;
  apartmentName: string | null;
  leaseAssetDefinitionId: string;
  baseFee: string;
}

export interface SoraCloudHfLeaseLeaveInput
  extends SoraCloudHfLeaseStatusInput {
  chainId: string;
  serviceName: string | null;
  apartmentName: string | null;
}

export type SoraCloudStorageClassView = "hot" | "warm" | "cold";

export interface SoraCloudTaggedStatusView<T extends string> {
  status: T;
  value: null;
}

export interface SoraCloudTaggedActionView<T extends string> {
  action: T;
  value: null;
}

export interface SoraCloudHfSourceView {
  schema_version: 1;
  source_id: string;
  repo_id: string;
  resolved_revision: string;
  created_at_ms: number;
  updated_at_ms: number;
}

export interface SoraCloudHfQueuedWindowView {
  sponsor_account_id: string;
  lease_asset_definition_id: string;
  base_fee: string;
  sponsored_at_ms: number;
  window_started_at_ms: number;
  window_expires_at_ms: number;
  service_name: string;
  apartment_name: string | null;
}

export interface SoraCloudHfLeasePoolView {
  schema_version: 1;
  pool_id: string;
  source_id: string;
  storage_class: SoraCloudStorageClassView;
  lease_asset_definition_id: string;
  base_fee: string;
  lease_term_ms: number;
  window_started_at_ms: number;
  window_expires_at_ms: number;
  active_member_count: number;
  status: SoraCloudTaggedStatusView<
    "Active" | "Draining" | "Expired" | "Retired"
  >;
  queued_next_window: SoraCloudHfQueuedWindowView | null;
}

export interface SoraCloudHfLeaseMemberView {
  schema_version: 1;
  pool_id: string;
  source_id: string;
  account_id: string;
  status: SoraCloudTaggedStatusView<"Active" | "Left">;
  joined_at_ms: number;
  updated_at_ms: number;
  total_paid: string;
  total_refunded: string;
  last_charge: string;
  service_bindings: string[];
  apartment_bindings: string[];
}

export interface SoraCloudHfLeaseAuditEventView {
  schema_version: 1;
  sequence: number;
  action: SoraCloudTaggedActionView<
    | "CreateWindow"
    | "Join"
    | "Leave"
    | "Renew"
    | "Activate"
    | "ActivationFailed"
    | "Retire"
  >;
  pool_id: string;
  source_id: string;
  account_id: string;
  occurred_at_ms: number;
  active_member_count: number;
  charged: string;
  refunded: string;
  lease_expires_at_ms: number;
  failure_reason?: string;
  service_name: string | null;
  apartment_name: string | null;
}

export interface SoraCloudHfLeaseStatusResponseView {
  schema_version: 1;
  source: SoraCloudHfSourceView;
  pool: SoraCloudHfLeasePoolView | null;
  member: SoraCloudHfLeaseMemberView | null;
  latest_audit_event: SoraCloudHfLeaseAuditEventView | null;
  audit_event_count: number;
  storage_base_fee: string;
}

export interface GovernanceCapabilitiesV1 {
  schema: "iroha.governance.capabilities.v1";
  version: 1;
  networkId: string;
  currentHeight: string;
  networkPrefix: number;
  abiVersion: number;
  dataModelVersion: number;
  proposalBackedReferendumBallotsSupported: false;
  standalonePlainBallotsSupported: boolean;
  standaloneZkBallotsSupported: false;
  citizenshipAssetId: string;
  citizenshipBondAmount: string;
  citizenshipEscrowAccount: string;
  votingAssetId: string;
  minBondAmount: string;
  bondEscrowAccount: string;
  minEnactmentDelay: string;
  invitationPhaseBlocks: string;
  targetBodySizes: Readonly<Record<string, string>>;
  supportedProposalKinds: ReadonlyArray<string>;
  supportedRoutes: ReadonlyArray<string>;
}

export interface SigningAlgorithmOption {
  id: string;
  label: string;
  isDefault: boolean;
}

export interface IrohaBridge
  extends StakingBridge,
    OfflineBridge,
    SccpBridge,
    AppearanceBridge,
    ActivityBridge,
    BackupBridge {
  saveAccountQr(input: {
    svg: string;
  }): Promise<{ status: "saved" | "cancelled" }>;
  ping(config: { toriiUrl: string }): Promise<ToriiHealth>;
  inspectEndpoint(config: EndpointNetworkContext): Promise<EndpointInspection>;
  getWalletSigningAlgorithms(
    config: WalletSigningContext,
  ): Promise<SigningAlgorithmOption[]>;
  deriveAccountFromRecoveryPhrase(
    input: RecoveryAccountInput,
  ): AccountAddressView;
  storeAccountFromRecoveryPhrase(
    input: RecoveryAccountInput,
  ): Promise<AccountAddressView>;
  generateKaigiSignalKeyPair(): KaigiSignalKeyPair;
  isSecureVaultAvailable(): Promise<boolean>;
  storeKaigiHostSessionSecret(input: {
    secretId: string;
    material: KaigiHostSessionSecretMaterial;
  }): Promise<void>;
  getKaigiHostSessionSecret(input: {
    secretId: string;
  }): Promise<KaigiHostSessionSecretMaterial | null>;
  deleteKaigiHostSessionSecret(input: { secretId: string }): Promise<void>;
  listAccountSecretFlags(input: {
    accountIds: string[];
  }): Promise<Record<string, boolean>>;
  migrateMinamotoAccountSecrets(input: {
    publicKeysHex: string[];
  }): Promise<void>;
  copyTextToClipboard(input: { text: string }): Promise<void>;
  deriveAccountAddress(input: {
    publicKeyHex: string;
    networkPrefix?: number;
    signingAlgorithm?: string;
  }): AccountAddressView;
  normalizeAccountId(input: {
    accountId: string;
    networkPrefix: number;
  }): string;
  resolveAccountAlias(
    input: AuthenticatedAccountReadInput & { alias: string },
  ): Promise<AccountAliasResolutionResponse>;
  registerAccount(
    input: WalletAccountContext & {
      domainId: string;
      metadata?: Record<string, unknown>;
      authorityAccountId: string;
    },
  ): Promise<TransactionSubmissionResult>;
  getPendingAssetTransfer(
    context: AssetTransferContext,
  ): Promise<PendingAssetTransfer | null>;
  prepareAssetTransfer(
    input: PrepareAssetTransferInput,
  ): Promise<PreparedAssetTransfer>;
  confirmAssetTransfer(
    input: ConfirmAssetTransferInput,
  ): Promise<AssetTransferConfirmation>;
  cancelAssetTransfer(input: CancelAssetTransferInput): void;
  getCitizenshipRelease(input: CivicReadContext): Promise<CitizenshipRelease>;
  listReferenda(
    input: CivicReadContext & { cursor?: string },
  ): Promise<ReferendaPage>;
  listParliamentAttempts(
    input: CivicReadContext & { cursor?: string },
  ): Promise<ParliamentAttemptsPage>;
  listEscrows(
    input: CivicReadContext & { cursor?: string },
  ): Promise<EscrowsPage>;
  /** Null when no such case exists or this wallet may not see it. */
  getEscrow(
    input: CivicReadContext & { escrowId: string },
  ): Promise<EscrowRead | null>;
  /** Null when this wallet is not a court member. */
  listCourtDisputes(
    input: CivicReadContext & { status: DocketStatus; cursor?: string },
  ): Promise<CourtDocketPage | null>;
  getPendingCivicAction(
    context: TransactionReviewContext,
  ): Promise<PendingCivicAction | null>;
  prepareCivicAction(
    input: PrepareCivicActionInput,
  ): Promise<PreparedCivicAction>;
  confirmCivicAction(
    input: ConfirmCivicActionInput,
  ): Promise<CivicActionConfirmation>;
  cancelCivicAction(input: CancelCivicActionInput): void;

  confirmEndpointIdentity(toriiUrl: string, networkId: string): Promise<void>;
  setIrohaConnectContext(input: IrohaConnectWalletContext): void;
  resetIrohaConnectBoundary(): void;
  prepareIrohaConnectSession(input: {
    context: IrohaConnectWalletContext;
    sid: string;
    appPublicKeyHex: string;
    nonceBase64Url: string;
    relayToken: string;
    requestedNetworkId: string;
    permissions: IrohaConnectPermissions | null;
  }): Promise<{ approvalToken: string }>;
  approveIrohaConnectSession(input: {
    approvalToken: string;
  }): Promise<{ sessionToken: string; frameBase64: string }>;
  /**
   * Asynchronous: a transaction request is reviewed in the main process's
   * worker thread, and a raw request first reads the account's registered
   * off-chain signing key and is refused in-band without one.
   */
  processIrohaConnectFrame(input: {
    sessionToken: string;
    frameBase64: string;
  }): Promise<IrohaConnectProcessedFrame>;
  approveIrohaConnectRequest(input: {
    sessionToken: string;
    requestToken: string;
  }): Promise<{ frameBase64: string; signed: boolean }>;
  rejectIrohaConnectRequest(input: {
    sessionToken: string;
    requestToken: string;
  }): { frameBase64: string };
  closeIrohaConnectSession(input: { sessionToken: string }): void;
  /** Take the pending `iroha://connect?...` link opened from another app. */
  takePendingIrohaConnectDeepLink(): Promise<string | null>;
  fetchAccountAssets(input: AccountAssetsInput): Promise<AccountAssetsResponse>;
  fetchAccountTransactions(
    input: AccountPageInput,
  ): Promise<AccountTransactionsResponse>;
  getGovernanceCapabilities(
    input: AuthenticatedAccountReadInput,
  ): Promise<GovernanceCapabilitiesV1>;
  getExplorerMetrics(
    input: AuthenticatedAccountReadInput,
  ): Promise<ExplorerMetricsResponse | null>;
  getNetworkStats(
    input: AuthenticatedAccountReadInput & { assetDefinitionId: string },
  ): Promise<NetworkStatsResponse>;
  getExplorerAccountQr(input: {
    toriiUrl: string;
    accountId: string;
  }): Promise<ExplorerAccountQrResponse>;
  encodePaymentRequest(
    request: PaymentRequest,
    network: PaymentRequestNetwork,
  ): string;
  decodePaymentRequest(
    digits: string,
    network: PaymentRequestNetwork,
  ): PaymentRequest;
  getVpnAvailability(input: { toriiUrl: string }): Promise<VpnAvailability>;
  getVpnProfile(input: { toriiUrl: string }): Promise<VpnProfile | null>;
  getVpnStatus(input?: Partial<VpnAuthContext>): Promise<VpnStatus>;
  connectVpn(
    input: WalletAccountContext & { exitClass: VpnExitClass },
  ): Promise<VpnStatus>;
  disconnectVpn(input?: WalletAccountContext): Promise<VpnStatus>;
  repairVpn(): Promise<VpnStatus>;
  listVpnReceipts(input?: Partial<VpnAuthContext>): Promise<VpnReceipt[]>;
  createKaigiMeeting(
    input: WalletSigningContext & {
      chainId: string;
      hostAccountId: string;
      callId: string;
      title?: string;
      scheduledStartMs: number;
      meetingCode: string;
      inviteSecretBase64Url: string;
      hostDisplayName: string;
      hostParticipantId: string;
      hostKaigiPublicKeyBase64Url: string;
      offerDescription: KaigiOfferDescription;
    },
  ): Promise<TransactionSubmissionResult>;
  getKaigiCall(input: {
    toriiUrl: string;
    callId: string;
    inviteSecretBase64Url: string;
  }): Promise<KaigiMeetingView>;
  joinKaigiMeeting(
    input: WalletSigningContext & {
      chainId: string;
      participantAccountId: string;
      callId: string;
      inviteSecretBase64Url: string;
      participantId: string;
      participantName: string;
      answerDescription: KaigiAnswerDescription;
    },
  ): Promise<TransactionSubmissionResult>;
  pollKaigiMeetingSignals(
    input: AuthenticatedAccountReadInput & {
      callId: string;
      hostKaigiKeys: KaigiSignalKeyPair;
      afterTimestampMs?: number;
      limit?: number;
      cursor?: string;
    },
  ): Promise<KaigiMeetingSignalsPage>;
  endKaigiMeeting(
    input: WalletSigningContext & {
      chainId: string;
      hostAccountId: string;
      callId: string;
      endedAtMs?: number;
    },
  ): Promise<TransactionSubmissionResult>;
  getNexusLifecycle(config: { toriiUrl: string }): Promise<NexusLifecycleView>;
  getNexusPublicLaneValidators(input: {
    toriiUrl: string;
    laneId: number;
  }): Promise<PublicLaneValidatorsResponseView>;
  getNexusPublicLaneStake(input: {
    toriiUrl: string;
    laneId: number;
    validator?: string;
  }): Promise<PublicLaneStakeResponseView>;
  getNexusPublicLaneRewards(input: {
    toriiUrl: string;
    laneId: number;
    account: string;
    assetHoldingId?: string;
  }): Promise<PublicLaneRewardsResponseView>;
  listSubscriptionPlans(
    input: SubscriptionPlanPageInput,
  ): Promise<SubscriptionPlanListResponseView>;
  listSubscriptions(
    input: SubscriptionListInput,
  ): Promise<SubscriptionListResponseView>;
  getSubscription(input: {
    toriiUrl: string;
    subscriptionId: string;
  }): Promise<SubscriptionListItemView>;
  createSubscription(
    input: SubscriptionCreateInput,
  ): Promise<SubscriptionActionResponseView>;
  pauseSubscription(
    input: SubscriptionMutationInput,
  ): Promise<SubscriptionActionResponseView>;
  resumeSubscription(
    input: SubscriptionChargeInput,
  ): Promise<SubscriptionActionResponseView>;
  cancelSubscription(
    input: SubscriptionCancelInput,
  ): Promise<SubscriptionActionResponseView>;
  keepSubscription(
    input: SubscriptionMutationInput,
  ): Promise<SubscriptionActionResponseView>;
  chargeSubscriptionNow(
    input: SubscriptionChargeInput,
  ): Promise<SubscriptionActionResponseView>;
  reconcileSubscriptionMutation(
    input: SubscriptionReconcileInput,
  ): Promise<SubscriptionActionResponseView>;
  getSoraCloudHfLeaseStatus(
    input: SoraCloudHfLeaseStatusInput,
  ): Promise<SoraCloudHfLeaseStatusResponseView>;
  joinSoraCloudHfLease(
    input: SoraCloudHfLeaseJoinInput,
  ): Promise<TransactionSubmissionResult>;
  leaveSoraCloudHfLease(
    input: SoraCloudHfLeaseLeaveInput,
  ): Promise<TransactionSubmissionResult>;
  renewSoraCloudHfLease(
    input: SoraCloudHfLeaseJoinInput,
  ): Promise<TransactionSubmissionResult>;
  getParameters(input: { toriiUrl: string }): Promise<Record<string, unknown>>;
}

declare global {
  interface Window {
    iroha: IrohaBridge;
  }
}
