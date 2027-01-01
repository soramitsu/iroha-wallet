import Foundation
import Testing
import WalletCore

@testable import WalletTorii

let account = "testQｹヱZﾋdgstT35Aﾚh6ｾﾑwｼgｶﾘv9jﾉLzﾎKﾃLMﾖmzmﾖﾄ7cqｶｱDﾜpH7ﾗGﾑﾊﾇｻDﾗﾎ2B1NF6"
let someone = "testQｺUS3ｷaaｶヰﾛRkﾃgyYﾚMQｱFQ3ｶﾚﾁbPKﾔﾁﾕuﾕ98FJFｾzｽﾍﾙr4jWNKヰHｦfAﾒvgDDU8SJ"
let xor = AssetID.xor

/// Answers from a list. The key is the path and query as they go over the wire.
final class FakeServer: EndpointTransport, @unchecked Sendable {
  private let lock = NSLock()
  private var answers: [String: [HTTPReply]]
  private(set) var signed: [String] = []
  private(set) var bodies: [String: Data] = [:]

  init(_ answers: [String: [String]]) {
    self.answers = answers.mapValues { $0.map { HTTPReply(status: 200, body: Data($0.utf8)) } }
  }

  init(replies: [String: [HTTPReply]]) { answers = replies }

  func send(_ request: URLRequest, maximumBytes: Int) async throws -> HTTPReply {
    let url = try #require(request.url)
    let key = url.path(percentEncoded: false) + (url.query(percentEncoded: false).map { "?\($0)" } ?? "")
    return lock.withLock {
      if request.value(forHTTPHeaderField: "X-Test-Signature") == url.absoluteString {
        signed.append(key)
      }
      if let body = request.httpBody { bodies[key] = body }
      guard var left = answers[key], let first = left.first else {
        return HTTPReply(status: 404, body: Data(#"{"code":"not_found","message":""}"#.utf8))
      }
      if left.count > 1 { left.removeFirst() }
      answers[key] = left
      return first
    }
  }

  var reader: ToriiReader {
    ToriiReader(server: URL(string: "https://taira.sora.org")!, transport: self) { request in
      ["X-Test-Signature": request.url?.absoluteString ?? ""]
    }
  }
}

func refusal(_ status: Int, _ code: String) -> HTTPReply {
  HTTPReply(status: status, body: Data(#"{"code":"\#(code)","message":"words"}"#.utf8))
}

struct WalletReadTests {
  private let assets = "/v1/accounts/\(account)/assets?limit=50"

  private func row(_ asset: String, _ quantity: String, _ scope: String = "global") -> String {
    """
    {"account_id":"\(account)","asset":"\(asset)","asset_name":"x","asset_alias":null,\
    "quantity":"\(quantity)","scope":"\(scope)"}
    """
  }

  @Test func joinsSignedPagesOfHoldings() async throws {
    let server = FakeServer([
      "\(assets)&include_total=true": [
        #"{"items":[\#(row(xor, "12.5"))],"next_cursor":"c1","total":2}"#
      ],
      "\(assets)&cursor=c1&include_total=true": [
        #"{"items":[\#(row(xor, "3", "dataspace:7"))],"next_cursor":null,"total":2}"#
      ],
    ])
    let holdings = try await server.reader.holdings(of: account)
    #expect(holdings.map(\.quantity.literal) == ["12.5", "3"])
    #expect(holdings.map(\.dataspace) == [nil, 7])
    #expect(server.signed.count == 2)
  }

  @Test func refusesACursorThatNeverEnds() async {
    let server = FakeServer([
      "\(assets)&include_total=true": [#"{"items":[],"next_cursor":"c1"}"#],
      "\(assets)&cursor=c1&include_total=true": [#"{"items":[],"next_cursor":"c1"}"#],
    ])
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server.reader.holdings(of: account)
    }
  }

  @Test func refusesSomeoneElsesHoldings() async {
    let foreign = row(xor, "1").replacingOccurrences(of: account, with: someone)
    let server = FakeServer([
      "\(assets)&include_total=true": [#"{"items":[\#(foreign)],"next_cursor":null}"#]
    ])
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server.reader.holdings(of: account)
    }
  }

  @Test func readsActivity() async throws {
    let rows = """
      {"items":[
        {"id":"1","source":"tx","type":"TRANSFER","direction":"incoming","account_id":"\(account)",
         "counterparty_account_id":"\(someone)","asset_definition_id":"\(xor)","amount":"0.25",
         "tx_hash":"ab","block_height":12,"block_index":0,"movement_index":0,"timestamp_ms":1500,
         "status":"SUCCESS","result_ok":true},
        {"id":"2","source":"tx","type":"RAW_ON_CHAIN","direction":"self","account_id":"\(account)",
         "block_height":11,"block_index":0,"movement_index":0,"status":"FAILED","result_ok":false}
      ],"next_cursor":"more"}
      """
    let server = FakeServer(["/v1/accounts/\(account)/history?limit=25": [rows]])
    let page = try await server.reader.activity(of: account, after: nil)
    #expect(page.items.map(\.status) == [.confirmed, .rejected])
    #expect(page.items.map(\.direction) == [.incoming, .own])
    #expect(page.items[0].amount?.literal == "0.25")
    #expect(page.items[0].date == Date(timeIntervalSince1970: 1.5))
    #expect(page.next == "more")
  }

  @Test func readsRefusalsByStatusAndCodeOnly() async {
    let cases: [(HTTPReply, WalletError)] = [
      (refusal(401, "canonical_authentication_invalid"),
       .server(status: 401, code: "canonical_authentication_invalid")),
      (refusal(403, "query_validation_failed"),
       .server(status: 403, code: "query_validation_failed")),
      (refusal(500, "canonical_account_not_registered"),
       .server(status: 500, code: "canonical_account_not_registered")),
      (HTTPReply(status: 200, contentType: "text/html", body: Data("{}".utf8)), .unreadableAnswer),
    ]
    for (reply, expected) in cases {
      let server = FakeServer(replies: ["\(assets)&include_total=true": [reply]])
      await #expect(throws: expected) { try await server.reader.holdings(of: account) }
    }
  }

  @Test(arguments: [401, 403])
  func anAccountThatTheLedgerDoesNotHoldYetIsEmpty(status: Int) async throws {
    let new = refusal(status, "canonical_account_not_registered")
    let server = FakeServer(replies: [
      "\(assets)&include_total=true": [new], "/v1/accounts/\(account)/history?limit=25": [new],
    ])
    #expect(try await server.reader.holdings(of: account).isEmpty)
    let page = try await server.reader.activity(of: account, after: nil)
    #expect(page.items.isEmpty)
    #expect(page.next == nil)
  }

  @Test func signsNothingWithoutASigner() async {
    let reader = ToriiReader(server: WalletNetwork.taira.server, transport: FakeServer([:]))
    await #expect(throws: WalletError.writesBlocked(.unverified)) {
      try await reader.holdings(of: account)
    }
  }

  @Test func escapesAccountIDsAndCallNames() throws {
    let url = try FakeServer([:]).reader.url(["v1", "a/b:c d", "ﾛ"], [("q", "x&y=z"), ("n", nil)])
    #expect(
      url.absoluteString == "https://taira.sora.org/v1/a%2Fb%3Ac%20d/%EF%BE%9B?q=x%26y%3Dz"
    )
  }
}

struct FinalityTests {
  private static let hash = String(repeating: "ab", count: 32)
  private let hash = FinalityTests.hash
  private let literal = HashLiteral.literal(hex: FinalityTests.hash)!
  private var statusPath: String { "/v1/pipeline/transactions/status?hash=\(hash)&scope=global" }

  private func status(_ kind: String, height: Int? = 9, from: String = "state") -> String {
    let height = height.map { #","block_height":\#($0)"# } ?? ""
    return """
      {"hash":"\(hash)","scope":"global","resolved_from":"\(from)",\
      "status":{"kind":"\(kind)"\(height)}}
      """
  }

  private func transaction(block: Int = 9, status: String = "Committed", reason: String = "null")
    -> String
  {
    #"{"hash":"\#(literal)","block":\#(block),"status":"\#(status)","rejection_reason":\#(reason)}"#
  }

  private func block(total: Int = 1) -> String {
    """
    {"hash":"\(literal)","height":9,"created_at":"2026-12-31T00:00:00Z","prev_block_hash":null,\
    "transactions_hash":"\(literal)","transactions_rejected":0,"transactions_total":\(total)}
    """
  }

  private func server(
    _ statuses: [String], transaction: String? = nil, blocks: [String]? = nil
  ) -> FakeServer {
    FakeServer([
      statusPath: statuses,
      "/v1/explorer/transactions/\(hash)": [transaction ?? self.transaction()],
      "/v1/explorer/blocks/9": blocks ?? [block()],
    ])
  }

  @Test func succeedsOnlyWithTheBlockItself() async throws {
    let server = server([status("Applied")])
    #expect(try await server.reader.outcome(of: hash) == .finalized(hash: hash, height: 9))
  }

  @Test func waitsWhileTheLedgerHasNotSettled() async throws {
    let answers = [
      status("Queued", height: nil, from: "queue"), status("Applied", from: "cache"),
      status("Committed"), status("Applied", height: nil), status("Rejected", from: "cache"),
    ]
    for answer in answers {
      #expect(try await server([answer]).reader.outcome(of: hash) == .pending(hash: hash))
    }
    #expect(try await FakeServer([:]).reader.outcome(of: hash) == .pending(hash: hash))
  }

  @Test func waitsWhenTheSecondLookDiffers() async throws {
    let changedStatus = server([status("Applied"), status("Committed")])
    #expect(try await changedStatus.reader.outcome(of: hash) == .pending(hash: hash))
    let changedBlock = server([status("Applied")], blocks: [block(), block(total: 2)])
    #expect(try await changedBlock.reader.outcome(of: hash) == .pending(hash: hash))
  }

  @Test func refusesEvidenceThatDoesNotFit() async {
    let wrong = [
      server([status("Applied")], transaction: transaction(block: 8)),
      server([status("Applied")], transaction: transaction(status: "Rejected")),
      server([status("Applied")], blocks: [block(total: 0)]),
    ]
    for server in wrong {
      await #expect(throws: WalletError.unreadableAnswer) {
        try await server.reader.outcome(of: hash)
      }
    }
  }

  @Test func reportsTheLedgersReason() async throws {
    let refused = server(
      [status("Rejected")],
      transaction: transaction(status: "Rejected", reason: #"{"message":"Not enough XOR"}"#)
    )
    #expect(
      try await refused.reader.outcome(of: hash)
        == .rejected(hash: hash, reason: "Not enough XOR")
    )
  }
}

/// Torii's own recorded answers, from iroha/fixtures/governance/account_reads_v1.json.
struct CivicReadTests {
  private struct Fixture {
    let answers: [String: (target: String, body: String)]

    init() throws {
      let url = try #require(
        Bundle.module.url(forResource: "governance-reads", withExtension: "json")
      )
      let root = try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any]
      let cases = try #require(root?["cases"] as? [[String: Any]])
      answers = try Dictionary(
        uniqueKeysWithValues: cases.map { item in
          let body = try JSONSerialization.data(withJSONObject: item["response"] as Any)
          return (
            item["name"] as? String ?? "",
            (item["target"] as? String ?? "", String(decoding: body, as: UTF8.self))
          )
        }
      )
    }

    func server(_ names: [String], extra: [String: String] = [:]) throws -> FakeServer {
      var replies = extra.mapValues { [$0] }
      for name in names {
        let answer = try #require(answers[name])
        let query = answer.target.hasSuffix("disputes") ? "?status=DISPUTED" : ""
        replies[answer.target + query] = [answer.body]
      }
      return FakeServer(replies)
    }
  }

  /// Torii's recorded answers behind a server.
  func server(_ names: String..., extra: [String: String] = [:]) throws -> FakeServer {
    try Fixture().server(names, extra: extra)
  }

  private let capabilities = [
    "/v1/gov/capabilities":
      #"{"version":1,"citizenship_asset_id":"\#(xor)","citizenship_bond_amount":"100"}"#
  ]

  @Test func readsAnOwnBallotAndItsLimits() async throws {
    let server = try server("own_ballot")
    let vote = try #require(try await server.reader.votes().1.first)
    #expect(vote.title == "Keep the park lights on")
    #expect(vote.status == .open)
    #expect(vote.ownBallot == Ballot(choice: .aye, amount: TokenAmount("40")!, blocks: 5))
    let rules = try #require(vote.rules)
    #expect(rules.action == .raise)
    #expect(rules.maximumBlocks == 10)
    let more = Ballot(choice: .aye, amount: TokenAmount("41")!, blocks: 10)
    #expect(rules.allows(more))
    #expect(!rules.allows(Ballot(choice: .aye, amount: TokenAmount("41.5")!, blocks: 10)))
    #expect(!rules.allows(Ballot(choice: .aye, amount: TokenAmount("41")!, blocks: 11)))
    #expect(!rules.allows(Ballot(choice: .aye, amount: TokenAmount("39")!, blocks: 10)))
  }

  @Test func readsAClosedVote() async throws {
    let vote = try #require(try await server("decided").reader.votes().1.first)
    #expect(vote.isApproved == true)
    #expect(vote.rules?.action == nil)
    #expect(vote.rules?.refusal == "CLOSED")
  }

  @Test func readsCitizenshipAndDuties() async throws {
    let server = try server(
      "own_ballot", "bond_held_by_ballot", "invited", extra: capabilities
    )
    let parliament = try await server.reader.parliament()
    #expect(parliament.citizenship.isCitizen)
    #expect(!parliament.citizenship.canLeave)
    #expect(parliament.citizenship.bonded?.literal == "100")
    #expect(parliament.duties.map(\.kind) == [.invitation])
    #expect(parliament.duties.first?.body == "rules-committee")
    #expect(parliament.duties.first?.deadline == 21)
    #expect(server.signed.count == 4)
  }

  @Test func readsCourtsForAJudge() async throws {
    let courts = try await server("own_resolved_escrow", "docket").reader.courts()
    #expect(courts.escrows.first?.ruling?.buyerAmount.literal == "60")
    #expect(courts.escrows.first?.role == .buyer)
    #expect(courts.docket?.first?.actions == [.rule])
  }

  @Test func hidesTheDocketFromEveryoneElse() async throws {
    let fixture = try Fixture()
    let escrows = try #require(fixture.answers["own_resolved_escrow"])
    let server = FakeServer(replies: [
      escrows.target: [HTTPReply(status: 200, body: Data(escrows.body.utf8))],
      "/v1/gov/court/disputes?status=DISPUTED": [refusal(403, "court_permission_required")],
    ])
    #expect(try await server.reader.courts().docket == nil)
  }

  @Test func readsOneEscrow() async throws {
    let id =
      "hash:BA297C2C72D368DB3AAAF2E0EEE37854BC5612572DBE97E574309A7A34718611#0F9C"
    let escrow = try await server("open_offer").reader.escrow(id)
    #expect(escrow.actions == [.accept])
    await #expect(throws: WalletError.notFound) {
      try await FakeServer([:]).reader.escrow(id)
    }
  }
}

