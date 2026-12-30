import Foundation
import Testing
import WalletCodec
import WalletCore
import WalletTorii

/// Files that Iroha and the desktop wallet are tested with too.
enum Shared {
  static func file(_ path: String) throws -> Data {
    let root = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../..")
    return try Data(contentsOf: root.appending(path: path))
  }

  static func json(_ path: String) throws -> JSONValue {
    try JSONDecoder().decode(JSONValue.self, from: file(path))
  }
}

/// Answers each path with one recorded answer.
struct Recorded: EndpointTransport {
  let answers: [String: JSONValue]

  func send(_ request: URLRequest, maximumBytes: Int) async throws -> HTTPReply {
    let path = request.url?.path(percentEncoded: false) ?? ""
    guard let answer = answers[path] else { return HTTPReply(status: 404, body: Data("{}".utf8)) }
    return HTTPReply(status: 200, body: try JSONEncoder().encode(answer))
  }

  func planner(
    _ accountID: String, signer: @escaping ActionPlanner.Signer = { _ in throw WalletError.notInThisApp },
    random: @escaping @Sendable (Int) -> Data = Data.random,
    now: Date = Date(milliseconds: 1_800_000_001_000)
  ) -> ActionPlanner {
    ActionPlanner(
      reader: ToriiReader(server: WalletNetwork.taira.server, transport: self) { _ in [:] },
      codec: IrohaCodec(), accountID: accountID,
      network: NetworkIdentity(networkID: "", prefix: 369), signer: signer,
      random: random, now: { now }
    )
  }
}

/// Iroha's own encoder against bytes that Iroha, Torii and the desktop wallet made.
struct CodecTests {
  private let codec = IrohaCodec()

  @Test func signsTheLeaseTermsOfTheDesktop() throws {
    let joins = try #require(try Shared.json("design/provenance-vectors.json")["lease_joins"]?.array)
    #expect(joins.count >= 2)
    for join in joins {
      let terms = try codec.leaseTerms(#require(join["payload"]))
      #expect(join["payload_hex"] == .string(terms.hexText))
    }
  }

  @Test func acceptsTheLeaseDraftThatToriiMade() async throws {
    let draft = try #require(try Shared.json("js/tests/fixtures/torii-drafts/drafts.json")["soracloud_join"])
    let signer = try #require(draft["signer"]?.string)
    let signature = try #require(draft["signature"]?.string.flatMap { Data(hexText: $0.lowercased()) })
    let account = try #require(
      try Shared.json("design/account-vectors.json").array?.first?["taira"]?.string
    )
    let torii = Recorded(answers: [
      "/v1/soracloud/hf/lease/join": [
        "ok": .bool(true), "authority": .string(account), "signed_by": .string(signer),
        "tx_instructions": try #require(draft["tx_instructions"]),
      ]
    ])
    var query = LeaseQuery(
      repository: "openai/gpt-oss", revision: "0123456789abcdef0123456789abcdef01234567",
      storage: .warm, hours: 168, serviceName: "gpt_oss_inference"
    )
    let fee = AssetAmount(
      "61CtjvNd9T3THAR65GsMVHr82Bjc", try #require(TokenAmount(canonical: "12.5"))
    )
    let planner = torii.planner(account) { _ in (signer, signature) }
    let plan = try await planner.plan(.joinLease(query, baseFee: fee))
    #expect(plan.instructions.count == 1)
    query.serviceName = "other"
    await #expect(throws: WalletError.unreadableAnswer) {
      try await planner.plan(.joinLease(query, baseFee: fee))
    }
  }

  @Test(arguments: [
    ("pause", WalletAction.SubscriptionChange.pause, "pause"), ("resume", .resume, "resume"),
    ("cancel_period_end", .cancelAfterPeriod, "cancel"), ("keep", .keep, "keep"),
    ("charge_now", .chargeNow, "charge-now"),
  ])
  func acceptsTheSubscriptionDraftsThatToriiMade(
    _ name: String, _ change: WalletAction.SubscriptionChange, _ route: String
  ) async throws {
    let recorded = try #require(try Shared.json("js/tests/fixtures/torii-drafts/drafts.json")[name])
    let state = try #require(recorded["current"])
    let response = try #require(recorded["response"])
    let id = try #require(response["subscription_id"]?.string)
    let subscriber = try #require(state["subscriber"]?.string)
    let plan: JSONValue = [
      "provider": try #require(state["provider"]),
      "billing": [
        "cadence": ["kind": "fixed_period", "detail": ["period_ms": 2_592_000_000]],
        "bill_for": ["period": "next_period", "value": .null],
      ],
      "pricing": [
        "kind": "fixed", "detail": ["amount": "120", "asset_definition": .string(AssetID.xor)],
      ],
    ]
    let path = "/v1/subscriptions/\(id)"
    let planner = Recorded(answers: [
      path: ["subscription_id": .string(id), "subscription": state, "plan": plan],
      "\(path)/\(route)": response,
    ]).planner(subscriber)
    let shown = Subscription(
      id: id,
      plan: SubscriptionPlan(
        id: try #require(state["plan_id"]?.string),
        provider: try #require(state["provider"]?.string), price: TokenAmount(canonical: "120"),
        assetID: AssetID.xor, period: 2_592_000
      ),
      status: try #require(
        state["status"]?["status"]?.string.flatMap(Subscription.Status.init(rawValue:))
      ),
      nextCharge: Date(milliseconds: try #require(state["next_charge_ms"]?.number)),
      endsAfterPeriod: state["cancel_at_period_end"] == .bool(true)
    )
    let result = try await planner.plan(.changeSubscription(shown, change))
    #expect(result.instructions.count == response["tx_instructions"]?.array?.count)
  }

  @Test(arguments: ["bond", "unbond", "claim"])
  func readsAndWritesTheStakingFramesOfRust(_ kind: String) throws {
    let table = String(
      decoding: try Shared.file("iroha/fixtures/validator_staking/preparation_v1.tsv"),
      as: UTF8.self
    )
    func frame(_ name: String) throws -> Data {
      let row = try #require(table.split(separator: "\n").first { $0.hasPrefix("\(name)\t") })
      return try #require(Data(hexText: String(row.split(separator: "\t")[1])))
    }
    let preparation = try codec.stakingPreparation(frame("prepare_\(kind)_response"), prefix: 369)
    let request = try #require(preparation["request"])
    #expect(try codec.stakingRequest(request, prefix: 369) == frame("prepare_\(kind)_request"))
  }

  /// Written by js/scripts and shared with the Android app.
  @Test func encodesEveryInstructionOfTheDesktop() throws {
    let vectors = try #require(
      try Shared.json("design/instruction-vectors.json")["instructions"]?.object
    )
    #expect(vectors.count > 20)
    for (name, vector) in vectors {
      let frame = try codec.encode(#require(vector["json"]), prefix: 369)
      #expect(vector["wireId"] == .string(frame.wireID), "\(name)")
      #expect(vector["frameHex"] == .string(frame.bytes.hexText), "\(name)")
      let read = try codec.decode(frame, prefix: 369)
      #expect(try codec.encode(read, prefix: 369) == frame, "\(name)")
    }
  }

  @Test func refusesWhatItDoesNotKnow() {
    #expect(throws: InstructionCodecError.self) {
      try codec.encode(["BurnEverything": [:]], prefix: 369)
    }
    #expect(throws: InstructionCodecError.self) {
      try codec.decode(InstructionFrame(wireID: "iroha.transfer", bytes: Data([1])), prefix: 369)
    }
    #expect(throws: InstructionCodecError.self) { try codec.decodePayload(Data(), prefix: 369) }
  }
}
