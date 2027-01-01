import Foundation
import WalletCore

extension ToriiReader {
  public func staking(of accountID: String) async throws -> StakingOverview {
    let lane = try await publicLane()
    async let validators = validators(in: lane)
    async let positions = positions(of: accountID, in: lane)
    async let rewards = rewards(of: accountID, in: lane)
    return try await StakingOverview(
      lane: lane, validators: validators, positions: positions, rewards: rewards
    )
  }

  struct Lane: Decodable {
    let id: Int
    let alias: String
    let dataspaceId: UInt64
    let visibility: String

    var isPublic: Bool { visibility == "public" }
  }

  /// The lanes of the network, which anyone may read.
  func lanes() async throws -> [Lane] {
    struct Lifecycle: Decodable {
      let version: Int
      let lanes: [Lane]
    }
    let lifecycle: Lifecycle = try await read(["v1", "nexus", "lifecycle"])
    try require(
      lifecycle.version == 1
        && lifecycle.lanes.allSatisfy { ["public", "restricted"].contains($0.visibility) }
    )
    return lifecycle.lanes
  }

  /// The first public lane of the first dataspace, as in the desktop wallet.
  private func publicLane() async throws -> Int {
    let lane = try await lanes().filter(\.isPublic)
      .min { ($0.dataspaceId, $0.id) < ($1.dataspaceId, $1.id) }
    guard let lane else { throw WalletError.notOffered }
    return lane.id
  }

  private struct LaneAnswer<Item: Decodable>: Decodable {
    let laneId: Int
    let total: Int
    let items: [Item]
  }

  private func readLane<Item: Decodable>(
    _ lane: Int, _ path: [String], query: [(String, String?)] = []
  ) async throws -> [Item] {
    let answer: LaneAnswer<Item> = try await read(
      ["v1", "nexus", "public-lanes", String(lane)] + path, query: query
    )
    try require(answer.laneId == lane && answer.total == answer.items.count)
    return answer.items
  }

  func validators(in lane: Int) async throws -> [Validator] {
    struct Row: Decodable {
      let validator: String
      let peerId: String
      let totalStake: TokenAmount
      let selfStake: TokenAmount
      let status: Tagged<TypeTag>
      let activationHeight: UInt64?
      let authoritySource: String
      let metadata: [String: JSONValue]
    }
    let rows: [Row] = try await readLane(lane, ["validators"])
    return try rows.map { row in
      try require(["staking", "manifest"].contains(row.authoritySource))
      return Validator(
        id: row.validator, peerID: row.peerId, status: try status(row.status.name),
        totalStake: row.totalStake, selfStake: row.selfStake,
        commissionBasisPoints: row.metadata["operator_commission_bps"]?.number.flatMap {
          $0 <= 10_000 ? Int($0) : nil
        },
        activationHeight: row.activationHeight,
        isOpen: row.authoritySource == "staking"
          && row.metadata["delegation_limit_xor_minor"] == nil
      )
    }
  }

  private func status(_ name: String) throws -> Validator.Status {
    let name = name.prefix(1).lowercased() + name.dropFirst()
    return try require(Validator.Status(rawValue: name))
  }

  func positions(of accountID: String, in lane: Int) async throws -> [StakePosition] {
    struct Row: Decodable {
      struct Unbond: Decodable {
        let requestId: String
        let amount: TokenAmount
        let releaseAtMs: UInt64
        let liabilityReleaseHeight: UInt64
      }
      let validator: String
      let staker: String
      let bonded: TokenAmount
      let pendingUnbonds: [Unbond]
    }
    let rows: [Row] = try await readLane(lane, ["stake"])
    return rows.filter { $0.staker == accountID }.map { row in
      StakePosition(
        validatorID: row.validator, bonded: row.bonded,
        unbonds: row.pendingUnbonds.map {
          .init(
            id: $0.requestId, amount: $0.amount, releasesAt: Date(milliseconds: $0.releaseAtMs),
            releasesAtBlock: $0.liabilityReleaseHeight
          )
        }
      )
    }
  }

  private func rewards(of accountID: String, in lane: Int) async throws -> TokenAmount {
    struct Row: Decodable {
      let account: String
      let claimable: Bool
      let amount: TokenAmount
    }
    let rows: [Row] = try await readLane(
      lane, ["rewards", "pending"], query: [("account", accountID)]
    )
    try require(rows.allSatisfy { $0.account == accountID })
    return rows.filter(\.claimable).reduce(.zero) { $0 + $1.amount }
  }
}
