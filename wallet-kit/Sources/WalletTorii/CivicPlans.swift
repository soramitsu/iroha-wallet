import Foundation
import WalletCore

/// Parliament and Courts. Each action is one instruction in a transaction of its own.
extension ActionPlanner {
  func civicPlan(_ action: WalletAction) throws -> ActionPlan {
    var createdID: String?
    let instruction: JSONValue
    switch action {
    case .bondCitizenship(_, let amount, _):
      instruction = ["RegisterCitizen": ["owner": owner, "amount": .string(amount.literal)]]
    case .releaseCitizenship:
      instruction = ["UnregisterCitizen": ["owner": owner]]
    case .createReferendum(let title, let question, let start, let end):
      let id = referendumID(title)
      createdID = id
      instruction = [
        "CreateCitizenReferendumV1": [
          "referendum_id": .string(id), "title": .string(title), "question": .string(question),
          "details_digest": .null, "start_height": .number(start), "end_height": .number(end),
        ]
      ]
    case .castBallot(let referendum, let ballot):
      instruction = [
        "CastPlainBallot": vote(ballot, on: referendum, ["direction": .number(ballot.choice.code)])
      ]
    case .raiseBallot(let referendum, let ballot):
      instruction = ["UpdatePlainConviction": vote(ballot, on: referendum)]
    case .respondToInvitation(let duty, let accepts):
      instruction = try transition(
        duty, "RecordInvitationResponse",
        [
          "election_attempt_id": identifier(duty.electionAttemptID), "body": .string(duty.body),
          "decision": ["decision": accepts ? "Accept" : "Decline", "details": .null],
        ]
      )
    case .recordAbsence(let duty):
      instruction = try transition(
        duty, "RecordAttemptAbsence",
        [
          "body_instance_id": identifier(duty.bodyInstanceID),
          "assignment_id": identifier(duty.assignmentID),
        ]
      )
    case .endorseFinding(let duty, let resultRoot):
      _ = try identifier(resultRoot)
      let root = try require(Data(hexText: resultRoot))
      instruction = try transition(
        duty, "EndorsePublicFinding",
        [
          "body_instance_id": identifier(duty.bodyInstanceID),
          "result_root": .array(root.map { .number(UInt64($0)) }),
        ]
      )
    case .openEscrow(let assetID, let amount):
      let id = try newHash()
      createdID = id
      instruction = [
        "OpenAssetEscrow": [
          "escrow_id": .string(id), "asset_definition": .string(assetID),
          "amount": .string(amount.literal), "evidence_hashes": [],
        ]
      ]
    default: instruction = try casePlan(action)
    }
    return ActionPlan(action: action, instructions: [instruction], createdID: createdID)
  }

  private func casePlan(_ action: WalletAction) throws -> JSONValue {
    switch action {
    case .updateEscrow(let escrow, let change):
      [try require(change.instruction): ["escrow_id": .string(escrow.id)]]
    case .openDispute(let escrow, let evidence):
      [
        "OpenEscrowDispute": [
          "escrow_id": .string(escrow.id), "evidence_hashes": try hashes(evidence),
        ]
      ]
    case .ruleDispute(let escrow, let ruling, let evidence):
      [
        "ResolveEscrowDispute": [
          "escrow_id": .string(escrow.id), "buyer_amount": .string(ruling.buyerAmount.literal),
          "seller_amount": .string(ruling.sellerAmount.literal),
          "evidence_hashes": try hashes(evidence),
        ]
      ]
    default: throw WalletError.notInThisApp
    }
  }

  // MARK: Offers

