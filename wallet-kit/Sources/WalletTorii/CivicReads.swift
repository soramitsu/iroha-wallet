import Foundation
import WalletCore

/// Signed Parliament and court reads. They say what this account may do now, so
/// nothing here works out eligibility on its own.
private struct ClockWire: Decodable {
  let currentHeight: NumberText
  let currentBlockTimestampMs: NumberText
  let targetBlockTimeMs: NumberText

  var clock: LedgerClock {
    LedgerClock(
      height: currentHeight.value, time: Date(milliseconds: currentBlockTimestampMs.value),
      blockTime: Double(targetBlockTimeMs.value) / 1000
    )
  }
}

private struct ReferendumWire: Decodable {
  struct Proposal: Decodable {
    let title: String
    let question: String
  }
  struct Policy: Decodable {
    let assetDefinitionId: String
    let assetScale: Int
    let convictionStepBlocks: NumberText
    let maxConviction: NumberText
  }
  struct Votes: Decodable {
    let approve: TokenAmount
    let reject: TokenAmount
    let abstain: TokenAmount
    let ballots: NumberText
  }
  struct Decision: Decodable { let approved: Bool }
  struct OwnBallot: Decodable {
    let direction: String
    let amount: TokenAmount
    let durationBlocks: NumberText
  }
  struct Offer: Decodable {
    let action: String?
    let refusal: String?
    let minimumAmount: TokenAmount
    let minimumDurationBlocks: NumberText
  }

  let referendumId: String
  let origin: String
  let mode: String
  let status: String
  let startHeight: NumberText
  let endHeight: NumberText
  let proposal: Proposal?
  let policy: Policy?
  let tally: Votes
  let decision: Decision?
  let ownBallot: OwnBallot?
  let ballot: Offer?

  func referendum() throws -> Referendum {
    let own = try ownBallot.map { ballot in
      Ballot(
        choice: try require(BallotChoice(rawValue: ballot.direction)), amount: ballot.amount,
        blocks: ballot.durationBlocks.value
      )
    }
    return Referendum(
      id: referendumId, title: proposal?.title ?? referendumId, question: proposal?.question ?? "",
      status: try require(Referendum.Status(rawValue: status)), startHeight: startHeight.value,
      endHeight: endHeight.value,
      tally: Tally(
        approve: tally.approve, reject: tally.reject, abstain: tally.abstain,
        ballots: Int(clamping: tally.ballots.value)
      ),
      isApproved: decision?.approved, ownBallot: own, rules: try rules(own)
    )
  }

  private func rules(_ own: Ballot?) throws -> BallotRules? {
    guard mode == "PLAIN", let ballot, let policy else { return nil }
    try require((ballot.action == nil) != (ballot.refusal == nil))
    return BallotRules(
      action: try ballot.action.map { try require(BallotRules.Action(rawValue: $0)) },
      refusal: ballot.refusal, minimumAmount: ballot.minimumAmount,
      minimumBlocks: ballot.minimumDurationBlocks.value,
      maximumBlocks: origin == "CITIZEN" ? longestLock(policy, own) : nil,
      assetID: policy.assetDefinitionId, assetScale: policy.assetScale
    )
  }

  /// The longest lock that the ledger accepts. It is fixed when voting opens.
  private func longestLock(_ policy: Policy, _ own: Ballot?) -> UInt64 {
    let step = policy.convictionStepBlocks.value
    let steps = policy.maxConviction.value > 0 ? policy.maxConviction.value - 1 : 0
    let (longest, isTooLarge) = steps.multipliedReportingOverflow(by: step)
    let window = endHeight.value > startHeight.value ? endHeight.value - startHeight.value : 0
    return max(step, isTooLarge ? .max : longest, window, own?.blocks ?? 0)
  }
}

private struct CreationWire: Decodable {
  let available: Bool
  let refusal: String?
  let earliestStartHeight: NumberText
  let latestStartHeight: NumberText
  let minimumWindowBlocks: NumberText
  let maximumWindowBlocks: NumberText
  let titleMaxBytes: Int
  let questionMaxBytes: Int

  func rules() throws -> QuestionRules {
    try require(available == (refusal == nil))
    return QuestionRules(
      refusal: try refusal.map { try require(QuestionRules.Refusal(rawValue: $0)) },
      earliestStart: earliestStartHeight.value, latestStart: latestStartHeight.value,
      minimumBlocks: minimumWindowBlocks.value, maximumBlocks: maximumWindowBlocks.value,
      titleBytes: titleMaxBytes, questionBytes: questionMaxBytes
    )
  }
}

private struct EscrowWire: Decodable {
  struct Resolution: Decodable {
    let buyerAmount: TokenAmount
    let sellerAmount: TokenAmount
  }
  let escrowId: String
  let kind: String
  let status: String
  let seller: String
  let buyer: String?
  let assetDefinitionId: String
  let amount: TokenAmount
  let evidenceHashes: [String]
  let createdAtMs: NumberText
  let resolution: Resolution?
  let callerRole: String?
  let actions: [String]

  func escrow() throws -> Escrow {
    try require(HashLiteral.hex(escrowId) != nil)
    return Escrow(
      id: escrowId, status: try require(Escrow.Status(rawValue: status)), seller: seller,
      buyer: buyer, assetID: assetDefinitionId, amount: amount,
      createdAt: Date(milliseconds: createdAtMs.value),
      role: try callerRole.map { try require(Escrow.Role(rawValue: $0)) },
      // Other kinds of escrow belong to other programs, so they are only shown.
      actions: kind == "MARKETPLACE"
        ? try actions.map { try require(Escrow.Action(rawValue: $0)) } : [],
      evidence: evidenceHashes,
      ruling: resolution.map { .init(buyerAmount: $0.buyerAmount, sellerAmount: $0.sellerAmount) }
    )
  }
}

