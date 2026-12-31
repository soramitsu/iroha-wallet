import Foundation
import WalletCore

/// Made-up data for the sample app and for tests. It reaches no network, and the
/// real app does not link it.
public struct SampleService: WalletService {
  public enum Scenario: String, CaseIterable, Sendable {
    case normal, empty, offline, notOnLedger, readOnly
  }

  public static let identity = NetworkIdentity(
    networkID: HashLiteral.literal(hex: String(repeating: "5a", count: 31) + "a5")!, prefix: 369
  )

  public let calls = SampleCalls()
  private let scenario: Scenario
  private let boundary: ReviewBoundary<SampleDriver>

  public init(_ scenario: Scenario = .normal, driver: SampleDriver = SampleDriver()) {
    self.scenario = scenario
    boundary = ReviewBoundary(driver: driver, finalityChecks: 3, pause: {})
  }

  public var isSample: Bool { true }
  public var supportedActions: Set<WalletAction.Kind> { Set(WalletAction.Kind.allCases) }

  // MARK: Accounts

  public func accountID(for publicKey: Data, on network: WalletNetwork) throws -> String {
    let body = SampleData.accountBodies[publicKey.hexText]
    let made = Data(Blake2b.hash(publicKey).prefix(24)).hexText.uppercased()
    return (network == .taira ? "test" : "sora") + (body ?? "SAMPLE\(made)")
  }

  public func checkAccountID(_ text: String, on network: WalletNetwork) throws {
    guard text.hasPrefix(network == .taira ? "test" : "sora"), (50...90).contains(text.count),
      text.allSatisfy({ $0.isLetter || $0.isNumber })
    else { throw WalletError.invalidAccountID }
  }

  private static let codeMark = "sample-request"

  public func paymentCode(_ request: PaymentRequest, _ context: WalletContext) throws -> String {
    try checkAccountID(request.accountID, on: context.connection.network)
    if request.isAddressOnly { return request.accountID }
    let parts = [
      Self.codeMark, request.accountID, request.assetID, request.amount?.literal, request.note,
    ]
    return parts.map { $0 ?? "" }.joined(separator: "\n")
  }

  public func readPaymentCode(_ text: String, _ context: WalletContext) throws -> PaymentRequest {
    let network = context.connection.network
    let parts = text.split(separator: "\n", maxSplits: 4, omittingEmptySubsequences: false)
      .map(String.init)
    guard parts[0] == Self.codeMark else {
      let accountID = text.trimmingCharacters(in: .whitespacesAndNewlines)
      if PaymentRequest.isCode(accountID) { throw WalletError.unreadableCode }
      try checkAccountID(accountID, on: network)
      return PaymentRequest(accountID: accountID)
    }
    guard parts.count == 5 else { throw WalletError.unreadableCode }
    guard (try? checkAccountID(parts[1], on: network)) != nil else {
      throw WalletError.codeNotFor(network)
    }
    return PaymentRequest(
      accountID: parts[1], assetID: parts[2].isEmpty ? nil : parts[2],
      amount: TokenAmount(canonical: parts[3]), note: parts[4].isEmpty ? nil : parts[4]
    )
  }

  public func fingerprint(_ content: Data) throws -> String {
    guard let literal = HashLiteral.literal(hex: Blake2b.marked(content).hexText) else {
      throw WalletError.unreadableAnswer
    }
    return literal
  }

  public func inspect(_ connection: WalletConnection, expected: NetworkIdentity?) async
    -> EndpointReport
  {
    let identity = NetworkIdentity(
      networkID: Self.identity.networkID, prefix: connection.network.prefix
    )
    return EndpointReport(
      connection: connection, contact: scenario == .offline ? .silent : .answered, expected: expected,
      observed: scenario == .offline ? nil : identity,
      genesisNetworkID: scenario == .offline || scenario == .readOnly ? nil : identity.networkID,
      operations: OperationGroup.allCases.reduce(into: []) { $0.formUnion($1.required) }
    )
  }

  // MARK: Reads

  private func read<Value>(_ value: Value, empty: Value) throws -> Value {
    switch scenario {
    case .normal, .readOnly: value
    case .empty: empty
    case .offline: throw WalletError.offline
    case .notOnLedger: throw WalletError.accountNotOnLedger
    }
  }

  public func holdings(_ context: WalletContext) async throws -> [Holding] {
    if scenario == .notOnLedger { return [] }
    return try read(SampleData.holdings, empty: [])
  }

  public func activity(_ context: WalletContext, after cursor: String?) async throws
    -> Page<ActivityItem>
  {
    if scenario == .notOnLedger { return Page([]) }
    let pages = Page(SampleData.activity(page: cursor == nil ? 0 : 1), next: cursor == nil ? "2" : nil)
    return try read(pages, empty: Page([]))
  }

  public func resolveAlias(_ alias: String, _ context: WalletContext) async throws -> String {
    guard alias.hasPrefix("alice@") else { throw WalletError.aliasNotFound }
    return SampleData.people[0]
  }

  public func staking(_ context: WalletContext) async throws -> StakingOverview {
    try read(
      SampleData.staking,
      empty: StakingOverview(lane: 0, validators: [], positions: [], rewards: .zero)
    )
  }

