import Foundation

public struct NetworkOverview: Sendable {
  public struct Counts: Sendable {
    public let accounts: Int
    public let assets: Int
    public let domains: Int
    public let peers: Int
    public let accepted: Int
    public let rejected: Int

    public init(
      accounts: Int, assets: Int, domains: Int, peers: Int, accepted: Int, rejected: Int
    ) {
      self.accounts = accounts
      self.assets = assets
      self.domains = domains
      self.peers = peers
      self.accepted = accepted
      self.rejected = rejected
    }
  }

  public struct Lane: Identifiable, Hashable, Sendable {
    public let id: Int
    public let name: String
    public let isPublic: Bool

    public init(id: Int, name: String, isPublic: Bool) {
      self.id = id
      self.name = name
      self.isPublic = isPublic
    }
  }

  public let height: UInt64?
  public let finalizedHeight: UInt64?
  public let blockTime: TimeInterval?
  /// Nil, like the block heights, when the ledger kept its figures from this account.
  public let counts: Counts?
  public let xorHolders: Int?
  public let xorSupply: TokenAmount?
  public let lanes: [Lane]
  /// Why there are no counts.
  public let refusal: WalletError?

  public init(
    height: UInt64?, finalizedHeight: UInt64?, blockTime: TimeInterval?, counts: Counts?,
    xorHolders: Int?, xorSupply: TokenAmount?, lanes: [Lane], refusal: WalletError? = nil
  ) {
    self.lanes = lanes
    self.refusal = refusal
    self.height = height
    self.finalizedHeight = finalizedHeight
    self.blockTime = blockTime
    self.counts = counts
    self.xorHolders = xorHolders
    self.xorSupply = xorSupply
  }
}

public struct LeaseQuery: Hashable, Sendable {
  public enum Storage: String, CaseIterable, Sendable { case hot, warm, cold }

  public var repository: String
  public var revision: String
  public var storage: Storage
  public var hours: Int
  /// What this wallet calls the service. Only joining needs it.
  public var serviceName: String
  /// Shares the service between its agents. It may stay empty.
  public var apartmentName: String

  public init(
    repository: String = "", revision: String = "", storage: Storage = .hot, hours: Int = 24,
    serviceName: String = "", apartmentName: String = ""
  ) {
    self.repository = repository
    self.revision = revision
    self.storage = storage
    self.hours = hours
    self.serviceName = serviceName
    self.apartmentName = apartmentName
  }

  /// A Hugging Face `owner/name` and a full lowercase commit ID.
  public var isComplete: Bool {
    repository.wholeMatch(of: /[A-Za-z0-9._-]+\/[A-Za-z0-9._-]+/) != nil
      && revision.wholeMatch(of: /[0-9a-f]{40}/) != nil && hours > 0
  }

  public var hasNames: Bool {
    let isName = { (text: String) in text.wholeMatch(of: /[A-Za-z0-9_-]{1,64}/) != nil }
    return isName(serviceName) && (apartmentName.isEmpty || isName(apartmentName))
  }

  public var termMilliseconds: UInt64 { UInt64(hours) * 3_600_000 }
}

public struct LeasePool: Hashable, Sendable {
  public enum Status: String, Sendable {
    case active = "Active"
    case draining = "Draining"
    case expired = "Expired"
    case retired = "Retired"
  }

  public let id: String
  public let status: Status
  public let members: Int
  public let baseFee: AssetAmount
  public let endsAt: Date
  public let isMember: Bool

  public init(
    id: String, status: Status, members: Int, baseFee: AssetAmount, endsAt: Date, isMember: Bool
  ) {
    self.id = id
    self.status = status
    self.members = members
    self.baseFee = baseFee
    self.endsAt = endsAt
    self.isMember = isMember
  }
}

public struct VPNOverview: Sendable {
  public struct Receipt: Hashable, Identifiable, Sendable {
    public let id: String
    public let connectedAt: Date
    public let duration: TimeInterval
    public let bytesIn: Int64
    public let bytesOut: Int64

    public init(
      id: String, connectedAt: Date, duration: TimeInterval, bytesIn: Int64, bytesOut: Int64
    ) {
      self.id = id
      self.connectedAt = connectedAt
      self.duration = duration
      self.bytesIn = bytesIn
      self.bytesOut = bytesOut
    }
  }

  public let isAvailable: Bool
  public let relay: String
  public let exitClasses: [String]
  public let lease: TimeInterval
  public let dnsServers: [String]
  /// Nil when the ledger did not show them to this account.
  public let receipts: [Receipt]?

  public init(
    isAvailable: Bool, relay: String, exitClasses: [String], lease: TimeInterval,
    dnsServers: [String], receipts: [Receipt]?
  ) {
    self.isAvailable = isAvailable
    self.relay = relay
    self.exitClasses = exitClasses
    self.lease = lease
    self.dnsServers = dnsServers
    self.receipts = receipts
  }
}

public struct BridgeOverview: Sendable {
  public struct Route: Hashable, Identifiable, Sendable {
    public let id: String
    public let source: String
    public let destination: String

    public init(id: String, source: String, destination: String) {
      self.id = id
      self.source = source
      self.destination = destination
    }
  }

  public struct Message: Hashable, Identifiable, Sendable {
    public let id: String
    public let height: UInt64

    public init(id: String, height: UInt64) {
      self.id = id
      self.height = height
    }
  }

  public let routes: [Route]
  public let messages: [Message]

  public init(routes: [Route], messages: [Message]) {
    self.routes = routes
    self.messages = messages
  }
}