  func isOffered(_ action: WalletAction) async throws -> Bool {
    switch action {
    case .bondCitizenship(let assetID, let amount, let current):
      let now = try await reader.citizenship().1
      return (now.bonded ?? .zero) == current && now.bondAssetID == assetID
        && now.requiredBond == amount
    case .releaseCitizenship:
      return try await reader.citizenship().1.canLeave
    case .createReferendum(let title, let question, let start, let end):
      let rules = try await reader.votes().0
      return rules.allows(start: start, end: end) && rules.titleProblem(title) == nil
        && rules.questionProblem(question) == nil && QuestionRules.cleaned(title) == title
        && QuestionRules.cleaned(question) == question
    case .castBallot(let shown, let ballot):
      let now = try await offer(of: .cast, ballot, on: shown)
      return now != nil && now?.ownBallot == nil
    case .raiseBallot(let shown, let ballot):
      // Another choice would be punished, so the choice must still be the same one.
      let own = try await offer(of: .raise, ballot, on: shown)?.ownBallot
      return own != nil && own == shown.ownBallot && own?.choice == ballot.choice
    case .respondToInvitation(let duty, _), .recordAbsence(let duty), .endorseFinding(let duty, _):
      return try await reader.duties().contains {
        $0.kind == duty.kind && $0.attemptID == duty.attemptID && $0.body == duty.body
          && $0.electionAttemptID == duty.electionAttemptID
          && $0.bodyInstanceID == duty.bodyInstanceID && $0.assignmentID == duty.assignmentID
      }
    case .updateEscrow(let shown, let change):
      return try await isOffered(change, on: shown)
    case .openDispute(let shown, _):
      return try await isOffered(.dispute, on: shown)
    case .ruleDispute(let shown, let ruling, _):
      return try await isOffered(.rule, on: shown)
        && ruling.buyerAmount + ruling.sellerAmount == shown.amount
    case .changeSubscription(let shown, _):
      return try await isUnchanged(shown)
    case .joinCall(let answer):
      return try await isJoinable(answer.meeting)
    case .endCall(let id):
      return try await isOwnCall(id)
    default: return true
    }
  }

  private func offer(
    of action: BallotRules.Action, _ ballot: Ballot, on shown: Referendum
  ) async throws -> Referendum? {
    try await reader.votes().1.first {
      $0.id == shown.id && $0.rules?.action == action && $0.rules?.assetID == shown.rules?.assetID
        && $0.rules?.allows(ballot) == true
    }
  }

  private func isOffered(_ action: Escrow.Action, on shown: Escrow) async throws -> Bool {
    let now = try await reader.escrow(shown.id)
    return now.actions.contains(action) && now.assetID == shown.assetID && now.amount == shown.amount
  }

  // MARK: Values

  var owner: JSONValue { .string(accountID) }

  private func vote(
    _ ballot: Ballot, on referendum: Referendum, _ more: [String: JSONValue] = [:]
  ) -> JSONValue {
    let fields: [String: JSONValue] = [
      "referendum_id": .string(referendum.id), "owner": owner,
      "amount": .string(ballot.amount.literal), "duration_blocks": .number(ballot.blocks),
    ]
    return .object(fields.merging(more) { $1 })
  }

  private func transition(_ duty: Duty, _ name: String, _ payload: JSONValue) throws -> JSONValue {
    [
      "SubmitParliamentLifecycleTransitionV1": [
        "governance_attempt_id": try identifier(duty.attemptID),
        "transition": ["transition": .string(name), "payload": payload],
      ]
    ]
  }

  /// 32 bytes in lowercase hex, and not all zero.
  private func identifier(_ text: String?) throws -> JSONValue {
    let text = try require(text)
    let bytes = try require(Data(hexText: text))
    try require(bytes.count == 32 && bytes.hexText == text && bytes.contains { $0 != 0 })
    return .string(text)
  }

  private func hashes(_ literals: [String]) throws -> JSONValue {
    try require(literals.count <= 64 && literals.allSatisfy { HashLiteral.hex($0) != nil })
    return .array(literals.map(JSONValue.string))
  }

  private func newHash() throws -> String {
    var bytes = random(32)
    bytes[bytes.endIndex - 1] |= 1
    return try require(HashLiteral.literal(hex: bytes.hexText))
  }

  private func referendumID(_ title: String) -> String {
    let words = title.decomposedStringWithCompatibilityMapping.lowercased().unicodeScalars
      .split { !(("a"..."z").contains($0) || ("0"..."9").contains($0)) }
    var slug = String(words.map(String.init).joined(separator: "-").prefix(48))
    while slug.hasSuffix("-") { slug.removeLast() }
    return "\(slug.isEmpty ? "referendum" : slug)-\(random(6).hexText)"
  }
}

extension BallotChoice {
  fileprivate var code: UInt64 {
    switch self {
    case .aye: 0
    case .nay: 1
    case .abstain: 2
    }
  }
}

extension Escrow.Action {
  /// Nothing for the actions that carry more than the escrow's code.
  fileprivate var instruction: String? {
    switch self {
    case .accept: "AcceptAssetEscrow"
    case .markPaid: "MarkEscrowPaymentSent"
    case .release: "ReleaseAssetEscrow"
    case .cancel: "CancelAssetEscrow"
    case .dispute, .rule: nil
    }
  }
}