  public func subscriptions(_ context: WalletContext) async throws -> SubscriptionOverview {
    try read(SampleData.subscriptions, empty: SubscriptionOverview(subscriptions: [], plans: []))
  }

  public func parliament(_ context: WalletContext) async throws -> ParliamentOverview {
    try read(SampleData.parliament(isCitizen: true), empty: SampleData.parliament(isCitizen: false))
  }

  public func courts(_ context: WalletContext) async throws -> CourtOverview {
    try read(SampleData.courts(for: context.accountID), empty: CourtOverview(escrows: [], docket: nil))
  }

  public func escrow(_ id: String, _ context: WalletContext) async throws -> Escrow {
    let courts = try await courts(context)
    guard let escrow = (courts.escrows + (courts.docket ?? [])).first(where: { $0.id == id }) else {
      throw WalletError.notFound
    }
    return escrow
  }

  public func network(_ context: WalletContext) async throws -> NetworkOverview {
    try read(SampleData.network, empty: SampleData.network)
  }

  public func lease(_ query: LeaseQuery, _ context: WalletContext) async throws -> LeasePool? {
    try read(SampleData.lease, empty: nil)
  }

  public func offlineRecord(_ query: OfflineRecordQuery, _ context: WalletContext) async throws
    -> Data
  {
    if scenario == .offline { throw WalletError.offline }
    guard query.path != nil, scenario != .empty else { throw WalletError.notFound }
    return Data("NRT0 sample".utf8)
  }

  public func vpn(_ context: WalletContext) async throws -> VPNOverview {
    try read(SampleData.vpn, empty: SampleData.vpn)
  }

  public func bridge(_ context: WalletContext) async throws -> BridgeOverview {
    try read(SampleData.bridge, empty: BridgeOverview(routes: [], messages: []))
  }

  public func kaigiCall(_ id: String, _ context: WalletContext) async throws -> KaigiRecord {
    guard scenario != .offline else { throw WalletError.offline }
    guard let record = calls.record, record.callID == id else { throw WalletError.notFound }
    return record
  }

  public func kaigiSignals(_ callID: String, _ context: WalletContext, after cursor: String?)
    async throws -> Page<KaigiSignal>
  {
    if scenario == .offline { throw WalletError.offline }
    return Page(calls.signals)
  }

  public func connect(to link: ConnectLink, _ context: WalletContext) async throws
    -> any ConnectSession
  {
    if scenario == .offline { throw WalletError.offline }
    return SampleConnectSession(link, context)
  }

  // MARK: Writes

  public func prepare(_ action: WalletAction, _ context: WalletContext) async throws -> ActionReview {
    try await boundary.prepare(action, context)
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
}

public struct SampleDraft: ActionDraft {
  public let action: WalletAction
  public let createdID: String?
  public let lastBlock: UInt64?
  let hash: String
}

/// Pretends to be the ledger. Tests use the switches to reach every outcome.
public actor SampleDriver: ReviewDriver {
  public enum Ending: Sendable { case finalized, rejected, pending, connectionLost }

  private let ending: Ending
  private var fees: [String]
  private let canWrite: Bool
  private let lastBlock: UInt64?
  public private(set) var signatures = 0

  /// `fees` are the network fee of each quote in turn; the last one stays.
  public init(
    ending: Ending = .finalized, fees: [String] = ["0.0021"], canWrite: Bool = true,
    lastBlock: UInt64? = nil
  ) {
    self.lastBlock = lastBlock
    self.ending = ending
    self.fees = fees
    self.canWrite = canWrite
  }

  public func verify(_ action: WalletAction, _ context: WalletContext) throws {
    if !canWrite { throw WalletError.writesBlocked(.mismatched) }
  }

  public func draft(_ action: WalletAction, _ context: WalletContext, at date: Date)
    -> SampleDraft
  {
    let seed = Data("\(action)\(context.accountID)\(date.timeIntervalSince1970)".utf8)
    let createdID: String? =
      switch action {
      case .openEscrow: HashLiteral.literal(hex: Blake2b.marked(seed).hexText)
      case .createReferendum: "sample-question"
      default: nil
      }
    return SampleDraft(
      action: action, createdID: createdID, lastBlock: lastBlock, hash: Blake2b.hash(seed).hexText
    )
  }

  public func quote(_ draft: SampleDraft, _ context: WalletContext) -> FeeQuote {
    let fee = fees.count > 1 ? fees.removeFirst() : fees[0]
    return FeeQuote(
      terms: Data(fee.utf8),
      fees: [
        ActionReview.Fee(
          kind: .network, maximum: AssetAmount(AssetID.xor, TokenAmount(canonical: fee)!)
        )
      ],
      nextBlock: SampleData.height + 1
    )
  }

  public func sign(_ draft: SampleDraft, _ quote: FeeQuote, _ context: WalletContext)
    -> (signed: String, hash: String)
  {
    signatures += 1
    return (draft.hash, draft.hash)
  }

  public func submit(_ signed: String, _ context: WalletContext) throws {
    if ending == .connectionLost { throw WalletError.offline }
  }

  public func outcome(of hash: String, _ context: WalletContext) -> ActionOutcome {
    switch ending {
    case .finalized: .finalized(hash: hash, height: SampleData.height)
    case .rejected: .rejected(hash: hash, reason: "Not enough XOR")
    case .pending, .connectionLost: .pending(hash: hash)
    }
  }
}
