import Foundation

/// The two networks this release may write to.
public enum WalletNetwork: String, CaseIterable, Codable, Identifiable, Sendable {
  case taira
  case minamoto

  public var id: String { rawValue }
  public var name: String { self == .taira ? "TAIRA Testnet" : "MINAMOTO Mainnet" }
  public var shortName: String { self == .taira ? "TAIRA" : "MINAMOTO" }
  /// Shown to people. Signatures bind to the NetworkId instead.
  public var chainID: String {
    self == .taira
      ? "fc56984b-2be7-431d-840e-21514d1883f0" : "00000000-0000-0000-0000-000000000000"
  }
  public var prefix: UInt16 { self == .taira ? 369 : 753 }
  public var server: URL { URL(string: "https://\(rawValue).sora.org")! }
  public var explorer: URL { URL(string: "https://\(rawValue)-explorer.sora.org")! }
}

public struct WalletConnection: Hashable, Codable, Sendable {
  public let network: WalletNetwork
  public let server: URL

  public init(network: WalletNetwork, server: URL? = nil) {
    self.network = network
    self.server = server ?? network.server
  }

  /// Only the exact official address of a network can take a write.
  public var isOfficial: Bool { server.absoluteString == network.server.absoluteString }

  /// The origin of a typed address. Refuses anything but plain HTTPS.
  public static func server(from text: String) -> URL? {
    guard var parts = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
      parts.scheme?.lowercased() == "https", let host = parts.host, !host.isEmpty,
      parts.user == nil, parts.password == nil, parts.query == nil, parts.fragment == nil,
      parts.path.isEmpty || parts.path == "/"
    else { return nil }
    parts.scheme = "https"
    parts.host = host.lowercased()
    parts.path = ""
    if parts.port == 443 { parts.port = nil }
    return parts.url
  }
}

/// The exact network a signature is bound to: the hash of its first block.
public struct NetworkIdentity: Hashable, Codable, Sendable {
  public let networkID: String
  public let prefix: UInt16

  public init(networkID: String, prefix: UInt16) {
    self.networkID = networkID
    self.prefix = prefix
  }
}

/// An Iroha hash written as `hash:<64 hex>#<checksum>`.
public enum HashLiteral {
  /// The lowercase hex of an exact literal, with its marker bit and checksum checked.
  public static func hex(_ literal: String) -> String? {
    let bytes = Array(literal.utf8)
    guard bytes.count == 74, literal.hasPrefix("hash:"), bytes[69] == UInt8(ascii: "#") else {
      return nil
    }
    let body = String(decoding: bytes[5..<69], as: UTF8.self)
    let isUpperHex = body.utf8.allSatisfy { (48...57).contains($0) || (65...70).contains($0) }
    guard isUpperHex, let last = body.last?.hexDigitValue, last & 1 == 1,
      String(decoding: bytes[70...], as: UTF8.self) == checksum(body)
    else { return nil }
    return body.lowercased()
  }

  public static func literal(hex: String) -> String? {
    let body = hex.uppercased()
    let literal = "hash:\(body)#\(checksum(body))"
    return self.hex(literal) == nil ? nil : literal
  }

  /// CRC-16/CCITT-FALSE over `hash:<body>`.
  private static func checksum(_ body: String) -> String {
    var crc: UInt16 = 0xFFFF
    for byte in "hash:\(body)".utf8 {
      crc ^= UInt16(byte) << 8
      for _ in 0..<8 { crc = crc & 0x8000 == 0 ? crc << 1 : (crc << 1) ^ 0x1021 }
    }
    let text = String(crc, radix: 16, uppercase: true)
    return String(repeating: "0", count: 4 - text.count) + text
  }
}

/// What a server said about itself, and what follows from it.
public struct EndpointReport: Equatable, Sendable {
  public enum Status: String, Sendable {
    case matched, mismatched, blocked, conflicting, unverified, unreachable
    /// The server was reached, but no secure connection to it could be made.
    case notSecured
  }
  /// How far the wallet got with the server.
  public enum Contact: Sendable { case answered, silent, notSecured }
  public enum Access: Sendable { case readWrite, readOnly, offline }

  /// An archived deployment. It can only deny a write, never allow one.
  private static let blockedGenesis =
    "cc62233ac63ec4131207a35c28b84d5fb22f0c954bd7b2d0f2edc50541117121"

