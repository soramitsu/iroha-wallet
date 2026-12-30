import Foundation
import Testing
import WalletCore

@testable import WalletTorii

private func amount(_ text: String) -> TokenAmount { TokenAmount(text)! }

struct TransactionTests {
  private let plan = ActionPlan(
    action: .releaseCitizenship(assetID: xor, amount: amount("100")),
    instructions: [["UnregisterCitizen": ["owner": .string(account)]]]
  )
  private let fee: JSONValue = [
    "payer": "authority",
    "value": [
      "charge_limits": [
        [
          "kind": ["kind": "nexus", "value": .null], "asset_definition_id": .string(xor),
          "max_amount": "0.1",
        ]
      ],
      "gas_limit": .null,
    ],
  ]

  private func builder(_ codec: PlainCodec = PlainCodec()) -> TransactionBuilder {
    TransactionBuilder(codec: codec, accountID: account, network: network)
  }

  @Test func bindsTheNetworkTheAccountAndTheFee() throws {
    let draft = try builder().draft(plan, at: Date(milliseconds: 7000))
    let payload = draft.unsigned.payload
    #expect(payload["domain"] == ["kind": "network", "value": .string(network.networkID)])
    #expect(payload["authority"] == .string(account))
    #expect(payload["creation_time_ms"] == 7000)
    #expect(payload["fee_payment"]?["value"]?["charge_limits"] == [])
    let finished = try builder().finished(draft, fee: fee)
    #expect(finished.payload == payload.with("fee_payment", as: fee))
    #expect(finished.instructions == plan.instructions)
    #expect(finished.signingHash == Blake2b.marked(finished.bytes))
  }

  @Test func refusesAnotherSigningHash() throws {
    let codec = PlainCodec { operation, answer in
      operation == "encode_payload"
        ? answer.with("signing_hash_hex", as: .string(String(repeating: "ab", count: 32))) : answer
    }
    #expect(throws: InstructionCodecError.self) { try builder(codec).draft(plan, at: .now) }
  }

  @Test func refusesATransactionThatHoldsSomethingElse() throws {
    let other: JSONValue = [["UnregisterCitizen": ["owner": .string(someone)]]]
    let changes: [(JSONValue) -> JSONValue] = [
      { $0.with("instructions", as: other) },
      { $0.with("payload", "authority", as: .string(someone)) },
      { $0.with("payload", "metadata", "memo", as: "hello") },
      { $0.with("payload", "nonce", as: nil) },
      { $0.with("payload", "extra", as: .null) },
    ]
    for change in changes {
      nonisolated(unsafe) let change = change
      let codec = PlainCodec { $0 == "encode_payload" ? change($1) : $1 }
      #expect(throws: WalletError.contextChanged) { try builder(codec).draft(plan, at: .now) }
    }
    // The bytes say something else than the answer beside them.
    let liar = PlainCodec { $0 == "decode_payload" ? $1.with("instructions", as: other) : $1 }
    let draft = try builder().draft(plan, at: .now)
    #expect(throws: WalletError.contextChanged) { try builder(liar).finished(draft, fee: fee) }
  }

  @Test func reviewsOnlyTransactionsForThisAccountAndNetwork() throws {
    let codec = PlainCodec()
    let bytes = try builder().draft(plan, at: .now).unsigned.bytes
    let review = try codec.review(bytes, accountID: account, network: network).request
    #expect(review.hash == Blake2b.marked(bytes).hexText)
    #expect(review.size == bytes.count)
    #expect(review.instructions == plan.instructions)
    #expect(review.payload["instructions"] == nil)
    #expect(review.payload["authority"] == .string(account))
    #expect(throws: ConnectRefusal.unreadableTransaction) {
      try codec.review(bytes, accountID: someone, network: network)
    }
    let elsewhere = NetworkIdentity(
      networkID: HashLiteral.literal(hex: String(repeating: "cd", count: 32))!, prefix: 369
    )
    #expect(throws: ConnectRefusal.unreadableTransaction) {
      try codec.review(bytes, accountID: account, network: elsewhere)
    }
    let empty = codec
    let hollow = try JSONDecoder().decode(JSONValue.self, from: bytes)
      .with("instructions", as: []).bytes
    #expect(throws: ConnectRefusal.unreadableTransaction) {
      try empty.review(hollow, accountID: account, network: network)
    }
  }
}