struct ServiceReadTests {
  @Test func readsStakingInTheFirstPublicLane() async throws {
    let lane = "/v1/nexus/public-lanes/3"
    let server = FakeServer([
      "/v1/nexus/lifecycle": [
        """
        {"version":1,"lanes":[
          {"id":0,"alias":"core","dataspace_id":0,"visibility":"restricted"},
          {"id":5,"alias":"far","dataspace_id":9884542487407331249,"visibility":"public"},
          {"id":3,"alias":"near","dataspace_id":0,"visibility":"public"}]}
        """
      ],
      "\(lane)/validators": [
        """
        {"lane_id":3,"total":1,"items":[{"lane_id":3,"validator":"\(someone)","peer_id":"p",
          "total_stake":"500","self_stake":"100","metadata":{"operator_commission_bps":250},
          "activation_height":null,"authority_source":"staking",
          "status":{"type":"PendingActivation","activates_at_height":9}}]}
        """
      ],
      "\(lane)/stake": [
        """
        {"lane_id":3,"total":2,"items":[
          {"validator":"\(someone)","staker":"\(account)","bonded":"20","pending_unbonds":[
            {"request_id":"r","amount":"5","release_at_ms":2000,
              "liability_release_height":40}]},
          {"validator":"\(someone)","staker":"\(someone)","bonded":"100","pending_unbonds":[]}]}
        """
      ],
      "\(lane)/rewards/pending?account=\(account)": [
        """
        {"lane_id":3,"total":1,"items":[
          {"account":"\(account)","asset":"\(xor)","claimable":true,"amount":"0.5"}]}
        """
      ],
    ])
    let staking = try await server.reader.staking(of: account)
    #expect(staking.lane == 3)
    #expect(staking.validators.first?.status == .pendingActivation)
    #expect(staking.validators.first?.commissionBasisPoints == 250)
    #expect(staking.totalBonded.literal == "20")
    #expect(staking.positions.first?.unbonds.first?.releasesAt == Date(timeIntervalSince1970: 2))
    #expect(staking.rewards.literal == "0.5")
    #expect(server.signed.isEmpty)
  }

