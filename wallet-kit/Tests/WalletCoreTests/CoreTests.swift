import Foundation
import Testing

@testable import WalletCore

struct TokenAmountTests {
  @Test func keepsOnlyTheCanonicalForm() {
    #expect(TokenAmount(canonical: "150.5")?.literal == "150.5")
    #expect(TokenAmount(canonical: "0")?.isZero == true)
    for text in ["01", "1.50", ".5", "1.", "-1", "+1", "1e3", "1,000", "", " 1", "١", "1.0"] {
      #expect(TokenAmount(canonical: text) == nil, "\(text)")
    }
    #expect(TokenAmount("001.500")?.literal == "1.5")
    #expect(TokenAmount("0." + String(repeating: "0", count: 27) + "1") != nil)
    #expect(TokenAmount("0." + String(repeating: "0", count: 28) + "1") == nil)
  }

  @Test func addsAndSubtractsExactly() throws {
    let large = try #require(TokenAmount("123456789012345678901234567890.1234567890123456789012345678"))
    let small = try #require(TokenAmount("0.0000000000000000000000000001"))
    #expect((large + small).literal == "123456789012345678901234567890.1234567890123456789012345679")
    #expect((large + small).subtracting(small) == large)
    #expect(TokenAmount("0.1")! + TokenAmount("0.2")! == TokenAmount("0.3")!)
    #expect(TokenAmount("1")!.subtracting(TokenAmount("1.1")!) == nil)
    #expect(TokenAmount("100")!.subtracting(TokenAmount("0.01")!)?.literal == "99.99")
    #expect(TokenAmount("99.9")! < TokenAmount("100")!)
    #expect(!(TokenAmount("1")! < TokenAmount("1")!))
  }

  @Test func showsEachLanguagesOwnMarks() {
    let amount = TokenAmount("1234567.0500")!
    #expect(amount.formatted(locale: Locale(identifier: "en-US")) == "1,234,567.05")
    #expect(amount.formatted(locale: Locale(identifier: "de-DE")) == "1.234.567,05")
    #expect(amount.formatted(locale: Locale(identifier: "hi-IN")) == "12,34,567.05")
    #expect(amount.parts(locale: Locale(identifier: "en-US")) == .init(whole: "1,234,567", fraction: ".05"))
  }

  @Test func readsTypedAmountsWithoutGuessing() {
    #expect(TokenAmount(typed: "1,5", decimalSeparator: ",")?.literal == "1.5")
    #expect(TokenAmount(typed: "1,500", decimalSeparator: ".") == nil)
    #expect(TokenAmount(typed: "1.500,5", decimalSeparator: ",") == nil)
    #expect(TokenAmount(typed: " 12.50 ", decimalSeparator: ".")?.literal == "12.5")
  }
}

struct RecoveryPhraseTests {
  private struct Vector: Decodable { let phrase, seedHex, publicKeyHex: String }

  @Test func givesTheKeysOfTheOtherApps() throws {
    let url = try #require(Bundle.module.url(forResource: "account-vectors", withExtension: "json"))
    let vectors = try JSONDecoder().decode([Vector].self, from: Data(contentsOf: url))
    #expect(!vectors.isEmpty)
    for vector in vectors {
      let phrase = try RecoveryPhrase("  " + vector.phrase.uppercased().replacing(" ", with: "\n "))
      #expect(phrase.text == vector.phrase)
      #expect(try phrase.signingKey().map { String(format: "%02x", $0) }.joined() == vector.seedHex)
      #expect(
        try phrase.publicKey().map { String(format: "%02x", $0) }.joined() == vector.publicKeyHex
      )
    }
  }

  @Test func makesPhrasesThatReadBack() throws {
    for length in RecoveryPhrase.Length.allCases {
      let phrase = RecoveryPhrase.generate(length)
      #expect(phrase.words.count == length.rawValue)
      #expect(try RecoveryPhrase(phrase.text) == phrase)
      #expect(phrase != .generate(length))
    }
  }

  @Test func refusesWrongPhrases() {
    #expect(throws: RecoveryPhrase.Problem.wrongLength) { try RecoveryPhrase("abandon about") }
    #expect(throws: RecoveryPhrase.Problem.unknownWord("bitcoinn")) {
      try RecoveryPhrase(String(repeating: "abandon ", count: 11) + "bitcoinn")
    }
    #expect(throws: RecoveryPhrase.Problem.wrongChecksum) {
      try RecoveryPhrase(String(repeating: "abandon ", count: 12))
    }
  }

  @Test func neverPrintsItsWords() throws {
    let phrase = RecoveryPhrase.generate(.twelve)
    var dumped = ""
    dump(phrase, to: &dumped)
    for text in ["\(phrase)", String(reflecting: phrase), dumped] {
      #expect(!text.contains(phrase.text), "\(text.count)")
      #expect(!text.contains("\(phrase.words[0]) \(phrase.words[1])"))
    }
  }
}

struct NetworkTests {
  /// The identity MINAMOTO publishes at /v1/accounts/capabilities.
  private static let networkID =
    "hash:92BA5E1F9D6327C0CF8591C9F879D9F2F2A87C2B43EFEC86B3717138B6719BD3#FE85"

  private struct FakeTransport: EndpointTransport {
    var replies: [String: HTTPReply] = [:]
    func send(_ request: URLRequest, maximumBytes: Int) async throws -> HTTPReply {
      guard let reply = request.url.flatMap({ replies[$0.path()] }) else { throw URLError(.cannotConnectToHost) }
      return reply
    }
  }

  private func reply(_ text: String, status: Int = 200) -> HTTPReply {
    HTTPReply(status: status, body: Data(text.utf8))
  }

