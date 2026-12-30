import Foundation

public struct Validator: Hashable, Identifiable, Sendable {
  public enum Status: String, Sendable {
    case active, pendingActivation, awaitingReadiness, exiting, exited, slashed
  }

  public let id: String
  public let peerID: String
  public let status: Status
  public let totalStake: TokenAmount
  public let selfStake: TokenAmount
  public let commissionBasisPoints: Int?
  /// The block it starts or started with. Nothing until the ledger has set one.
  public let activationHeight: UInt64?
  /// False for one that the network's founders run, or that limits who may stake.
  public let isOpen: Bool

  public init(
    id: String, peerID: String, status: Status, totalStake: TokenAmount, selfStake: TokenAmount,
    commissionBasisPoints: Int?, activationHeight: UInt64?, isOpen: Bool
  ) {
    self.id = id
    self.peerID = peerID
    self.status = status
    self.totalStake = totalStake
    self.selfStake = selfStake
    self.commissionBasisPoints = commissionBasisPoints
    self.activationHeight = activationHeight
    self.isOpen = isOpen
  }

  /// Whether this account can add stake to it now.
  public func accepts(stakeOf accountID: String) -> Bool {
    let isRunning = status == .active || status == .pendingActivation
    return isRunning && activationHeight != nil
      && (id == accountID || isOpen && commissionBasisPoints != nil)
  }
}

public struct StakePosition: Hashable, Identifiable, Sendable {
  public struct Unbond: Hashable, Identifiable, Sendable {
    public let id: String
    public let amount: TokenAmount
    public let releasesAt: Date
    /// Until this block the stake still answers for its validator.
    public let releasesAtBlock: UInt64

    public init(id: String, amount: TokenAmount, releasesAt: Date, releasesAtBlock: UInt64) {
      self.id = id
      self.amount = amount
      self.releasesAt = releasesAt
      self.releasesAtBlock = releasesAtBlock
    }
  }

  public let validatorID: String
  public let bonded: TokenAmount
  public let unbonds: [Unbond]
  public var id: String { validatorID }

  public init(validatorID: String, bonded: TokenAmount, unbonds: [Unbond]) {
    self.validatorID = validatorID
    self.bonded = bonded
    self.unbonds = unbonds
  }
}

public struct StakingOverview: Sendable {
  public let lane: Int
  public let validators: [Validator]
  public let positions: [StakePosition]
  public let rewards: TokenAmount

  public init(
    lane: Int, validators: [Validator], positions: [StakePosition], rewards: TokenAmount
  ) {
    self.lane = lane
    self.validators = validators
    self.positions = positions
    self.rewards = rewards
  }

  public var totalBonded: TokenAmount { positions.reduce(.zero) { $0 + $1.bonded } }
}