struct CivicPlanTests {
  private let server = FakeServer([:])
  private let id = String(repeating: "1f", count: 32)

  private func instruction(_ action: WalletAction) async throws -> JSONValue {
    let plan = try await server.planner().plan(action)
    #expect(plan.instructions.count == 1)
    return plan.instructions[0]
  }

  @Test func writesTransfersAndTheirMemo() async throws {
    let transfer = WalletAction.Transfer(
      assetID: xor, recipient: someone, amount: amount("1.50"), memo: "Rent"
    )
    let plan = try await server.planner().plan(.transfer(transfer))
    #expect(
      plan.instructions == [
        [
          "Transfer": [
            "Asset": [
              "source": .string("\(xor)#\(account)"), "object": "1.5",
              "destination": .string(someone),
            ]
          ]
        ]
      ]
    )
    #expect(plan.metadata == ["memo": "Rent"])
  }

  @Test func writesBallots() async throws {
    let referendum = try #require(
      try await CivicReadTests().server("own_ballot").reader.votes().1.first
    )
    let ballot = Ballot(choice: .nay, amount: amount("41"), blocks: 10)
    let fields: [String: JSONValue] = [
      "referendum_id": .string(referendum.id), "owner": .string(account), "amount": "41",
      "duration_blocks": 10,
    ]
    #expect(
      try await instruction(.castBallot(referendum, ballot))
        == ["CastPlainBallot": .object(fields.merging(["direction": 1]) { $1 })]
    )
    #expect(
      try await instruction(.raiseBallot(referendum, ballot))
        == ["UpdatePlainConviction": .object(fields)]
    )
  }

  @Test func namesNewThingsOnTheDevice() async throws {
    let question = try await server.planner().plan(
      .createReferendum(title: "Café lights, ＡＢ 2?", question: "Keep them?", start: 12, end: 20)
    )
    #expect(question.createdID == "cafe-lights-ab-2-070707070707")
    #expect(
      question.instructions[0]["CreateCitizenReferendumV1"] == [
        "referendum_id": "cafe-lights-ab-2-070707070707", "title": "Café lights, ＡＢ 2?",
        "question": "Keep them?", "details_digest": .null, "start_height": 12, "end_height": 20,
      ]
    )
    let escrow = try await server.planner().plan(.openEscrow(assetID: xor, amount: amount("5")))
    let created = try #require(escrow.createdID)
    #expect(HashLiteral.hex(created) != nil)
    #expect(
      escrow.instructions[0]["OpenAssetEscrow"] == [
        "escrow_id": .string(created), "asset_definition": .string(xor), "amount": "5",
        "evidence_hashes": [],
      ]
    )
  }

  @Test func writesDutiesWithTheirExactCodes() async throws {
    let duty = try #require(
      try await CivicReadTests().server("invited").reader.duties().first
    )
    let attempt = JSONValue.string(duty.attemptID)
    #expect(
      try await instruction(.respondToInvitation(duty, accepts: true)) == [
        "SubmitParliamentLifecycleTransitionV1": [
          "governance_attempt_id": attempt,
          "transition": [
            "transition": "RecordInvitationResponse",
            "payload": [
              "election_attempt_id": .string(try #require(duty.electionAttemptID)),
              "body": "rules-committee", "decision": ["decision": "Accept", "details": .null],
            ],
          ],
        ]
      ]
    )
    // An invitation has no seat, so there is nothing to be absent from.
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server.planner().plan(.recordAbsence(duty))
    }
  }

  @Test func rulesOnTheWholeAmountOnly() async throws {
    let courts = CivicReadTests()
    let docket = try courts.server("docket", "own_resolved_escrow")
    let escrow = try #require(try await docket.reader.courts().docket?.first)
    let evidence = HashLiteral.literal(hex: String(repeating: "ab", count: 32))!
    let ruling = Escrow.Ruling(buyerAmount: amount("60"), sellerAmount: amount("40"))
    #expect(
      try await instruction(.ruleDispute(escrow, ruling, evidence: [evidence])) == [
        "ResolveEscrowDispute": [
          "escrow_id": .string(escrow.id), "buyer_amount": "60", "seller_amount": "40",
          "evidence_hashes": [.string(evidence)],
        ]
      ]
    )
    #expect(
      try await instruction(.updateEscrow(escrow, .release))
        == ["ReleaseAssetEscrow": ["escrow_id": .string(escrow.id)]]
    )
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server.planner().plan(.openDispute(escrow, evidence: ["not a hash"]))
    }
  }

  @Test func asksTheLedgerAgainBeforeTheReview() async throws {
    let server = try CivicReadTests().server("own_ballot", "invited")
    let planner = server.planner()
    let referendum = try #require(try await server.reader.votes().1.first)
    let more = Ballot(choice: .aye, amount: amount("41"), blocks: 10)
    try await planner.checkOffer(.raiseBallot(referendum, more))
    let refused: [WalletAction] = [
      .castBallot(referendum, more),
      .raiseBallot(referendum, Ballot(choice: .nay, amount: amount("41"), blocks: 10)),
      .raiseBallot(referendum, Ballot(choice: .aye, amount: amount("39"), blocks: 10)),
      .createReferendum(title: "Lights", question: "Keep them?", start: 11, end: 20),
      .createReferendum(title: "Lights ", question: "Keep them?", start: 12, end: 20),
    ]
    for action in refused {
      await #expect(throws: WalletError.contextChanged) { try await planner.checkOffer(action) }
    }
    try await planner.checkOffer(
      .createReferendum(title: "Lights", question: "Keep them?", start: 12, end: 20)
    )
    let duty = try #require(try await server.reader.duties().first)
    try await planner.checkOffer(.respondToInvitation(duty, accepts: false))
  }
}

