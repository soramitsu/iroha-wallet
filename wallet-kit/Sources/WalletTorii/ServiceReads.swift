import Foundation
import WalletCore

extension ToriiReader {
  public func network() async throws -> NetworkOverview {
    struct Duration: Decodable { let ms: Double }
    struct Metrics: Decodable {
      let peers: Int
      let domains: Int
      let accounts: Int
      let assets: Int
      let transactionsAccepted: Int
      let transactionsRejected: Int
      let block: UInt64
      let finalizedBlock: UInt64?
      let avgBlockTime: Duration?
    }
    struct Snapshot: Decodable {
      let holdersTotal: Int
      let totalSupply: TokenAmount
    }
    async let metrics: (Metrics?, WalletError?) = unlessKept {
      try await read(["v1", "explorer", "metrics"], isSigned: true)
    }
    // The network's own figures still help when XOR's cannot be read.
    async let snapshot: Snapshot? = try? read(
      ["v1", "explorer", "asset-definitions", AssetID.xor, "snapshot"], isSigned: true
    )
    async let lanes = lanes()
    let ((network, refusal), xor) = try await (metrics, snapshot)
    return try await NetworkOverview(
      height: network?.block, finalizedHeight: network?.finalizedBlock,
      blockTime: network?.avgBlockTime.map { $0.ms / 1000 },
      counts: network.map {
        .init(
          accounts: $0.accounts, assets: $0.assets, domains: $0.domains, peers: $0.peers,
          accepted: $0.transactionsAccepted, rejected: $0.transactionsRejected
        )
      },
      xorHolders: xor?.holdersTotal, xorSupply: xor?.totalSupply,
      lanes: lanes.map { .init(id: $0.id, name: $0.alias, isPublic: $0.isPublic) },
      refusal: refusal
    )
  }

  public func lease(_ query: LeaseQuery, of accountID: String) async throws -> LeasePool? {
    struct Source: Decodable {
      let repoId: String
      let resolvedRevision: String
    }
    struct Pool: Decodable {
      let poolId: String
      let storageClass: String
      let leaseTermMs: UInt64
      let leaseAssetDefinitionId: String
      let baseFee: TokenAmount
      let windowExpiresAtMs: UInt64
      let activeMemberCount: Int
      let status: Tagged<StatusTag>
    }
    struct Member: Decodable {
      let accountId: String
      let poolId: String
      let status: Tagged<StatusTag>
    }
    struct Answer: Decodable {
      let source: Source
      let pool: Pool?
      let member: Member?
    }
    guard query.isComplete else { return nil }
    let term = UInt64(query.hours) * 3_600_000
    let answer: Answer
    do {
      answer = try await read(
        ["v1", "soracloud", "hf", "lease", "status"],
        query: [
          ("repo_id", query.repository), ("revision", query.revision),
          ("storage_class", query.storage.rawValue), ("lease_term_ms", String(term)),
          ("account_id", accountID),
        ],
        isSigned: true
      )
    } catch WalletError.notOffered {
      return nil
    }
    try require(
      answer.source.repoId == query.repository && answer.source.resolvedRevision == query.revision
    )
    guard let pool = answer.pool else { return nil }
    try require(pool.storageClass == query.storage.rawValue && pool.leaseTermMs == term)
    if let member = answer.member {
      try require(member.accountId == accountID && member.poolId == pool.poolId)
    }
    return LeasePool(
      id: pool.poolId, status: try require(LeasePool.Status(rawValue: pool.status.name)),
      members: pool.activeMemberCount,
      baseFee: AssetAmount(pool.leaseAssetDefinitionId, pool.baseFee),
      endsAt: Date(milliseconds: pool.windowExpiresAtMs),
      isMember: answer.member?.status.name == "Active"
    )
  }

  /// Bridge metadata as the server tells it. It proves nothing about a transfer.
  public func bridge(on identity: NetworkIdentity) async throws -> BridgeOverview {
    struct Capabilities: Decodable { let networkId: String }
    struct Route: Decodable {
      let network: Tagged<NetworkTag>
      let routeId: String
    }
    struct Message: Decodable {
      struct Record: Decodable {
        let network: Tagged<NetworkTag>
        let height: UInt64
      }
      struct Detail: Decodable {
        let messageId: String
        let record: Record
      }
      let direction: String
      let detail: Detail
    }
    struct Recent: Decodable { let messages: [Message] }
    let capabilities: Capabilities = try await read(["v1", "sccp", "capabilities"])
    guard capabilities.networkId.lowercased() == HashLiteral.hex(identity.networkID) else {
      throw WalletError.unreadableAnswer
    }
    async let registry: [Route] = read(["v1", "sccp", "registry"])
    async let recent: Recent = read(
      ["v1", "sccp", "messages", "recent"], query: [("direction", "outbound"), ("limit", "50")]
    )
    let (routes, messages) = try await (registry, recent.messages)
    try require(messages.allSatisfy { $0.direction == "outbound" })
    return BridgeOverview(
      routes: routes.map {
        .init(id: $0.routeId, source: "SORA Nexus", destination: Self.chainName($0.network.name))
      },
      messages: messages.map {
        .init(id: $0.detail.messageId.lowercased(), height: $0.detail.record.height)
      }
    )
  }

  static func chainName(_ network: String) -> String {
    switch network {
    case "ethereum_mainnet": "Ethereum"
    case "bsc_mainnet": "BNB Smart Chain"
    case "ton_mainnet": "TON"
    case "ton_testnet": "TON Testnet"
    case "ton_testnet_kusd": "TON Testnet (KUSD)"
    default: network
    }
  }

  /// The record's own bytes. The wallet neither reads nor believes them.
  public func offlineRecord(_ query: OfflineRecordQuery) async throws -> Data {
    let type = "application/x-norito"
    let reply = try await get(
      try require(query.path), isSigned: true, accepting: type,
      maximumBytes: query.kind.maximumBytes
    )
    try require(reply.contentType.lowercased().trimmingCharacters(in: .whitespaces) == type)
    try require(!reply.body.isEmpty)
    return reply.body
  }

  public func vpn(of accountID: String) async throws -> VPNOverview {
    struct Profile: Decodable {
      let available: Bool
      let supportedExitClasses: [String]
      let relayEndpoint: String
      let leaseSecs: Double
      let dnsServers: [String]
    }
    struct Receipt: Decodable {
      let sessionId: String
      let accountId: String
      let connectedAtMs: UInt64
      let durationMs: UInt64
      let bytesIn: Int64
      let bytesOut: Int64
    }
    struct Receipts: Decodable { let items: [Receipt] }
    async let profile: Profile = read(["v1", "vpn", "profile"])
    async let receipts: Receipts? = unlessRefused {
      try await unlessNew(Receipts(items: [])) {
        try await read(["v1", "vpn", "receipts"], isSigned: true)
      }
    }
    let (offer, history) = try await (profile, receipts?.items)
    try require((history ?? []).allSatisfy { $0.accountId == accountID })
    return VPNOverview(
      isAvailable: offer.available, relay: offer.relayEndpoint,
      exitClasses: offer.supportedExitClasses, lease: offer.leaseSecs,
      dnsServers: offer.dnsServers,
      receipts: history?.map {
        .init(
          id: $0.sessionId, connectedAt: Date(milliseconds: $0.connectedAtMs),
          duration: Double($0.durationMs) / 1000, bytesIn: $0.bytesIn, bytesOut: $0.bytesOut
        )
      }
    )
  }
}
