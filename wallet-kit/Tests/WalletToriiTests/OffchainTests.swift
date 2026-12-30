import CryptoKit
import Foundation
import Testing
import WalletCore

@testable import WalletTorii

struct OffchainSigningTests {
  private struct Vectors: Decodable {
    struct Case: Decodable {
      let purpose: Int
      let networkIdHex: String
      let accountCanonicalHex: String
      let generation: UInt32
      let domainTag: String
      let bytesHex: String
      let messageHex: String
    }
    let cases: [Case]
  }

  /// The vectors that Iroha's Rust and JavaScript code both rebuild.
  private func vectors() throws -> [Vectors.Case] {
    let url = URL(filePath: #filePath).deletingLastPathComponent()
      .appending(path: "../../../iroha/fixtures/account/offchain_signing_vectors.json")
    let decoder = JSONDecoder()
    decoder.keyDecodingStrategy = .convertFromSnakeCase
    return try decoder.decode(Vectors.self, from: Data(contentsOf: url)).cases
  }

  @Test func writesTheSharedVectors() throws {
    let messages = try vectors().filter { $0.purpose == 1 }
    #expect(messages.count >= 2)
    for vector in messages {
      let message = OffchainSigning.message(
        try #require(Data(hexText: vector.bytesHex)), domain: vector.domainTag,
        account: try #require(Data(hexText: String(vector.accountCanonicalHex.dropFirst(2)))),
        network: try #require(Data(hexText: vector.networkIdHex.lowercased())),
        generation: vector.generation
      )
      #expect(message.hexText == vector.messageHex)
    }
  }

  /// The values of js/tests/offchainSigningKey.spec.ts.
  @Test func derivesTheDesktopsKey() throws {
    let key = try OffchainSigning.key(from: Data(repeating: 0x77, count: 32))
    #expect(
      key.rawRepresentation.hexText
        == "22649589489bb7ed6de6a162881edec2d07b15dbd12c92ab2762353519a73e83"
    )
    #expect(
      key.publicKey.rawRepresentation.hexText
        == "c21113bf17d9dc4d254d115f14ff2c9ac08ee570e12d7bd882036aa96283ca9d"
    )
  }

  @Test func neverSignsUnderAMisleadingName() {
    #expect(OffchainSigning.canSign(under: "iroha-connect/v1/login"))
    let refused = [
      "iroha:torii:canonical-request:v1", "", " a", "a\u{200B}b", "a\nb", "a\u{202E}b",
      "e\u{301}", String(repeating: "x", count: 257),
    ]
    for domain in refused { #expect(!OffchainSigning.canSign(under: domain)) }
  }

  @Test func readsTheRegisteredKey() async throws {
    let path = "/v1/accounts/\(account)/signing-key"
    let key = "ed0120" + String(repeating: "AB", count: 32)
    func read(_ body: String) async throws -> RegisteredSigningKey? {
      try await FakeServer([path: [body]]).reader.signingKey(of: account)
    }
    let registered = try await read(#"{"public_key":"\#(key)","generation":3}"#)
    #expect(registered?.generation == 3)
    #expect(registered?.publicKey == Data(repeating: 0xab, count: 32))
    #expect(try await FakeServer([:]).reader.signingKey(of: account) == nil)
    let wrong = [
      #"{"public_key":"\#(key.lowercased())","generation":3}"#,
      #"{"public_key":"\#(key)","generation":0}"#,
      #"{"public_key":"\#(key)","generation":3,"note":"x"}"#,
    ]
    for body in wrong {
      await #expect(throws: WalletError.unreadableAnswer) { try await read(body) }
    }
  }
}

struct KaigiPlanTests {
  private let host = KaigiHost(accountID: account)

  @Test func opensAPublicRoom() async throws {
    let room = try host.room(named: "Aoi", title: "Tea", startsAt: nil, offer: "v=0")
    let plan = try await FakeServer([:]).planner().plan(.createCall(room))
    let call = try #require(plan.instructions[0]["Kaigi"]?["CreateKaigi"]?["call"])
    #expect(call["host"] == .string(account))
    #expect(call["privacy_mode"] == ["mode": "Transparent", "state": .null])
    #expect(call["room_policy"] == ["policy": "Public", "state": .null])
    #expect(call["metadata"] == room.metadata)
    let parts = room.callID.split(separator: ":").map(String.init)
    #expect(call["id"] == ["domain_id": .string(parts[0]), "call_name": .string(parts[1])])
    let text = String(decoding: plan.instructions[0].bytes, as: UTF8.self)
    #expect(!text.contains("v=0") && !text.contains("Aoi"))
    #expect(!text.contains(host.invite.link))
  }

  @Test func endsOnlyAnOwnOpenCall() async throws {
    let id = host.invite.callID
    func server(_ status: String, _ hostID: String) -> FakeServer {
      FakeServer([
        "/v1/kaigi/calls/\(id)": [
          """
          {"call_id":"\(id)","title":null,"host_account_id":"\(hostID)","status":"\(status)",
           "privacy_mode":"transparent","room_policy":"public","created_at_ms":1,
           "scheduled_start_ms":1,"expires_at_ms":86400001,"metadata":{}}
          """
        ]
      ])
    }
    try await server("active", account).planner().checkOffer(.endCall(id))
    for server in [server("ended", account), server("active", someone)] {
      await #expect(throws: WalletError.contextChanged) {
        try await server.planner().checkOffer(.endCall(id))
      }
    }
  }

  @Test func readsSignalsAndFailsOnlyForToriisOwnFaults() async throws {
    let id = host.invite.callID
    let hash = String(repeating: "ab", count: 32)
    let path = "/v1/kaigi/calls/\(id)/signals?limit=50"
    func item(_ hash: String, _ call: String) -> String {
      #"{"entrypoint_hash":"\#(hash)","call_id":"\#(call)","authority":"\#(someone)","timestamp_ms":9,"signal_kind":7}"#
    }
    func page(_ item: String, more: Bool = false) -> FakeServer {
      FakeServer([path: [#"{"items":[\#(item)],"next_cursor":null,"has_more":\#(more)}"#]])
    }
    let server = page(item(hash, id))
    let signals = try await server.reader.kaigiSignals(to: id, after: nil)
    #expect(signals.items.first?.kind == "")
    #expect(signals.items.first?.authority == someone)
    #expect(server.signed.count == 1)
    for wrong in [page(item("AB", id)), page(item(hash, "x:y")), page(item(hash, id), more: true)] {
      await #expect(throws: WalletError.unreadableAnswer) {
        try await wrong.reader.kaigiSignals(to: id, after: nil)
      }
    }
  }
}