  public let connection: WalletConnection
  public let contact: Contact
  /// The identity this wallet has pinned for the server.
  public let expected: NetworkIdentity?
  public let observed: NetworkIdentity?
  /// The hash of the first block, which is the network's identity.
  public let genesisNetworkID: String?
  /// Nothing when the server's list of operations could not be read.
  public let operations: Set<String>?
  public let checkedAt: Date

  public init(
    connection: WalletConnection, contact: Contact, expected: NetworkIdentity?,
    observed: NetworkIdentity?, genesisNetworkID: String?, operations: Set<String>?,
    checkedAt: Date = .now
  ) {
    self.connection = connection
    self.contact = contact
    self.expected = expected
    self.observed = observed
    self.genesisNetworkID = genesisNetworkID
    self.operations = operations
    self.checkedAt = checkedAt
  }

  public func expecting(_ identity: NetworkIdentity?) -> EndpointReport {
    EndpointReport(
      connection: connection, contact: contact, expected: identity, observed: observed,
      genesisNetworkID: genesisNetworkID, operations: operations, checkedAt: checkedAt
    )
  }

  private var isBlocked: Bool {
    genesisNetworkID.flatMap(HashLiteral.hex) == Self.blockedGenesis
  }

  /// An identity that both sources agree on and that suits the chosen network.
  public var provenIdentity: NetworkIdentity? {
    guard let observed, !isBlocked, genesisNetworkID == observed.networkID,
      observed.prefix == connection.network.prefix
    else { return nil }
    return observed
  }

  public var status: Status {
    switch contact {
    case .silent: return .unreachable
    case .notSecured: return .notSecured
    case .answered: break
    }
    if isBlocked { return .blocked }
    guard let observed else { return .unverified }
    if let genesisNetworkID, genesisNetworkID != observed.networkID { return .conflicting }
    if observed.prefix != connection.network.prefix { return .mismatched }
    if let expected, expected != observed { return .mismatched }
    return expected == nil || genesisNetworkID == nil ? .unverified : .matched
  }

  public var access: Access {
    switch status {
    case .matched where connection.isOfficial: .readWrite
    case .unreachable, .notSecured: .offline
    default: .readOnly
    }
  }

  public func supports(_ group: OperationGroup) -> Bool {
    guard let operations else { return false }
    return group.required.isSubset(of: operations)
  }
}

/// The server operations each kind of write needs before anything is signed.
public enum OperationGroup: String, CaseIterable, Sendable {
  case transfers, kaigi, governance, courts, staking, subscriptions, soracloud, connect

  private static let finalized: Set<String> = [
    "POST /v1/fees/quote", "POST /v1/pipeline/transactions",
    "GET /v1/pipeline/transactions/status", "GET /v1/explorer/transactions/{}",
    "GET /v1/explorer/blocks/{}",
  ]

  public var required: Set<String> {
    let own: Set<String> =
      switch self {
      case .transfers: []
      case .kaigi: ["GET /v1/kaigi/calls/{}", "GET /v1/kaigi/calls/{}/signals"]
      case .governance:
        [
          "GET /v1/gov/capabilities", "GET /v1/gov/citizenship/release",
          "GET /v1/gov/parliament/attempts", "GET /v1/gov/referenda",
        ]
      case .courts:
        ["GET /v1/gov/court/disputes", "GET /v1/gov/escrows", "GET /v1/gov/escrows/{}"]
      case .staking:
        [
          "GET /v1/nexus/public-lanes/{}/validators", "GET /v1/nexus/public-lanes/{}/stake",
          "POST /v1/nexus/staking/prepare",
        ]
      case .subscriptions:
        [
          "GET /v1/subscriptions/plans", "GET /v1/subscriptions/{}", "POST /v1/subscriptions",
          "POST /v1/subscriptions/{}/pause", "POST /v1/subscriptions/{}/resume",
          "POST /v1/subscriptions/{}/cancel", "POST /v1/subscriptions/{}/keep",
          "POST /v1/subscriptions/{}/charge-now",
        ]
      case .soracloud:
        ["POST /v1/soracloud/hf/lease/join", "GET /v1/soracloud/hf/lease/status"]
      case .connect: ["POST /v1/connect/session"]
      }
    // A connected app sends its transactions itself.
    return self == .connect ? own : own.union(Self.finalized)
  }

  /// `GET /v1/x/{any}` and `GET /v1/x/{name}` are the same operation.
  static func normalize(_ operation: String) -> String {
    operation.replacing(/\{[^}]+\}/, with: "{}")
  }
}
