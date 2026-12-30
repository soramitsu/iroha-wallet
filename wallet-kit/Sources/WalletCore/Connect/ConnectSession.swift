import Foundation

public enum ConnectProblem: Error, Equatable, Sendable {
  case invalidLink
  /// The app runs on another network or server than this wallet.
  case otherNetwork
  /// The connection to the app is gone.
  case lost
  /// The app or the relay did not keep to the protocol, so the wallet hung up.
  case broken
  case expired
}

/// `iroha://connect?…`, as a code or a link from the app that wants to connect.
public struct ConnectLink: Hashable, Sendable {
  public let text: String
  public let node: String
  public let networkID: String
  public let sessionID: String

  public init(_ text: String) throws {
    var text = text.trimmingCharacters(in: .whitespacesAndNewlines)
    if text.hasPrefix("irohaconnect:") { text = "iroha:" + text.dropFirst(13) }
    let names: Set = ["sid", "network_id", "app_pk", "nonce", "node", "v", "role", "token", "relay"]
    guard text.utf8.count <= 4096, let parts = URLComponents(string: text),
      parts.scheme == "iroha", parts.host == "connect", parts.path.isEmpty, parts.user == nil,
      parts.password == nil, parts.port == nil, parts.fragment == nil, let items = parts.queryItems,
      items.count == names.count, Set(items.map(\.name)) == names
    else { throw ConnectProblem.invalidLink }
    let fields = Dictionary(items.map { ($0.name, $0.value ?? "") }) { first, _ in first }
    guard fields["v"] == "1", fields["role"] == "wallet", let node = fields["node"],
      let networkID = fields["network_id"], let sessionID = fields["sid"]
    else { throw ConnectProblem.invalidLink }
    self.text = text
    self.node = node
    self.networkID = networkID
    self.sessionID = sessionID
  }

  /// Only an app on the wallet's own server and network can pair with it.
  public func matches(_ context: WalletContext) -> Bool {
    let server = context.connection.server.absoluteString
    return networkID == context.identity?.networkID
      && node == (server.hasSuffix("/") ? String(server.dropLast()) : server)
  }
}

/// What an app says about itself and asks to be allowed to do. Nothing here is proven.
public struct ConnectOffer: Hashable, Sendable {
  public let appName: String?
  public let link: ConnectLink
  public let accountID: String
  public let canRequestTransactions: Bool
  /// The only kinds of message that the app may ask to have signed.
  public let messageDomains: [String]
  public let expiresAt: Date

  public init(
    appName: String?, link: ConnectLink, accountID: String, canRequestTransactions: Bool,
    messageDomains: [String], expiresAt: Date
  ) {
    self.appName = appName
    self.link = link
    self.accountID = accountID
    self.canRequestTransactions = canRequestTransactions
    self.messageDomains = messageDomains
    self.expiresAt = expiresAt
  }
}

public struct ConnectRequest: Hashable, Identifiable, Sendable {
  /// Read back from the exact bytes that a signature would cover.
  public struct Transaction: Hashable, Sendable {
    public let hash: String
    public let size: Int
    public let payload: JSONValue
    public let instructions: [JSONValue]

    public init(hash: String, size: Int, payload: JSONValue, instructions: [JSONValue]) {
      self.hash = hash
      self.size = size
      self.payload = payload
      self.instructions = instructions
    }
  }

  public struct Message: Hashable, Sendable {
    public let domain: String
    public let bytes: Data
    /// The account's registered key for messages. It never signs a transaction.
    public let signingKey: String

    public init(domain: String, bytes: Data, signingKey: String) {
      self.domain = domain
      self.bytes = bytes
      self.signingKey = signingKey
    }
  }

  public enum Content: Hashable, Sendable {
    case transaction(Transaction)
    case message(Message)
  }

  public let id: UUID
  public let content: Content
  public let expiresAt: Date

  public init(id: UUID = UUID(), content: Content, expiresAt: Date) {
    self.id = id
    self.content = content
    self.expiresAt = expiresAt
  }
}

/// Why the wallet said no without asking the person. The app gets the code.
public enum ConnectRefusal: String, Error, Sendable {
  case busy = "REQUEST_IN_FLIGHT"
  case notAllowed = "PERMISSION_DENIED"
  case unreadableTransaction = "INVALID_TRANSACTION"
  case unsupportedDomain = "UNSUPPORTED_DOMAIN_TAG"
  case noSigningKey = "SIGNING_KEY_REQUIRED"
  case otherSigningKey = "SIGNING_KEY_MISMATCH"
  case signingKeyUnavailable = "SIGNING_KEY_UNAVAILABLE"
  case signingKeyChanged = "SIGNING_KEY_CHANGED"
  case failed = "SIGNING_FAILED"
}

public enum ConnectEvent: Equatable, Sendable {
  case request(ConnectRequest)
  case refused(ConnectRefusal)
  case closed
}

public enum ConnectAnswer: Equatable, Sendable {
  case signed, declined, expired
  case refused(ConnectRefusal)
}

/// One pairing with an app, over the relay of the wallet's own server.
public protocol ConnectSession: Sendable {
  var offer: ConnectOffer { get }
  /// Signs the pairing. The app learns the account ID only from this.
  func approve() async throws
  /// Waits for the app. Call it again after each event, also while a request is open.
  func next() async throws -> ConnectEvent
  /// Each request is answered once, and signed only if nothing about it changed.
  func answer(_ request: ConnectRequest.ID, approves: Bool) async throws -> ConnectAnswer
  func close() async
}