struct StakingPlanTests {
  private static let lane = "/v1/nexus/public-lanes/3"
  private let ownXOR = "\(xor)#\(account)"
  private let request = String(repeating: "1f", count: 32)

  private func validator(commission: Int = 250, status: String = "Active") -> String {
    """
    {"lane_id":3,"total":1,"items":[{"lane_id":3,"validator":"\(someone)","peer_id":"p",\
    "total_stake":"500","self_stake":"100","metadata":{"operator_commission_bps":\(commission)},\
    "activation_height":4,"authority_source":"staking","status":{"type":"\(status)"}}]}
    """
  }

  private var stake: String {
    """
    {"lane_id":3,"total":1,"items":[{"validator":"\(someone)","staker":"\(account)","bonded":"20",\
    "pending_unbonds":[{"request_id":"\(request)","amount":"5","release_at_ms":2000,\
    "liability_release_height":90}]}]}
    """
  }

  private func preparation(
    _ operation: String, _ intent: JSONValue, _ plan: [String: JSONValue],
    precondition: JSONValue = .null
  ) -> JSONValue {
    let common: [String: JSONValue] = [
      "valid_until_height": 110,
      "network_scope": ["scope": "Network", "value": .string(network.networkID)],
      "precondition": ["operation": .string(operation), "value": precondition],
    ]
    return [
      "request": [
        "lane_id": 3, "valid_for_blocks": 10,
        "operation": ["kind": .string(operation), "value": intent],
      ],
      "network_id": .string(network.networkID), "xor_asset_definition_id": .string(xor),
      "observed_height": 100, "assumed_execution_height": 101, "observed_ledger_time_ms": 9000,
      "plan": [
        "kind": operation == "ClaimRewards" ? "Claim" : "Monetary",
        "value": .object(common.merging(plan) { $1 }),
      ],
    ]
  }

