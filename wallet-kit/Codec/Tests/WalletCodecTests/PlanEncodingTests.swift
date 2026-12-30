import Foundation
import Testing
import WalletCodec

@testable import WalletCore
@testable import WalletTorii

private func amount(_ text: String) -> TokenAmount { TokenAmount(text)! }

/// Every instruction that the wallet writes itself, through Iroha's own encoder and back.
/// Torii writes the others, and `CodecTests` reads its recorded drafts.
struct PlanEncodingTests {
  private let codec = IrohaCodec()
  private let hash = HashLiteral.literal(hex: String(repeating: "ab", count: 32))!
  private let hex = String(repeating: "3d", count: 32)

  private var network: NetworkIdentity { NetworkIdentity(networkID: hash, prefix: 369) }

  /// The first two test accounts, which every app derives from the same phrases.
  private func accounts() throws -> (own: String, other: String) {
    let all = try #require(try Shared.json("design/account-vectors.json").array)
    return (try #require(all[0]["taira"]?.string), try #require(all[1]["taira"]?.string))
  }

  private func referendum() -> Referendum {
    Referendum(
      id: "park-lights-1f2e3d4c5b6a", title: "Lights", question: "Keep them?", status: .open,
      startHeight: 10, endHeight: 90,
      tally: Tally(approve: amount("1"), reject: amount("0"), abstain: amount("0"), ballots: 1),
      isApproved: nil, ownBallot: nil, rules: nil
    )
  }

  private func duty(_ kind: Duty.Kind) -> Duty {
    Duty(
      kind: kind, attemptID: hex, proposalKind: "RUNTIME_UPGRADE", body: "rules-committee",
      electionAttemptID: hex, bodyInstanceID: hex, assignmentID: hex, deadline: 80
    )
  }

  private func actions() throws -> [WalletAction] {
    let (own, other) = try accounts()
    let xor = AssetID.xor
    let escrow = Escrow(
      id: hash, status: .disputed, seller: other, buyer: own, assetID: xor, amount: amount("100"),
      createdAt: .now, role: nil, actions: []
    )
    let ballot = Ballot(choice: .aye, amount: amount("150.25"), blocks: 3600)
    let host = KaigiHost(accountID: other)
    let room = try host.room(named: "Hana", title: "Tea", startsAt: nil, offer: "v=0", now: .now)
    let record = KaigiRecord(
      callID: room.callID, title: room.title, hostID: other, status: .active, isPublic: true,
      createdAt: .now, startsAt: Date(milliseconds: room.startsAt),
      expiresAt: .now.addingTimeInterval(3600), metadata: room.metadata
    )
    let meeting = try KaigiMeeting(record, host.invite, now: .now)
    let answer = try meeting.answer(from: own, named: "Aoi", sdp: "v=0", now: .now)
    return [
      .transfer(.init(assetID: xor, recipient: other, amount: amount("1.50"), memo: "Rent 家賃")),
      .bondCitizenship(assetID: xor, amount: amount("10000"), current: amount("0")),
      .releaseCitizenship(assetID: xor, amount: amount("10000")),
      .createReferendum(title: "Lights", question: "Keep them?", start: 12, end: 20),
      .castBallot(referendum(), ballot), .raiseBallot(referendum(), ballot),
      .respondToInvitation(duty(.invitation), accepts: true),
      .respondToInvitation(duty(.invitation), accepts: false),
      .recordAbsence(duty(.absence)), .endorseFinding(duty(.finding), resultRoot: hex),
      .openEscrow(assetID: xor, amount: amount("5")),
      .openDispute(escrow, evidence: [hash]),
      .ruleDispute(
        escrow, .init(buyerAmount: amount("60"), sellerAmount: amount("40")), evidence: [hash]
      ),
      .createCall(room), .joinCall(answer), .endCall(room.callID),
    ] + Escrow.Action.allCases.filter { ![.dispute, .rule].contains($0) }.map {
      .updateEscrow(escrow, $0)
    }
  }

  @Test func irohaReadsEveryInstructionAsTheWalletWroteIt() async throws {
    let (own, _) = try accounts()
    let planner = Recorded(answers: [:]).planner(own)
    let builder = TransactionBuilder(codec: codec, accountID: own, network: network)
    let fee: JSONValue = [
      "payer": "authority",
      "value": [
        "charge_limits": [
          [
            "kind": ["kind": "nexus", "value": .null],
            "asset_definition_id": .string(AssetID.xor), "max_amount": "0.2",
          ]
        ], "gas_limit": .null,
      ],
    ]
    let actions = try actions()
    #expect(actions.count == 20)
    for action in actions {
      do {
        let plan = try await planner.plan(action)
        let draft = try builder.draft(plan, at: Date(milliseconds: 1_800_000_000_000))
        let finished = try builder.finished(draft, fee: fee)
        #expect(finished.instructions == plan.instructions, "\(action.kind)")
        #expect(finished.payload["fee_payment"] == fee, "\(action.kind)")
        #expect(finished.signingHash == Blake2b.marked(finished.bytes), "\(action.kind)")
      } catch { Issue.record(error, "\(action.kind)") }
    }
  }

  /// The same 22 intentions as the desktop's, with its ids and times: the wallet must
  /// write the same instructions, which `CodecTests` then compares byte by byte.
  @Test func writesTheInstructionsOfTheDesktop() async throws {
    let file = try Shared.json("design/instruction-vectors.json")
    let vectors = try #require(file["instructions"]?.object)
    let (own, other) = try accounts()
    #expect(file["owner"] == .string(own))
    let recorded = Recorded(answers: [:])
    let planner = recorded.planner(
      own, random: { Data(repeating: 7, count: $0) }, now: Date(milliseconds: 1_798_000_360_000)
    )
    let actions = try desktopActions(own, other)
    #expect(Set(actions.keys).union(["kaigi_join"]) == Set(vectors.keys))
    for (name, action) in actions {
      do {
        let plan = try await planner.plan(action)
        #expect(plan.instructions == [try #require(vectors[name]?["json"])], "\(name)")
      } catch { Issue.record(error, "\(name)") }
    }

    // A meeting can only be joined with its own code, so this one has another name.
    let join = try #require(try self.actions().first { $0.kind == .joinCall })
    guard case .joinCall(let answer) = join else { return }
    let name = try #require(answer.meeting.invite.callID.split(separator: ":").last)
    let text = String(decoding: try JSONEncoder().encode(vectors["kaigi_join"]?["json"]), as: UTF8.self)
    let expected = try JSONDecoder().decode(
      JSONValue.self, from: Data(text.replacing("standup", with: name).utf8)
    )
    #expect(try await planner.plan(join).instructions == [expected])
  }

  private func desktopActions(_ own: String, _ other: String) throws -> [String: WalletAction] {
    func id(_ byte: String) -> String { String(repeating: byte, count: 32) }
    let xor = AssetID.xor
    let evidence = try [id("01"), id("02").dropLast() + "3"].map {
      try #require(HashLiteral.literal(hex: $0))
    }
    let escrow = Escrow(
      id: try #require(HashLiteral.literal(hex: id("07"))), status: .disputed, seller: other,
      buyer: own, assetID: xor, amount: amount("40.25"), createdAt: .now, role: nil, actions: []
    )
    let vote = Referendum(
      id: "fund-the-archive-070707070707", title: "", question: "", status: .open,
      startHeight: 10, endHeight: 90,
      tally: Tally(approve: amount("1"), reject: amount("0"), abstain: amount("0"), ballots: 1),
      isApproved: nil, ownBallot: nil, rules: nil
    )
    func seat(_ kind: Duty.Kind) -> Duty {
      Duty(
        kind: kind, attemptID: id("a1"), proposalKind: "RUNTIME_UPGRADE", body: "policy-jury",
        electionAttemptID: id("b3"), bodyInstanceID: id("c3"), assignmentID: id("d5"), deadline: 80
      )
    }
    func ballot(_ choice: BallotChoice) -> WalletAction {
      .castBallot(vote, Ballot(choice: choice, amount: amount("10"), blocks: 3600))
    }
    return [
      "transfer": .transfer(
        .init(assetID: xor, recipient: other, amount: amount("12.75"), memo: nil)
      ),
      "kaigi_create": .createCall(
        KaigiRoom(
          callID: "kaigi.universal:standup", title: "Standup", startsAt: 1_798_000_000_000,
          metadata: ["topic": "standup"]
        )
      ),
      "kaigi_end": .endCall("kaigi.universal:standup"),
      "citizenship_bond": .bondCitizenship(
        assetID: xor, amount: amount("150.5"), current: amount("0")
      ),
      "citizenship_release": .releaseCitizenship(assetID: xor, amount: amount("150.5")),
      "referendum_create": .createReferendum(
        title: "Fund the archive", question: "記録保管所に資金を出しますか?", start: 120_000, end: 180_000
      ),
      "ballot_cast_aye": ballot(.aye), "ballot_cast_nay": ballot(.nay),
      "ballot_cast_abstain": ballot(.abstain),
      "ballot_raise": .raiseBallot(vote, Ballot(choice: .aye, amount: amount("25"), blocks: 7200)),
      "invitation_accept": .respondToInvitation(seat(.invitation), accepts: true),
      "invitation_decline": .respondToInvitation(seat(.invitation), accepts: false),
      "absence_record": .recordAbsence(seat(.absence)),
      "finding_endorse": .endorseFinding(seat(.finding), resultRoot: id("e7")),
      "escrow_open": .openEscrow(assetID: xor, amount: amount("40.25")),
      "escrow_accept": .updateEscrow(escrow, .accept),
      "escrow_payment_sent": .updateEscrow(escrow, .markPaid),
      "escrow_release": .updateEscrow(escrow, .release),
      "escrow_cancel": .updateEscrow(escrow, .cancel),
      "dispute_open": .openDispute(escrow, evidence: evidence),
      "dispute_rule": .ruleDispute(
        escrow, .init(buyerAmount: amount("30.25"), sellerAmount: amount("10")), evidence: evidence
      ),
    ]
  }

  @Test func bindsTheSignatureToTheNetwork() async throws {
    let (own, other) = try accounts()
    let transfer = WalletAction.transfer(
      .init(assetID: AssetID.xor, recipient: other, amount: amount("1"), memo: nil)
    )
    let plan = try await Recorded(answers: [:]).planner(own).plan(transfer)
    let elsewhere = NetworkIdentity(
      networkID: HashLiteral.literal(hex: String(repeating: "cd", count: 32))!, prefix: 369
    )
    let date = Date(milliseconds: 1_800_000_000_000)
    let hashes = try [network, elsewhere].map {
      try TransactionBuilder(codec: codec, accountID: own, network: $0)
        .draft(plan, at: date).unsigned.signingHash
    }
    #expect(hashes[0] != hashes[1])
  }
}
