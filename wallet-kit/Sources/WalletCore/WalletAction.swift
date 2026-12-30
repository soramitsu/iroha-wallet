import Foundation

/// Everything the wallet can ask the ledger to do. Each action is one signed
/// transaction with its own review.
public enum WalletAction: Hashable, Sendable {
  public struct Transfer: Hashable, Sendable {
    public static let maximumMemo = 256

    public let assetID: String
    public let recipient: String
    public let amount: TokenAmount
    public let memo: String?

    public init(assetID: String, recipient: String, amount: TokenAmount, memo: String?) {
      self.assetID = assetID
      self.recipient = recipient
      self.amount = amount
      self.memo = memo
    }
  }

  public enum SubscriptionChange: String, Hashable, Sendable {
    case pause, resume, cancelAfterPeriod, keep, chargeNow
  }

  case transfer(Transfer)
  case stake(validator: Validator, lane: Int, amount: TokenAmount)
  case claimRewards(lane: Int, amount: TokenAmount)
  case finalizeUnbond(validatorID: String, lane: Int, unbond: StakePosition.Unbond)
  case bondCitizenship(assetID: String, amount: TokenAmount, current: TokenAmount)
  case releaseCitizenship(assetID: String, amount: TokenAmount)
  case createReferendum(title: String, question: String, start: UInt64, end: UInt64)
  case castBallot(Referendum, Ballot)
  /// A ballot can only grow. Another choice would be punished by the ledger.
  case raiseBallot(Referendum, Ballot)
  case respondToInvitation(Duty, accepts: Bool)
  case recordAbsence(Duty)
  case endorseFinding(Duty, resultRoot: String)
  case openEscrow(assetID: String, amount: TokenAmount)
  case updateEscrow(Escrow, Escrow.Action)
  case openDispute(Escrow, evidence: [String])
  case ruleDispute(Escrow, Escrow.Ruling, evidence: [String])
  case subscribe(SubscriptionPlan)
  case changeSubscription(Subscription, SubscriptionChange)
  case joinLease(LeaseQuery, baseFee: AssetAmount)
  case createCall(KaigiRoom)
  case joinCall(KaigiAnswer)
  case endCall(String)

  public enum Kind: String, CaseIterable, Sendable {
    case transfer, stake, claimRewards, finalizeUnbond, bondCitizenship, releaseCitizenship
    case createReferendum, castBallot, raiseBallot, respondToInvitation, recordAbsence
    case endorseFinding, openEscrow, updateEscrow, openDispute, ruleDispute, subscribe
    case changeSubscription, joinLease, createCall, joinCall, endCall

    public var operations: OperationGroup {
      switch self {
      case .transfer: .transfers
      case .stake, .claimRewards, .finalizeUnbond: .staking
      case .openEscrow, .updateEscrow, .openDispute, .ruleDispute: .courts
      case .subscribe, .changeSubscription: .subscriptions
      case .joinLease: .soracloud
      case .createCall, .joinCall, .endCall: .kaigi
      default: .governance
      }
    }
  }

  public var kind: Kind {
    switch self {
    case .transfer: .transfer
    case .stake: .stake
    case .claimRewards: .claimRewards
    case .finalizeUnbond: .finalizeUnbond
    case .bondCitizenship: .bondCitizenship
    case .releaseCitizenship: .releaseCitizenship
    case .createReferendum: .createReferendum
    case .castBallot: .castBallot
    case .raiseBallot: .raiseBallot
    case .respondToInvitation: .respondToInvitation
    case .recordAbsence: .recordAbsence
    case .endorseFinding: .endorseFinding
    case .openEscrow: .openEscrow
    case .updateEscrow: .updateEscrow
    case .openDispute: .openDispute
    case .ruleDispute: .ruleDispute
    case .subscribe: .subscribe
    case .changeSubscription: .changeSubscription
    case .joinLease: .joinLease
    case .createCall: .createCall
    case .joinCall: .joinCall
    case .endCall: .endCall
    }
  }

  /// What leaves the available balance, before fees.
  public var debit: AssetAmount? {
    switch self {
    case .transfer(let transfer): AssetAmount(transfer.assetID, transfer.amount)
    case .stake(_, _, let amount): AssetAmount(AssetID.xor, amount)
    case .bondCitizenship(let assetID, let amount, let current):
      amount.subtracting(current).map { AssetAmount(assetID, $0) }
    case .castBallot(let referendum, let ballot):
      referendum.rules.map { AssetAmount($0.assetID, ballot.amount) }
    case .raiseBallot(let referendum, let ballot):
      referendum.rules.flatMap { rules in
        ballot.amount.subtracting(referendum.ownBallot?.amount ?? .zero)
          .map { AssetAmount(rules.assetID, $0) }
      }
    case .openEscrow(let assetID, let amount): AssetAmount(assetID, amount)
    case .joinLease(_, let baseFee): baseFee
    default: nil
    }
  }
}

public struct AssetAmount: Hashable, Sendable {
  public let assetID: String
  public let amount: TokenAmount

  public init(_ assetID: String, _ amount: TokenAmount) {
    self.assetID = assetID
    self.amount = amount
  }
}

public struct ActionReview: Hashable, Identifiable, Sendable {
  public struct Fee: Hashable, Sendable {
    public enum Kind: String, Sendable { case network, execution }
    public let kind: Kind
    public let maximum: AssetAmount

    public init(kind: Kind, maximum: AssetAmount) {
      self.kind = kind
      self.maximum = maximum
    }
  }

  public static let lifetime: TimeInterval = 120

  public let id: UUID
  public let action: WalletAction
  /// The code of the vote, sale or subscription that this creates.
  public let createdID: String?
  public let accountID: String
  public let network: NetworkIdentity
  public let fees: [Fee]
  public let expiresAt: Date

  public init(
    id: UUID = UUID(), action: WalletAction, createdID: String? = nil, accountID: String,
    network: NetworkIdentity, fees: [Fee], expiresAt: Date
  ) {
    self.id = id
    self.action = action
    self.createdID = createdID
    self.accountID = accountID
    self.network = network
    self.fees = fees
    self.expiresAt = expiresAt
  }

  /// The most that can leave this wallet, for each asset.
  public var maximumDebits: [AssetAmount] {
    var totals: [AssetAmount] = []
    for amount in [action.debit].compactMap(\.self) + fees.map(\.maximum) {
      if let index = totals.firstIndex(where: { $0.assetID == amount.assetID }) {
        totals[index] = AssetAmount(amount.assetID, totals[index].amount + amount.amount)
      } else {
        totals.append(amount)
      }
    }
    return totals
  }
}

public enum ActionOutcome: Equatable, Sendable {
  /// The only outcome that is a success: the block holds this exact transaction.
  case finalized(hash: String, height: UInt64)
  case rejected(hash: String?, reason: String)
  /// Sent, or perhaps sent. It must not be signed again.
  case pending(hash: String)
  /// The fee changed after the review, so nothing was signed.
  case reviewChanged(ActionReview)
}

public enum ActionAvailability: Equatable, Sendable {
  case available
  case checkingNetwork
  case writesBlocked(EndpointReport.Status)
  case notOffered
  case notInThisApp
}
