import Foundation
import IrohaSwift
import WalletCodec
import WalletCore
import WalletTorii

/// The real wallet: it reads from a Torii server and signs with the vault's key.
public struct LiveWalletService: WalletService {
  public let isSample = false
  public let supportedActions = Set(WalletAction.Kind.allCases)

  private let access: LiveAccess
  private let inspector: EndpointInspector
  private let boundary: ReviewBoundary<LiveDriver>
  private let codec: any InstructionCodec
  private let sockets: ConnectWebSocketFactory

  public init(vault: any WalletVault) { self.init(vault: vault, configuration: .ephemeral) }

  init(
    vault: any WalletVault, configuration: URLSessionConfiguration,
    codec: any InstructionCodec = IrohaCodec(), sockets: ConnectWebSocketFactory? = nil,
    finalityChecks: Int = 30
  ) {
    let access = LiveAccess(vault: vault, configuration: configuration)
    let inspector = EndpointInspector(transport: access.transport)
    self.access = access
    self.inspector = inspector
    self.codec = codec
    self.sockets =
      sockets ?? .urlSessionForExecutionProofs(session: URLSession(configuration: configuration))
    boundary = ReviewBoundary(
      driver: LiveDriver(access: access, inspector: inspector, codec: codec),
      finalityChecks: finalityChecks
    )
  }

  // MARK: Identity

  public func accountID(for publicKey: Data, on network: WalletNetwork) throws -> String {
    // The SDK would take ML-DSA by default, which gives another account.
    try AccountAddress.fromAccount(
      publicKey: publicKey, algorithm: SigningAlgorithm.ed25519.wireName
    )
    .toI105(networkPrefix: network.prefix)
  }

  public func checkAccountID(_ text: String, on network: WalletNetwork) throws {
    guard let address = try? AccountAddress.fromI105(text, expectedPrefix: network.prefix),
      (try? address.toI105(networkPrefix: network.prefix)) == text
    else { throw WalletError.invalidAccountID }
  }

  public func paymentCode(_ request: PaymentRequest, _ context: WalletContext) throws -> String {
    let network = context.connection.network
    try checkAccountID(request.accountID, on: network)
    if request.isAddressOnly { return request.accountID }
    do {
      return try PaymentQRV1.encode(
        networkId: access.networkID(context), chainDiscriminant: network.prefix,
        accountId: request.accountID, amount: request.amount?.literal,
        assetDefinitionId: request.assetID, description: request.note
      )
    } catch is PaymentQRV1.ValidationError {
      throw WalletError.unreadableCode
    }
  }

  public func readPaymentCode(_ text: String, _ context: WalletContext) throws -> PaymentRequest {
    let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
    let network = context.connection.network
    guard PaymentRequest.isCode(text) else {
      try checkAccountID(text, on: network)
      return PaymentRequest(accountID: text)
    }
    do {
      let code = try PaymentQRV1.decode(
        text, expectedNetworkId: access.networkID(context), chainDiscriminant: network.prefix
      )
      let amount = try code.amount.map { literal in
        guard let amount = TokenAmount(canonical: literal) else { throw WalletError.unreadableCode }
        return amount
      }
      return PaymentRequest(
        accountID: code.accountId, assetID: code.assetDefinitionId, amount: amount,
        note: code.description
      )
    } catch PaymentQRV1.ValidationError.networkMismatch {
      throw WalletError.codeNotFor(network)
    } catch is PaymentQRV1.ValidationError {
      throw WalletError.unreadableCode
    }
  }

  public func fingerprint(_ content: Data) throws -> String {
    guard let literal = HashLiteral.literal(hex: IrohaHash.hash(content).hexText) else {
      throw WalletError.unreadableAnswer
    }
    return literal
  }

  public func inspect(_ connection: WalletConnection, expected: NetworkIdentity?) async
    -> EndpointReport
  {
    await inspector.inspect(connection, expected: expected)
  }

  // MARK: Wallet

  public func holdings(_ context: WalletContext) async throws -> [Holding] {
    try await access.reader(context).holdings(of: context.accountID)
  }

  public func activity(_ context: WalletContext, after cursor: String?) async throws
    -> WalletCore.Page<ActivityItem>
  {
    try await access.reader(context).activity(of: context.accountID, after: cursor)
  }

  public func resolveAlias(_ alias: String, _ context: WalletContext) async throws -> String {
    guard (try? AccountAliasName(parsing: alias)) != nil else { throw WalletError.aliasNotFound }
    let found = try await access.calling(context) { client, auth in
      try await client.resolveAccountAlias(alias, canonicalAuth: auth)
    }
    guard let found else { throw WalletError.aliasNotFound }
    try checkAccountID(found.accountId, on: context.connection.network)
    return found.accountId
  }

  // MARK: Writes

  public func prepare(_ action: WalletAction, _ context: WalletContext) async throws
    -> ActionReview
  {
    guard supportedActions.contains(action.kind) else { throw WalletError.notInThisApp }
    return try await boundary.prepare(action, context)
  }

  public func confirm(_ review: ActionReview.ID, _ context: WalletContext) async throws
    -> ActionOutcome
  {
    try await boundary.confirm(review, context)
  }

  public func cancel(_ review: ActionReview.ID) async { await boundary.cancel(review) }

  public func outcome(of hash: String, _ context: WalletContext) async throws -> ActionOutcome {
    try await boundary.outcome(of: hash, context)
  }

  // MARK: Other reads

  public func staking(_ context: WalletContext) async throws -> StakingOverview {
    try await access.reader(context).staking(of: context.accountID)
  }

  public func subscriptions(_ context: WalletContext) async throws -> SubscriptionOverview {
    try await access.reader(context).subscriptions(of: context.accountID)
  }

  public func parliament(_ context: WalletContext) async throws -> ParliamentOverview {
    try await access.reader(context).parliament()
  }

  public func courts(_ context: WalletContext) async throws -> CourtOverview {
    try await access.reader(context).courts()
  }

  public func escrow(_ id: String, _ context: WalletContext) async throws -> Escrow {
    try await access.reader(context).escrow(id)
  }

  public func network(_ context: WalletContext) async throws -> NetworkOverview {
    try await access.reader(context).network()
  }

  public func lease(_ query: LeaseQuery, _ context: WalletContext) async throws -> LeasePool? {
    try await access.reader(context).lease(query, of: context.accountID)
  }

  public func offlineRecord(_ query: OfflineRecordQuery, _ context: WalletContext) async throws
    -> Data
  {
    try await access.reader(context).offlineRecord(query)
  }

  public func vpn(_ context: WalletContext) async throws -> VPNOverview {
    try await access.reader(context).vpn(of: context.accountID)
  }

  public func bridge(_ context: WalletContext) async throws -> BridgeOverview {
    guard let identity = context.identity else { throw WalletError.writesBlocked(.unverified) }
    return try await access.reader(context).bridge(on: identity)
  }

  public func kaigiCall(_ id: String, _ context: WalletContext) async throws -> KaigiRecord {
    try await access.reader(context).kaigiCall(id)
  }

  public func kaigiSignals(_ callID: String, _ context: WalletContext, after cursor: String?)
    async throws -> WalletCore.Page<KaigiSignal>
  {
    try await access.reader(context).kaigiSignals(to: callID, after: cursor)
  }

  public func connect(to link: ConnectLink, _ context: WalletContext) async throws
    -> any WalletCore.ConnectSession
  {
    try await LiveConnectSession.open(
      link, context, access: access, inspector: inspector, codec: codec, sockets: sockets
    )
  }
}