  private var bond: JSONValue {
    preparation(
      "Bond", ["validator": .string(someone), "staker": .string(account), "amount": "25"],
      [
        "source_asset": .string(ownXOR), "destination_asset": .string("\(xor)#\(someone)"),
        "amount": "25",
      ],
      precondition: ["peer_id": "p", "activation_height": 4]
    )
  }

  private func planner(
    _ preparation: JSONValue, validators: String? = nil, type: String = "application/x-norito"
  ) -> ActionPlanner {
    FakeServer(replies: [
      "\(Self.lane)/validators": [
        HTTPReply(status: 200, body: Data((validators ?? validator()).utf8))
      ],
      "\(Self.lane)/stake": [HTTPReply(status: 200, body: Data(stake.utf8))],
      "/v1/nexus/staking/prepare": [
        HTTPReply(status: 200, contentType: type, body: preparation.bytes)
      ],
    ]).planner()
  }

  private func shown() async throws -> WalletAction {
    let validator = try #require(try await planner(.null).reader.validators(in: 3).first)
    return .stake(validator: validator, lane: 3, amount: amount("25"))
  }

  @Test func signsThePreparedPlanWithTheTermsShown() async throws {
    let plan = try await planner(bond).plan(shown())
    #expect(plan.lastBlock == 110)
    #expect(
      plan.instructions == [
        [
          "BondPublicLaneStake": [
            "lane_id": 3, "validator": .string(someone), "staker": .string(account),
            "amount": "25", "metadata": ["operator_commission_bps": 250],
            "monetary_plan": try #require(bond["plan"]?["value"]),
          ]
        ]
      ]
    )
  }

  @Test func refusesAPlanForAnythingElse() async throws {
    let action = try await shown()
    let changes: [JSONValue] = [
      bond.with("network_id", as: .string(HashLiteral.literal(hex: request)!)),
      bond.with("plan", "value", "amount", as: "26"),
      bond.with("plan", "value", "source_asset", as: .string("\(xor)#\(someone)")),
      bond.with("plan", "value", "source_asset", as: .string("61CtjvNd9T3THAR65GsMVHr82Bjc#\(account)")),
      bond.with("plan", "value", "destination_asset", as: .string("\(xor)#\(someone)#dataspace:7")),
      bond.with("plan", "value", "valid_until_height", as: 111),
      bond.with("plan", "value", "precondition", "value", "peer_id", as: "other"),
      bond.with("request", "lane_id", as: 4),
      bond.with("assumed_execution_height", as: 102),
      bond.with("plan", "kind", as: "Claim"),
    ]
    for change in changes {
      await #expect(throws: WalletError.unreadableAnswer) { try await planner(change).plan(action) }
    }
    await #expect(throws: WalletError.unreadableAnswer) {
      try await planner(bond, type: "application/json").plan(action)
    }
  }

  @Test func asksAgainWhenTheValidatorChanged() async throws {
    let action = try await shown()
    for changed in [validator(commission: 900), validator(status: "Exiting")] {
      await #expect(throws: WalletError.contextChanged) {
        try await planner(bond, validators: changed).plan(action)
      }
    }
  }

  @Test func claimsWhatTheLedgerPays() async throws {
    let claim = preparation(
      "ClaimRewards", ["recipient": .string(account)],
      [
        "fee_claim": [
          "source_asset": .string("\(xor)#\(someone)"), "destination_asset": .string(ownXOR),
          "amount": "0.75",
        ]
      ]
    )
    let action = WalletAction.claimRewards(lane: 3, amount: amount("0.5"))
    let plan = try await planner(claim).plan(action)
    #expect(plan.action == .claimRewards(lane: 3, amount: amount("0.75")))
    #expect(
      plan.instructions[0]["ClaimPublicLaneRewards"]?["claim_plan"] == claim["plan"]?["value"]
    )
    let empty = claim.with("plan", "value", "fee_claim", "amount", as: "0")
    await #expect(throws: WalletError.unreadableAnswer) { try await planner(empty).plan(action) }
  }

  @Test func withdrawsOnlyAfterTheRelease() async throws {
    let literal = JSONValue.string(HashLiteral.literal(hex: request)!)
    let ready = preparation(
      "FinalizeUnbond",
      ["validator": .string(someone), "staker": .string(account), "request_id": literal],
      [
        "source_asset": .string("\(xor)#\(someone)"), "destination_asset": .string(ownXOR),
        "amount": "5",
        "precondition": ["operation": "Unbond", "value": ["request_id": literal]],
      ]
    )
    let unbond = try #require(
      try await planner(.null).reader.positions(of: account, in: 3).first?.unbonds.first
    )
    let action = WalletAction.finalizeUnbond(validatorID: someone, lane: 3, unbond: unbond)
    let plan = try await planner(ready).plan(action)
    #expect(plan.instructions[0]["FinalizePublicLaneUnbond"]?["request_id"] == literal)
    await #expect(throws: WalletError.notOffered) {
      try await planner(ready.with("observed_ledger_time_ms", as: 1999)).plan(action)
    }
  }
}