extension ToriiReader {
  public func parliament() async throws -> ParliamentOverview {
    async let citizenship = citizenship()
    async let votes = votes()
    async let duties = duties()
    let (clock, status) = try await citizenship
    let (questions, referenda) = try await votes
    return try await ParliamentOverview(
      clock: clock, citizenship: status, questions: questions, referenda: referenda, duties: duties
    )
  }

  /// Every referendum, and what this account may ask itself.
  func votes() async throws -> (QuestionRules, [Referendum]) {
    struct Answer: Decodable {
      let creation: CreationWire
      let referenda: [ReferendumWire]
      let nextCursor: String?
    }
    var questions: QuestionRules?
    let rows: [ReferendumWire] = try await readAll { cursor in
      let answer: Answer = try await readCivic(["referenda"], cursor: cursor)
      questions = try answer.creation.rules()
      return (answer.referenda, answer.nextCursor)
    }
    return (try require(questions), try rows.map { try $0.referendum() })
  }

  public func courts() async throws -> CourtOverview {
    async let escrows = escrows()
    async let docket = docket()
    return try await CourtOverview(escrows: escrows, docket: docket)
  }

  public func escrow(_ id: String) async throws -> Escrow {
    struct Answer: Decodable { let escrow: EscrowWire }
    let hex = try require(HashLiteral.hex(id))
    do {
      let answer: Answer = try await readCivic(["escrows", hex])
      try require(answer.escrow.escrowId == id)
      return try answer.escrow.escrow()
    } catch WalletError.notOffered {
      throw WalletError.notFound
    }
  }

  // MARK: Steps

  private func readCivic<Answer: Decodable>(
    _ path: [String], cursor: String? = nil, query: [(String, String?)] = []
  ) async throws -> Answer {
    let version: CivicVersion<Answer> = try await read(
      ["v1", "gov"] + path, query: query + [("cursor", cursor)], isSigned: true
    )
    return version.answer
  }

  private struct CivicVersion<Answer: Decodable>: Decodable {
    let answer: Answer

    init(from decoder: any Decoder) throws {
      let container = try decoder.container(keyedBy: AnyKey.self)
      guard try container.decode(Int.self, forKey: AnyKey(stringValue: "version")) == 1 else {
        throw WalletError.unreadableAnswer
      }
      answer = try Answer(from: decoder)
    }
  }

  func citizenship() async throws -> (LedgerClock, Citizenship) {
    struct Release: Decodable {
      let clock: ClockWire
      let isCitizen: Bool
      let bondedAmount: TokenAmount?
      let releasable: Bool
    }
    struct Policy: Decodable {
      let citizenshipAssetId: String
      let citizenshipBondAmount: TokenAmount
    }
    async let release: Release = readCivic(["citizenship", "release"])
    async let policy: Policy = readCivic(["capabilities"])
    let (status, rules) = try await (release, policy)
    return (
      status.clock.clock,
      Citizenship(
        isCitizen: status.isCitizen, bonded: status.bondedAmount,
        requiredBond: rules.citizenshipBondAmount, bondAssetID: rules.citizenshipAssetId,
        canLeave: status.releasable
      )
    )
  }

  func duties() async throws -> [Duty] {
    struct Attempt: Decodable {
      struct Offer: Decodable {
        let kind: String
        let body: String
        let electionAttemptId: String?
        let bodyInstanceId: String?
        let assignmentId: String?
        let deadlineHeight: NumberText?
      }
      let governanceAttemptId: String
      let proposalKind: String
      let actions: [Offer]
    }
    struct Answer: Decodable {
      let attempts: [Attempt]
      let nextCursor: String?
    }
    let attempts: [Attempt] = try await readAll { cursor in
      let answer: Answer = try await readCivic(["parliament", "attempts"], cursor: cursor)
      return (answer.attempts, answer.nextCursor)
    }
    return try attempts.flatMap { attempt in
      try attempt.actions.map { offer in
        Duty(
          kind: try require(Duty.Kind(rawValue: offer.kind)),
          attemptID: attempt.governanceAttemptId, proposalKind: attempt.proposalKind,
          body: offer.body, electionAttemptID: offer.electionAttemptId,
          bodyInstanceID: offer.bodyInstanceId, assignmentID: offer.assignmentId,
          deadline: offer.deadlineHeight?.value
        )
      }
    }
  }

  private func escrows() async throws -> [Escrow] {
    struct Answer: Decodable {
      let escrows: [EscrowWire]
      let nextCursor: String?
    }
    let rows: [EscrowWire] = try await readAll { cursor in
      let answer: Answer = try await readCivic(["escrows"], cursor: cursor)
      return (answer.escrows, answer.nextCursor)
    }
    return try rows.map { try $0.escrow() }
  }

  /// Nothing for everyone who may not decide cases.
  private func docket() async throws -> [Escrow]? {
    struct Answer: Decodable {
      let disputes: [EscrowWire]
      let nextCursor: String?
    }
    do {
      let rows: [EscrowWire] = try await readAll { cursor in
        let answer: Answer = try await readCivic(
          ["court", "disputes"], cursor: cursor, query: [("status", "DISPUTED")]
        )
        return (answer.disputes, answer.nextCursor)
      }
      return try rows.map { try $0.escrow() }
    } catch WalletError.permissionRequired {
      return nil
    }
  }
}