  private func transport(
    networkID: String = networkID, prefix: Int = 753, genesis: String? = networkID,
    paths: String = "{}"
  ) -> FakeTransport {
    var replies = [
      "/v1/accounts/capabilities": reply(
        """
        {"schema_version":1,"network_id":"\(networkID)","network_prefix":\(prefix),\
        "allowed_signing":["ed25519"],"extra":1}
        """
      ),
      "/openapi.json": reply(#"{"paths":\#(paths)}"#),
    ]
    if let genesis {
      replies["/v1/explorer/blocks/1"] = reply(
        #"{"height":1,"prev_block_hash":null,"hash":"\#(genesis)"}"#
      )
    }
    return FakeTransport(replies: replies)
  }

  private let minamoto = WalletConnection(network: .minamoto)
  private let identity = NetworkIdentity(networkID: networkID, prefix: 753)

  @Test func checksHashLiterals() {
    #expect(HashLiteral.hex(Self.networkID)?.hasPrefix("92ba5e1f") == true)
    #expect(HashLiteral.hex(Self.networkID.replacing("#FE85", with: "#FE86")) == nil)
    #expect(HashLiteral.hex(Self.networkID.lowercased()) == nil)
    #expect(HashLiteral.literal(hex: HashLiteral.hex(Self.networkID)!) == Self.networkID)
  }

  @Test func writesNeedBothSourcesThePinAndTheOfficialAddress() async {
    let inspector = EndpointInspector(transport: transport())
    let known = await inspector.inspect(minamoto, expected: identity)
    #expect(known.status == .matched)
    #expect(known.access == .readWrite)

    let first = await inspector.inspect(minamoto, expected: nil)
    #expect(first.status == .unverified)
    #expect(first.provenIdentity == identity)

    let elsewhere = WalletConnection(network: .minamoto, server: URL(string: "https://node.example")!)
    let mirror = await inspector.inspect(elsewhere, expected: identity)
    #expect(mirror.status == .matched)
    #expect(mirror.access == .readOnly)
  }

  @Test func refusesEveryOtherIdentity() async {
    let other = NetworkIdentity(networkID: HashLiteral.literal(hex: String(repeating: "01", count: 32))!, prefix: 753)
    let changed = await EndpointInspector(transport: transport()).inspect(minamoto, expected: other)
    #expect(changed.status == .mismatched)

    let wrongPrefix = await EndpointInspector(transport: transport(prefix: 369))
      .inspect(minamoto, expected: nil)
    #expect(wrongPrefix.status == .mismatched)
    #expect(wrongPrefix.provenIdentity == nil)

    let split = await EndpointInspector(transport: transport(genesis: other.networkID))
      .inspect(minamoto, expected: identity)
    #expect(split.status == .conflicting)

    let noGenesis = await EndpointInspector(transport: transport(genesis: nil))
      .inspect(minamoto, expected: identity)
    #expect(noGenesis.status == .unverified)

    let archived = HashLiteral.literal(
      hex: "cc62233ac63ec4131207a35c28b84d5fb22f0c954bd7b2d0f2edc50541117121"
    )!
    let blocked = await EndpointInspector(transport: transport(networkID: archived, genesis: archived))
      .inspect(minamoto, expected: NetworkIdentity(networkID: archived, prefix: 753))
    #expect(blocked.status == .blocked)
    #expect(blocked.provenIdentity == nil)

    let silent = await EndpointInspector(transport: FakeTransport()).inspect(minamoto, expected: identity)
    #expect(silent.status == .unreachable)
    #expect(silent.access == .offline)
  }

  @Test func aRefusedSecureConnectionIsNotBlamedOnTheInternetConnection() async {
    struct Refusing: EndpointTransport {
      let code: URLError.Code
      func send(_ request: URLRequest, maximumBytes: Int) async throws -> HTTPReply {
        throw URLError(code)
      }
    }
    for code in [URLError.Code.secureConnectionFailed, .serverCertificateUntrusted] {
      let report = await EndpointInspector(transport: Refusing(code: code))
        .inspect(minamoto, expected: identity)
      #expect(report.status == .notSecured)
      #expect(report.access == .offline)
      #expect(WalletError(URLError(code)) == .notSecured)
    }
    #expect(WalletError(URLError(.notConnectedToInternet)) == .offline)
    #expect(WalletError(URLError(.networkConnectionLost)) == .offline)
  }

  @Test func needsEveryOperationOfAWrite() async {
    let paths = """
      {"/v1/fees/quote":{"post":{}},"/v1/pipeline/transactions":{"post":{}},
      "/v1/pipeline/transactions/status":{"get":{}},"/v1/explorer/transactions/{tx}":{"get":{}},
      "/v1/explorer/blocks/{id}":{"get":{}}}
      """
    let report = await EndpointInspector(transport: transport(paths: paths))
      .inspect(minamoto, expected: identity)
    #expect(report.supports(.transfers))
    #expect(!report.supports(.staking))
    let without = await EndpointInspector(transport: transport()).inspect(minamoto, expected: identity)
    #expect(!without.supports(.transfers))
  }

  @Test func acceptsOnlyPlainHTTPSServers() {
    #expect(WalletConnection.server(from: " https://TAIRA.sora.org/ ") == WalletNetwork.taira.server)
    #expect(WalletConnection.server(from: "https://taira.sora.org:443") == WalletNetwork.taira.server)
    for text in [
      "http://taira.sora.org", "https://user@taira.sora.org", "https://taira.sora.org/path",
      "https://taira.sora.org?x=1", "taira.sora.org", "",
    ] {
      #expect(WalletConnection.server(from: text) == nil, "\(text)")
    }
  }
}
