import Foundation

public struct LedgerClock: Hashable, Sendable {
  public let height: UInt64
  public let time: Date
  public let blockTime: TimeInterval

  public init(height: UInt64, time: Date, blockTime: TimeInterval) {
    self.height = height
    self.time = time
    self.blockTime = blockTime
  }

  /// An estimate: blocks do not arrive on a fixed schedule.
  public func date(of height: UInt64) -> Date {
    time.addingTimeInterval((Double(height) - Double(self.height)) * blockTime)
  }
}

public enum BallotChoice: String, CaseIterable, Sendable {
  case aye = "AYE"
  case nay = "NAY"
  case abstain = "ABSTAIN"
}

public struct Ballot: Hashable, Sendable {
  public let choice: BallotChoice
  public let amount: TokenAmount
  public let blocks: UInt64

  public init(choice: BallotChoice, amount: TokenAmount, blocks: UInt64) {
    self.choice = choice
    self.amount = amount
    self.blocks = blocks
  }
}

/// What the ledger lets this account do now. The wallet never works it out itself.
public struct BallotRules: Hashable, Sendable {
  public enum Action: String, Sendable {
    case cast = "CAST_PLAIN_BALLOT"
    case raise = "UPDATE_PLAIN_CONVICTION"
  }

  public let action: Action?
  public let refusal: String?
  public let minimumAmount: TokenAmount
  public let minimumBlocks: UInt64
  /// Nothing when the ledger sets no limit.
  public let maximumBlocks: UInt64?
  public let assetID: String
  /// How many decimal places a vote may have.
  public let assetScale: Int

  public init(
    action: Action?, refusal: String?, minimumAmount: TokenAmount, minimumBlocks: UInt64,
    maximumBlocks: UInt64? = nil, assetID: String, assetScale: Int = TokenAmount.maximumScale
  ) {
    self.action = action
    self.refusal = refusal
    self.minimumAmount = minimumAmount
    self.minimumBlocks = minimumBlocks
    self.maximumBlocks = maximumBlocks
    self.assetID = assetID
    self.assetScale = assetScale
  }

  public func allows(_ ballot: Ballot) -> Bool {
    ballot.amount >= minimumAmount && ballot.amount.scale <= assetScale
      && ballot.blocks >= minimumBlocks && ballot.blocks <= maximumBlocks ?? .max
  }
}

public struct Tally: Hashable, Sendable {
  public let approve: TokenAmount
  public let reject: TokenAmount
  public let abstain: TokenAmount
  public let ballots: Int

  public init(approve: TokenAmount, reject: TokenAmount, abstain: TokenAmount, ballots: Int) {
    self.approve = approve
    self.reject = reject
    self.abstain = abstain
    self.ballots = ballots
  }
}

public struct Referendum: Hashable, Identifiable, Sendable {
  public enum Status: String, Sendable {
    case proposed = "PROPOSED"
    case open = "OPEN"
    case closed = "CLOSED"
  }

  public let id: String
  public let title: String
  public let question: String
  public let status: Status
  public let startHeight: UInt64
  public let endHeight: UInt64
  public let tally: Tally
  public let isApproved: Bool?
  public let ownBallot: Ballot?
  public let rules: BallotRules?

  public init(
    id: String, title: String, question: String, status: Status, startHeight: UInt64,
    endHeight: UInt64, tally: Tally, isApproved: Bool?, ownBallot: Ballot?, rules: BallotRules?
  ) {
    self.id = id
    self.title = title
    self.question = question
    self.status = status
    self.startHeight = startHeight
    self.endHeight = endHeight
    self.tally = tally
    self.isApproved = isApproved
    self.ownBallot = ownBallot
    self.rules = rules
  }
}

public struct Citizenship: Hashable, Sendable {
  public let isCitizen: Bool
  public let bonded: TokenAmount?
  public let requiredBond: TokenAmount
  public let bondAssetID: String
  public let canLeave: Bool

  public init(
    isCitizen: Bool, bonded: TokenAmount?, requiredBond: TokenAmount, bondAssetID: String,
    canLeave: Bool
  ) {
    self.isCitizen = isCitizen
    self.bonded = bonded
    self.requiredBond = requiredBond
    self.bondAssetID = bondAssetID
    self.canLeave = canLeave
  }
}