  @Test func readsSubscriptions() async throws {
    // A list row carries a plan's terms beside its `id`.
    let fixed = """
      "provider":"\(someone)","billing":{"cadence":{"kind":"fixed_period",
        "detail":{"period_ms":2592000000}}},"pricing":{"kind":"fixed",
        "detail":{"amount":"120","asset_definition":"\(xor)"}}
      """
    let usage = """
      "provider":"\(someone)","billing":{"cadence":{"kind":"monthly_calendar",
        "detail":{"anchor_day":1,"anchor_time_ms":0}}},"pricing":{"kind":"usage",
        "detail":{"unit_price":"0.024","unit_key":"compute_ms","asset_definition":"\(xor)"}}
      """
    let plans = "/v1/subscriptions/plans?limit=100"
    let owned = "/v1/subscriptions?filter=owned_by = \"\(account)\"&limit=100"
    let server = FakeServer([
      plans: [#"{"items":[{"id":"a",\#(fixed)}],"next_cursor":"more"}"#],
      "\(plans)&cursor=more": [#"{"items":[{"id":"b",\#(usage)}],"next_cursor":null}"#],
      // A page may be empty before the last one.
      owned: [#"{"items":[],"next_cursor":"more"}"#],
      "\(owned)&cursor=more": [
        """
        {"items":[{"id":"s","owned_by":"\(account)","plan":null,"invoice":null,"plan_id":"a",
          "provider":"\(someone)","subscriber":"\(account)","status":"past_due",
          "next_charge_ms":1000,"cancel_at_period_end":true}],"next_cursor":null}
        """
      ],
    ])
    let overview = try await server.reader.subscriptions(of: account)
    #expect(overview.plans.map { $0.price?.literal } == ["120", nil])
    #expect(overview.plans.map(\.period) == [2_592_000, nil])
    #expect(overview.subscriptions.first?.status == .pastDue)
    #expect(overview.subscriptions.first?.endsAfterPeriod == true)
    #expect(overview.subscriptions.first?.plan.provider == someone)
  }

  @Test func refusesABridgeOfAnotherNetwork() async throws {
    let identity = NetworkIdentity(
      networkID: HashLiteral.literal(hex: String(repeating: "ab", count: 32))!, prefix: 369
    )
    func server(_ id: String) -> FakeServer {
      FakeServer([
        "/v1/sccp/capabilities": [#"{"network_id":"\#(id)"}"#],
        "/v1/sccp/registry": [
          #"[{"network":{"network":"ton_mainnet","profile":null},"route_id":"taira_ton_xor"}]"#
        ],
        "/v1/sccp/messages/recent?direction=outbound&limit=50": [
          """
          {"messages":[{"direction":"outbound","detail":{"message_id":"AB","record":{"height":7,
            "network":{"network":"ton_mainnet","profile":null}}}}],"next_before":null}
          """
        ],
      ])
    }
    let overview = try await server(String(repeating: "AB", count: 32)).reader.bridge(on: identity)
    #expect(overview.routes.map(\.destination) == ["TON"])
    #expect(overview.messages.map(\.height) == [7])
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server(String(repeating: "CD", count: 32)).reader.bridge(on: identity)
    }
  }

  @Test func readsNetworkFiguresWithoutXOR() async throws {
    let server = FakeServer([
      "/v1/explorer/metrics": [
        """
        {"peers":4,"domains":2,"accounts":30,"assets":5,"transactions_accepted":70,
         "transactions_rejected":1,"block":99,"finalized_block":98,"avg_block_time":{"ms":2000}}
        """
      ],
      "/v1/nexus/lifecycle": [Self.lanes],
    ])
    let overview = try await server.reader.network()
    #expect(overview.height == 99)
    #expect(overview.blockTime == 2)
    #expect(overview.counts?.accounts == 30)
    #expect(overview.xorSupply == nil)
    #expect(overview.refusal == nil)
    #expect(overview.lanes == [.init(id: 0, name: "nexus", isPublic: true)])
  }

  private static let lanes =
    #"{"version":1,"lanes":[{"id":0,"alias":"nexus","dataspace_id":0,"visibility":"public"}]}"#

  @Test func showsTheLanesWhenTheExplorerIsRefused() async throws {
    func overview(_ status: Int, _ code: String) async throws -> NetworkOverview {
      try await FakeServer(replies: [
        "/v1/explorer/metrics": [refusal(status, code)],
        "/v1/nexus/lifecycle": [HTTPReply(status: 200, body: Data(Self.lanes.utf8))],
      ]).reader.network()
    }
    let new = try await overview(401, "canonical_account_not_registered")
    #expect(new.counts == nil && new.height == nil)
    #expect(new.refusal == .accountNotOnLedger)
    #expect(new.lanes.count == 1)
    let refused = try await overview(429, "rate_limited")
    #expect(refused.refusal == .server(status: 429, code: "rate_limited"))
    #expect(refused.lanes.count == 1)
  }

  @Test func showsTheVPNOfferWhenTheReceiptsAreRefused() async throws {
    func receipts(_ status: Int, _ code: String) async throws -> [VPNOverview.Receipt]? {
      let offer = """
        {"available":false,"relay_endpoint":"","supported_exit_classes":[],"lease_secs":600,
         "dns_servers":[]}
        """
      return try await FakeServer(replies: [
        "/v1/vpn/profile": [HTTPReply(status: 200, body: Data(offer.utf8))],
        "/v1/vpn/receipts": [refusal(status, code)],
      ]).reader.vpn(of: account).receipts
    }
    // An account that the ledger does not hold yet has none, which is not a fault.
    #expect(try await receipts(401, "canonical_account_not_registered") == [])
    #expect(try await receipts(403, "canonical_account_not_registered") == [])
    #expect(try await receipts(401, "canonical_authentication_invalid") == nil)
  }

  @Test func readsTheVPNOfferAndOwnReceipts() async throws {
    func server(_ owner: String) -> FakeServer {
      FakeServer([
        "/v1/vpn/profile": [
          """
          {"available":true,"relay_endpoint":"/dns/relay.example/udp/443/quic",
           "supported_exit_classes":["standard","low-latency"],"lease_secs":600,
           "dns_servers":["1.1.1.1"]}
          """
        ],
        "/v1/vpn/receipts": [
          """
          {"items":[{"session_id":"s1","account_id":"\(owner)","connected_at_ms":2000,
            "duration_ms":90500,"bytes_in":10,"bytes_out":20}]}
          """
        ],
      ])
    }
    let own = server(account)
    let overview = try await own.reader.vpn(of: account)
    #expect(overview.isAvailable)
    #expect(overview.exitClasses == ["standard", "low-latency"])
    #expect(overview.receipts?.first?.duration == 90.5)
    #expect(own.signed == ["/v1/vpn/receipts"])
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server(someone).reader.vpn(of: account)
    }
  }

  @Test func readsOfflineRecordsWithoutBelievingThem() async throws {
    let id = String(repeating: "1f", count: 32)
    var query = OfflineRecordQuery(
      kind: .ledgerEpoch, schemeID: id, walletID: id, reference: id, boundary: "3"
    )
    let path = "/v1/kagemusha/\(id)/wallets/\(id)/ledger/\(id)/epochs/3"
    func server(_ type: String) -> FakeServer {
      FakeServer(replies: [path: [HTTPReply(status: 200, contentType: type, body: Data([7, 8]))]])
    }
    let norito = server("application/x-norito")
    #expect(try await norito.reader.offlineRecord(query) == Data([7, 8]))
    #expect(norito.signed == [path])
    await #expect(throws: WalletError.unreadableAnswer) {
      try await server("application/json").reader.offlineRecord(query)
    }
    for boundary in ["1", "03", "", "x"] {
      query.boundary = boundary
      #expect(query.path == nil)
    }
    query.kind = .loadFinality
    #expect(query.path?.suffix(3) == ["loads", id, "finality"])
    query.reference = String(repeating: "00", count: 32)
    #expect(query.path == nil)
    // Iroha marks the last bit of each of its hashes.
    query.kind = .ledgerFinality
    query.reference = String(repeating: "10", count: 32)
    #expect(query.path == nil)
  }

  @Test func readsALeaseAndACall() async throws {
    let revision = String(repeating: "a", count: 40)
    let query = LeaseQuery(repository: "own/model", revision: revision, storage: .warm, hours: 2)
    let path =
      "/v1/soracloud/hf/lease/status?repo_id=own/model&revision=\(revision)&storage_class=warm"
      + "&lease_term_ms=7200000&account_id=\(account)"
    let server = FakeServer([
      path: [
        """
        {"source":{"repo_id":"own/model","resolved_revision":"\(revision)"},
         "pool":{"pool_id":"p","storage_class":"warm","lease_term_ms":7200000,
          "lease_asset_definition_id":"\(xor)","base_fee":"4","window_expires_at_ms":5000,
          "active_member_count":2,"status":{"status":"Active","value":null}},
         "member":{"account_id":"\(account)","pool_id":"p","status":{"status":"Left","value":null}}}
        """
      ],
      "/v1/kaigi/calls/wonderland:tea": [
        """
        {"call_id":"wonderland:tea","status":"active","created_at_ms":1000,"title":"Tea",
         "host_account_id":"\(someone)","metadata":{"kaigi_call":{}},"room_policy":"public",
         "expires_at_ms":86401000,"privacy_mode":"transparent"}
        """
      ],
    ])
    let pool = try #require(try await server.reader.lease(query, of: account))
    #expect(pool.members == 2)
    #expect(!pool.isMember)
    let call = try await server.reader.kaigiCall("wonderland:tea")
    #expect(call.status == .active)
    #expect(call.isPublic)
    #expect(call.hostID == someone)
    await #expect(throws: WalletError.notFound) {
      try await server.reader.kaigiCall("wonderland:other")
    }
  }
}
