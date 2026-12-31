import Foundation
import WalletDesign

public struct WalletContext: Hashable, Sendable {
  public let wallet: SavedWallet
  public let accountID: String
  public let connection: WalletConnection
  /// The network a signature binds to. Nothing until the server was checked.
  public let identity: NetworkIdentity?

  public init(
    wallet: SavedWallet, accountID: String, connection: WalletConnection,
    identity: NetworkIdentity?
  ) {
    self.wallet = wallet
    self.accountID = accountID
    self.connection = connection
    self.identity = identity
  }
}

public enum WalletError: Error, Equatable, Sendable {
  case offline
  /// The server was reached, but no secure connection to it could be made.
  case notSecured
  case unreadableAnswer
  /// The ledger does not hold this account until its first funds arrive.
  case accountNotOnLedger
  case permissionRequired
  case notOffered
  case notFound
  case notInThisApp
  case server(status: Int, code: String?)
  case writesBlocked(EndpointReport.Status)
  case invalidAccountID
  /// A payment code that is damaged or was never one.
  case unreadableCode
  /// A payment code that was made for another network than this one.
  case codeNotFor(WalletNetwork)
  case aliasNotFound
  case insufficientFunds
  case reviewExpired
  case contextChanged
  case walletAlreadySaved
  case vault(VaultProblem)

  /// What a refused request means, by status and code only, never by its text.
  public static func refusal(status: Int, code: String?) -> WalletError {
    switch (status, code) {
    // Account and explorer reads answer 401, governance and court reads 403.
    case (401, "canonical_account_not_registered"), (403, "canonical_account_not_registered"):
      .accountNotOnLedger
    case (403, "court_permission_required"): .permissionRequired
    case (404, _), (501, _): .notOffered
    default: .server(status: status, code: code)
    }
  }
}

public enum AssetID {
  public static let xor = Kamon.xorAssetDefinitionID
  /// The ledger keeps XOR to this many decimal places.
  public static let xorScale = 9

  public static func label(_ id: String) -> String { id == xor ? "XOR" : compact(id) }

  /// For the tight space beside an amount.
  public static func ticker(_ id: String) -> String {
    id == xor ? "XOR" : id.count <= 9 ? id : "\(id.prefix(4))…\(id.suffix(4))"
  }

  /// The first and last eight characters, as in the desktop wallet.
  public static func compact(_ id: String) -> String {
    id.count <= 19 ? id : "\(id.prefix(8))…\(id.suffix(8))"
  }
}

public struct Holding: Hashable, Identifiable, Sendable {
  public let assetID: String
  /// Nothing for the whole network, or the dataspace this balance is bound to.
  public let dataspace: Int?
  public let quantity: TokenAmount
  public var id: String { "\(assetID)#\(dataspace.map(String.init) ?? "global")" }

  public init(assetID: String, dataspace: Int? = nil, quantity: TokenAmount) {
    self.assetID = assetID
    self.dataspace = dataspace
    self.quantity = quantity
  }
}

public struct ActivityItem: Hashable, Identifiable, Sendable {
  public enum Direction: String, Sendable { case incoming, outgoing, own = "self" }
  public enum Status: String, Sendable { case confirmed, pending, rejected }

  public let id: String
  public let direction: Direction
  public let status: Status
  public let counterparty: String?
  public let assetID: String?
  public let amount: TokenAmount?
  public let transactionHash: String?
  public let blockHeight: UInt64?
  public let date: Date?

  public init(
    id: String, direction: Direction, status: Status, counterparty: String?, assetID: String?,
    amount: TokenAmount?, transactionHash: String?, blockHeight: UInt64?, date: Date?
  ) {
    self.id = id
    self.direction = direction
    self.status = status
    self.counterparty = counterparty
    self.assetID = assetID
    self.amount = amount
    self.transactionHash = transactionHash
    self.blockHeight = blockHeight
    self.date = date
  }
}

public struct Page<Item: Sendable>: Sendable {
  public let items: [Item]
  public let next: String?

  public init(_ items: [Item], next: String? = nil) {
    self.items = items
    self.next = next
  }
}