/// Something Parliament asks of this account now.
public struct Duty: Hashable, Identifiable, Sendable {
  public enum Kind: String, Sendable {
    case invitation = "RECORD_INVITATION_RESPONSE"
    case absence = "RECORD_ATTEMPT_ABSENCE"
    case finding = "ENDORSE_PUBLIC_FINDING"
    /// Shown but not offered: Iroha keeps secret ballots switched off.
    case secretBallot = "REGISTER_BALLOT_PARTICIPANT"
    case ballotDropout = "RECORD_BALLOT_DROPOUT"
  }

  public let kind: Kind
  public let attemptID: String
  public let proposalKind: String
  public let body: String
  public let electionAttemptID: String?
  public let bodyInstanceID: String?
  public let assignmentID: String?
  public let deadline: UInt64?
  public var id: String { "\(attemptID)/\(body)/\(kind.rawValue)" }

  public init(
    kind: Kind, attemptID: String, proposalKind: String, body: String,
    electionAttemptID: String? = nil, bodyInstanceID: String? = nil, assignmentID: String? = nil,
    deadline: UInt64? = nil
  ) {
    self.kind = kind
    self.attemptID = attemptID
    self.proposalKind = proposalKind
    self.body = body
    self.electionAttemptID = electionAttemptID
    self.bodyInstanceID = bodyInstanceID
    self.assignmentID = assignmentID
    self.deadline = deadline
  }
}

public struct ParliamentOverview: Sendable {
  public let clock: LedgerClock
  public let citizenship: Citizenship
  public let questions: QuestionRules
  public let referenda: [Referendum]
  public let duties: [Duty]

  public init(
    clock: LedgerClock, citizenship: Citizenship, questions: QuestionRules,
    referenda: [Referendum], duties: [Duty]
  ) {
    self.clock = clock
    self.citizenship = citizenship
    self.questions = questions
    self.referenda = referenda
    self.duties = duties
  }
}

public struct Escrow: Hashable, Identifiable, Sendable {
  public enum Status: String, Sendable {
    case open = "OPEN"
    case accepted = "ACCEPTED"
    case paymentSent = "PAYMENT_SENT"
    case disputed = "DISPUTED"
    case released = "RELEASED"
    case cancelled = "CANCELLED"
    case resolved = "RESOLVED"
    case locked = "LOCKED"
    case drawnDown = "DRAWN_DOWN"
    case expired = "EXPIRED"
  }
  public enum Role: String, Sendable {
    case seller = "SELLER"
    case buyer = "BUYER"
  }
  public enum Action: String, CaseIterable, Sendable {
    case accept = "ACCEPT_ASSET_ESCROW"
    case markPaid = "MARK_ESCROW_PAYMENT_SENT"
    case release = "RELEASE_ASSET_ESCROW"
    case cancel = "CANCEL_ASSET_ESCROW"
    case dispute = "OPEN_ESCROW_DISPUTE"
    case rule = "RESOLVE_ESCROW_DISPUTE"
  }
  public struct Ruling: Hashable, Sendable {
    public let buyerAmount: TokenAmount
    public let sellerAmount: TokenAmount

    public init(buyerAmount: TokenAmount, sellerAmount: TokenAmount) {
      self.buyerAmount = buyerAmount
      self.sellerAmount = sellerAmount
    }
  }

  public let id: String
  public let status: Status
  public let seller: String
  public let buyer: String?
  public let assetID: String
  public let amount: TokenAmount
  public let createdAt: Date
  public let role: Role?
  /// What the ledger lets this account do with the case now.
  public let actions: [Action]
  public let evidence: [String]
  public let ruling: Ruling?

  public init(
    id: String, status: Status, seller: String, buyer: String?, assetID: String,
    amount: TokenAmount, createdAt: Date, role: Role?, actions: [Action], evidence: [String] = [],
    ruling: Ruling? = nil
  ) {
    self.id = id
    self.status = status
    self.seller = seller
    self.buyer = buyer
    self.assetID = assetID
    self.amount = amount
    self.createdAt = createdAt
    self.role = role
    self.actions = actions
    self.evidence = evidence
    self.ruling = ruling
  }
}

public struct CourtOverview: Sendable {
  public let escrows: [Escrow]
  /// Nothing unless this account may decide cases.
  public let docket: [Escrow]?

  public init(escrows: [Escrow], docket: [Escrow]?) {
    self.escrows = escrows
    self.docket = docket
  }
}
