import Foundation
import Testing
import WalletSample

@testable import WalletCore

enum SampleContext {
  static func make() -> WalletContext {
    let wallet = SampleData.vault().wallets()[0]
    let accountID = (try? SampleService().accountID(for: wallet.publicKey, on: .taira)) ?? ""
    return WalletContext(
      wallet: wallet, accountID: accountID, connection: WalletConnection(network: .taira),
      identity: SampleService.identity
    )
  }
}

struct HashTests {
  /// BLAKE2b with 32 bytes, with Iroha's mark on the last bit.
  @Test func matchesBlake2b() {
    #expect(
      Blake2b.marked(Data("abc".utf8)).hexText
        == "bddd813c634239723171ef3fee98579b94964e3bb1cb3e427262c8c068d52319"
    )
    #expect(
      Blake2b.marked(Data("sub_demo$subscriptions.universal".utf8)).hexText
        == "7c7a674501247757910793af7d5e6c9abc4b787d0b8c2dab81d52c2e443f9961"
    )
    // The end of a block of 128 bytes is where an implementation can go wrong.
    let hashes = [127, 128, 129, 256].map { Blake2b.marked(Data(repeating: 7, count: $0)).hexText }
    #expect(hashes == Self.reference)
  }

  /// Python: hashlib.blake2b(b"\x07" * n, digest_size=32), last byte | 1.
  private static let reference = [
    "49149511630effba193dcce8e3b84cc473bfdab33692ce9e61500e7b24e4415d",
    "332f1f712b03a6a6f6c28db7d96c62f170744119ab0f831b9e0d80f800e3aad7",
    "a04de7247309966b2b2afc367838071ea523f897e6a405286f2b5627032a8deb",
    "b49f21d17acf05b322ebbc2983fdfcc3fe1f77d80c122dca03806a8163f0416b",
  ]
}

struct ConnectLinkTests {
  private let context = SampleContext.make()

  @Test func readsTheAppsLink() throws {
    let link = try ConnectLink(SampleConnectSession.link(for: context))
    #expect(link.matches(context))
    #expect(link.node == "https://taira.sora.org")
    let other = link.text.replacingOccurrences(of: "https://taira", with: "https://other")
    #expect(try !ConnectLink(other).matches(context))
    let old = "irohaconnect:" + link.text.dropFirst(6)
    #expect(try ConnectLink(old) == link)
  }

  @Test func refusesOtherLinks() {
    let link = SampleConnectSession.link(for: context)
    let wrong = [
      "", "iroha://connect", link + "&extra=1", link + "&sid=again",
      link.replacingOccurrences(of: "role=wallet", with: "role=app"),
      link.replacingOccurrences(of: "v=1", with: "v=2"),
      link.replacingOccurrences(of: "iroha://connect", with: "https://connect"),
      link.replacingOccurrences(of: "iroha://connect", with: "iroha://kaigi"),
    ]
    for text in wrong { #expect(throws: ConnectProblem.invalidLink, "\(text)") { try ConnectLink(text) } }
  }
}

struct RequestReadingTests {
  @Test func showsEveryValueEvenEmptyOnes() {
    let value: JSONValue = [
      "Transfer": ["Asset": ["object": "5", "list": ["a", .null], "none": [], "more": [:]]]
    ]
    let (name, fields) = value.namedFields
    #expect(name == "Transfer · Asset")
    #expect(
      fields.leaves.map { "\($0.path)=\($0.text)" }
        == ["list.1=a", "list.2=null", "more={}", "none=[]", "object=5"]
    )
  }

  @Test func showsWhatATextHides() {
    #expect(JSONValue.string("a\u{202E}b\n").leaves[0].text == "a\\u{202e}b\\u{a}")
    func message(_ bytes: Data) -> String? {
      ConnectRequest.Message(domain: "d", bytes: bytes, signingKey: "k").readableText
    }
    #expect(message(Data("Hello\nthere".utf8)) == "Hello\nthere")
    #expect(message(Data("a\u{200B}b".utf8)) == nil)
    #expect(message(Data([0xEF, 0xBB, 0xBF, 0x61])) == nil)
    #expect(message(Data([0xFF])) == nil)
  }
}

@MainActor
struct ConnectModelTests {
  private let context = SampleContext.make()

  private func until(_ condition: () -> Bool) async {
    for _ in 0..<1000 where !condition() { try? await Task.sleep(for: .milliseconds(5)) }
  }

  private func connected(_ scenario: SampleService.Scenario = .normal) async -> ConnectModel {
    let connect = ConnectModel(service: SampleService(scenario))
    connect.open(SampleConnectSession.link(for: context), context)
    await connect.connect(context)
    await connect.approve()
    return connect
  }

  @Test func asksForThePairingAndForEachRequest() async {
    let connect = await connected()
    await until { connect.request != nil }
    guard case .connected(let offer) = connect.phase else { return #expect(Bool(false), "no app") }
    #expect(offer.appName == "Sakura Market")
    await connect.answer(approves: false)
    #expect(connect.request == nil)
    #expect(connect.lastAnswer == .declined)
    connect.close()
    #expect(connect.phase == .idle)
  }

  @Test func contactsNobodyForAnotherNetwork() async {
    let connect = ConnectModel(service: SampleService())
    let link = SampleConnectSession.link(for: context)
      .replacingOccurrences(of: "https://taira", with: "https://other")
    connect.open(link, context)
    #expect(connect.problem == .otherNetwork)
    await connect.connect(context)
    guard case .linked = connect.phase else { return #expect(Bool(false), "it connected") }
  }

  @Test func saysWhenThereIsNoConnection() async {
    let connect = await connected(.offline)
    #expect(connect.phase == .idle)
    #expect(connect.error == .offline)
    connect.open("nonsense", context)
    #expect(connect.problem == .invalidLink)
  }
}
