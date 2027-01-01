import Foundation
import WalletCore

extension ToriiReader {
  public func holdings(of accountID: String) async throws -> [Holding] {
    struct Row: Decodable {
      let accountId: String
      let asset: String
      let quantity: TokenAmount
      let scope: String
    }
    struct Answer: Decodable {
      let items: [Row]
      let nextCursor: String?
    }
    let rows: [Row] = try await unlessNew([]) {
      try await readAll { cursor in
        let answer: Answer = try await read(
          ["v1", "accounts", accountID, "assets"],
          query: [("limit", "50"), ("cursor", cursor), ("include_total", "true")], isSigned: true
        )
        return (answer.items, answer.nextCursor)
      }
    }
    let holdings = try rows.map { row in
      try require(row.accountId == accountID)
      return Holding(
        assetID: row.asset, dataspace: try dataspace(in: row.scope), quantity: row.quantity
      )
    }
    try require(Set(holdings.map(\.id)).count == holdings.count)
    return holdings
  }

  /// An account that the ledger does not hold yet owns nothing and did nothing.
  func unlessNew<Value>(_ nothing: Value, _ read: () async throws -> Value) async throws -> Value {
    do { return try await read() } catch WalletError.accountNotOnLedger { return nothing }
  }

  /// Nil when the ledger keeps this from the account, which must not hide the rest.
  func unlessRefused<Value>(_ read: () async throws -> Value) async throws -> Value? {
    do { return try await read() } catch WalletError.server, WalletError.permissionRequired {
      return nil
    }
  }

  /// The value, or why the ledger keeps it from this account, which must not hide the rest.
  func unlessKept<Value>(_ read: () async throws -> Value) async throws -> (Value?, WalletError?) {
    do { return (try await read(), nil) } catch let error as WalletError {
      switch error {
      case .server, .permissionRequired, .accountNotOnLedger: return (nil, error)
      default: throw error
      }
    }
  }

  private func dataspace(in scope: String) throws -> Int? {
    if scope == "global" { return nil }
    let prefix = "dataspace:"
    try require(scope.hasPrefix(prefix))
    return try require(Int(scope.dropFirst(prefix.count)))
  }

  public func activity(of accountID: String, after cursor: String?) async throws
    -> Page<ActivityItem>
  {
    struct Row: Decodable {
      let id: String
      let direction: String
      let accountId: String
      let counterpartyAccountId: String?
      let assetDefinitionId: String?
      let amount: TokenAmount?
      let txHash: String?
      let blockHeight: UInt64
      let timestampMs: UInt64?
      let resultOk: Bool?
      let status: String
    }
    struct Answer: Decodable {
      let items: [Row]
      let nextCursor: String?
    }
    let answer: Answer = try await unlessNew(Answer(items: [], nextCursor: nil)) {
      try await read(
        ["v1", "accounts", accountID, "history"], query: [("limit", "25"), ("cursor", cursor)],
        isSigned: true
      )
    }
    let items = try answer.items.map { row in
      try require(row.accountId == accountID)
      return ActivityItem(
        id: row.id, direction: try require(ActivityItem.Direction(rawValue: row.direction)),
        status: status(isSuccess: row.resultOk, text: row.status),
        counterparty: row.counterpartyAccountId, assetID: row.assetDefinitionId,
        amount: row.amount, transactionHash: row.txHash, blockHeight: row.blockHeight,
        date: row.timestampMs.map(Date.init(milliseconds:))
      )
    }
    return Page(items, next: answer.nextCursor)
  }

  /// A row without a result is an operation that has not settled yet.
  private func status(isSuccess: Bool?, text: String) -> ActivityItem.Status {
    switch isSuccess {
    case true?: .confirmed
    case false?: .rejected
    case nil: text == "SUCCESS" ? .confirmed : text == "FAILED" ? .rejected : .pending
    }
  }

  // MARK: Proof

  /// What the ledger says about one transaction. Success needs an applied state,
  /// the transaction itself in that block, and a second look that agrees.
  public func outcome(of hash: String) async throws -> ActionOutcome {
    guard let first = try await pipelineStatus(of: hash) else { return .pending(hash: hash) }
    guard first.resolvedFrom == "state" else { return .pending(hash: hash) }
    if ["Rejected", "Expired"].contains(first.status.kind) {
      return .rejected(hash: hash, reason: await rejectionReason(of: hash) ?? first.status.kind)
    }
    guard first.status.kind == "Applied", let height = first.status.blockHeight, height > 0 else {
      return .pending(hash: hash)
    }

    let transaction: ExplorerTransaction = try await read(
      ["v1", "explorer", "transactions", hash], isSigned: true
    )
    let block = try await self.block(at: height)
    try require(
      HashLiteral.hex(transaction.hash) == hash && transaction.block == height
        && transaction.status == "Committed" && transaction.rejectionReason == nil
        && block.height == height && block.transactionsTotal > 0
        && HashLiteral.hex(block.hash) != nil
    )

    guard let second = try await pipelineStatus(of: hash), second == first,
      try await self.block(at: height) == block
    else { return .pending(hash: hash) }
    return .finalized(hash: hash, height: height)
  }

  private struct PipelineStatus: Decodable, Equatable {
    struct Status: Decodable, Equatable {
      let kind: String
      let blockHeight: UInt64?
    }
    let hash: String
    let scope: String
    let resolvedFrom: String
    let status: Status
  }

  private struct ExplorerTransaction: Decodable {
    struct Reason: Decodable { let message: String? }
    let hash: String
    let block: UInt64
    let status: String
    let rejectionReason: Reason?
  }

  private struct ExplorerBlock: Decodable, Equatable {
    let hash: String
    let height: UInt64
    let createdAt: String
    let prevBlockHash: String?
    let transactionsHash: String?
    let transactionsRejected: UInt64
    let transactionsTotal: UInt64
  }

  private func pipelineStatus(of hash: String) async throws -> PipelineStatus? {
    do {
      let status: PipelineStatus = try await read(
        ["v1", "pipeline", "transactions", "status"], query: [("hash", hash), ("scope", "global")]
      )
      try require(status.hash == hash && status.scope == "global")
      return status
    } catch WalletError.notOffered {
      // A 404 here means that the server does not know the transaction yet.
      return nil
    }
  }

  private func block(at height: UInt64) async throws -> ExplorerBlock {
    try await read(["v1", "explorer", "blocks", String(height)], isSigned: true)
  }

  private func rejectionReason(of hash: String) async -> String? {
    let transaction: ExplorerTransaction? = try? await read(
      ["v1", "explorer", "transactions", hash], isSigned: true
    )
    return transaction?.rejectionReason?.message
  }
}
