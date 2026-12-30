import Foundation

/// Every read and write of the wallet. Screens and their models know only this.
public protocol WalletService: Sendable {
  var isSample: Bool { get }
  /// The actions this app can build, sign and prove.
  var supportedActions: Set<WalletAction.Kind> { get }

  func accountID(for publicKey: Data, on network: WalletNetwork) throws -> String
  /// Throws unless the text is an exact account ID of this network.
  func checkAccountID(_ text: String, on network: WalletNetwork) throws

  /// The text of a QR code that asks for a payment. An account alone is its plain ID.
  func paymentCode(_ request: PaymentRequest, _ context: WalletContext) throws -> String
  /// Reads such a code for the exact network of this wallet, and throws for any other.
  func readPaymentCode(_ text: String, _ context: WalletContext) throws -> PaymentRequest

  /// The ledger's hash of a file. The file itself never leaves the device.
  func fingerprint(_ content: Data) throws -> String

  func inspect(_ connection: WalletConnection, expected: NetworkIdentity?) async -> EndpointReport

  func holdings(_ context: WalletContext) async throws -> [Holding]
  func activity(_ context: WalletContext, after cursor: String?) async throws -> Page<ActivityItem>
  func resolveAlias(_ alias: String, _ context: WalletContext) async throws -> String

  func prepare(_ action: WalletAction, _ context: WalletContext) async throws -> ActionReview
  func confirm(_ review: ActionReview.ID, _ context: WalletContext) async throws -> ActionOutcome
  func cancel(_ review: ActionReview.ID) async
  func outcome(of hash: String, _ context: WalletContext) async throws -> ActionOutcome

  func staking(_ context: WalletContext) async throws -> StakingOverview
  func subscriptions(_ context: WalletContext) async throws -> SubscriptionOverview
  func parliament(_ context: WalletContext) async throws -> ParliamentOverview
  func courts(_ context: WalletContext) async throws -> CourtOverview
  func escrow(_ id: String, _ context: WalletContext) async throws -> Escrow
  func network(_ context: WalletContext) async throws -> NetworkOverview
  func lease(_ query: LeaseQuery, _ context: WalletContext) async throws -> LeasePool?
  func offlineRecord(_ query: OfflineRecordQuery, _ context: WalletContext) async throws -> Data
  func vpn(_ context: WalletContext) async throws -> VPNOverview
  func bridge(_ context: WalletContext) async throws -> BridgeOverview
  func kaigiCall(_ id: String, _ context: WalletContext) async throws -> KaigiRecord
  /// Messages to the host of a call. Only the host can read them.
  func kaigiSignals(_ callID: String, _ context: WalletContext, after cursor: String?) async throws
    -> Page<KaigiSignal>

  /// Opens the relay of the wallet's own server and waits for the app to say what it wants.
  func connect(to link: ConnectLink, _ context: WalletContext) async throws -> any ConnectSession
}