struct LeasePlanTests {
  private let query = LeaseQuery(
    repository: "openai/gpt-oss", revision: String(repeating: "0a", count: 20), storage: .warm,
    hours: 24, serviceName: "gpt_oss"
  )
  private let fee = AssetAmount(xor, amount("12.5"))

  private func draft(_ change: (JSONValue) -> JSONValue = { $0 }) -> FakeServer {
    var terms: JSONValue = [
      "repo_id": "openai/gpt-oss", "service_name": "gpt_oss", "apartment_name": .null,
      "resolved_revision": .string(query.revision),
      "storage_class": ["type": "Warm", "value": .null], "lease_term_ms": 86_400_000,
      "lease_asset_definition_id": .string(xor), "base_fee": "12.5",
      "provenance": ["signer": "ed0120AA", "signature": "7B22"],
    ]
    terms = change(terms)
    let instruction: JSONValue = ["JoinSoracloudHfSharedLease": terms]
    let answer: JSONValue = [
      "ok": .bool(true), "authority": .string(account), "signed_by": "ed0120AA",
      "tx_instructions": [
        ["wire_id": "x", "payload_hex": .string(instruction.bytes.hexText)]
      ],
    ]
    return FakeServer([
      "/v1/soracloud/hf/lease/join": [String(decoding: answer.bytes, as: UTF8.self)]
    ])
  }

  @Test func signsTheTermsAndChecksTheDraft() async throws {
    let server = draft()
    let plan = try await server.planner().plan(.joinLease(query, baseFee: fee))
    #expect(plan.instructions.count == 1)
    let body = try #require(server.bodies["/v1/soracloud/hf/lease/join"])
    let sent = try JSONDecoder().decode(JSONValue.self, from: body)
    #expect(sent["payload"]?["revision"] == .string(query.revision))
    #expect(sent["payload"]?["storage_class"] == ["type": "Warm", "value": .null])
    #expect(sent["provenance"] == ["signer": "ed0120AA", "signature": "7B22"])
  }

  @Test func refusesADraftWithOtherTerms() async {
    let changes: [(JSONValue) -> JSONValue] = [
      { $0.with("base_fee", as: "13") },
      { $0.with("lease_term_ms", as: 86_400_001) },
      { $0.with("provenance", "signer", as: "ed0120BB") },
      { $0.with("extra", as: .null) },
    ]
    for change in changes {
      await #expect(throws: WalletError.unreadableAnswer) {
        try await draft(change).planner().plan(.joinLease(query, baseFee: fee))
      }
    }
  }
}
