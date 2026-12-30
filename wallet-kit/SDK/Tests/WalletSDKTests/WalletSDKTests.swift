import Foundation
import Testing
import WalletCodec
import WalletCore
import os

@testable import IrohaSwift
@testable import WalletSDK

struct Vector: Decodable {
  let phrase, publicKeyHex, taira, minamoto: String

  static let all: [Vector] = {
    let url = Bundle.module.url(forResource: "account-vectors", withExtension: "json")
    let data = url.flatMap { try? Data(contentsOf: $0) } ?? Data()
    return (try? JSONDecoder().decode([Vector].self, from: data)) ?? []
  }()
}

/// A vault that counts how often a key leaves it.
final class CountingVault: WalletVault {
  private let vault = MemoryVault()
  private let uses = OSAllocatedUnfairLock(initialState: 0)
  var keyUses: Int { uses.withLock { $0 } }

  func wallets() -> [SavedWallet] { vault.wallets() }
  func add(_ wallet: SavedWallet, signingKey: Data) throws {
    try vault.add(wallet, signingKey: signingKey)
  }
  func signingKey(of id: UUID) throws -> Data {
    uses.withLock { $0 += 1 }
    return try vault.signingKey(of: id)
  }
}

struct Payer {
  let vault = CountingVault()
  let context: WalletContext
  let recipient = Vector.all[1].taira

  init(_ network: WalletNetwork = .taira, identity: NetworkIdentity? = Payer.identity) throws {
    let vector = Vector.all[0]
    let phrase = try RecoveryPhrase(vector.phrase)
    let wallet = SavedWallet(name: "Test", publicKey: try phrase.publicKey())
    try vault.add(wallet, signingKey: phrase.signingKey())
    context = WalletContext(
      wallet: wallet, accountID: network == .taira ? vector.taira : vector.minamoto,
      connection: WalletConnection(network: network), identity: identity
    )
  }

  static let genesis = HashLiteral.literal(hex: String(repeating: "5b", count: 32))!
  static let identity = NetworkIdentity(networkID: genesis, prefix: 369)

  var instruction: JSONValue {
    [
      "Transfer": [
        "Asset": [
          "source": .string("\(AssetID.xor)#\(context.accountID)"), "object": "120.5",
          "destination": .string(recipient),
        ]
      ]
    ]
  }

  func transfer(memo: String? = "Thanks") -> WalletAction {
    .transfer(
      .init(
        assetID: AssetID.xor, recipient: recipient, amount: TokenAmount(canonical: "120.5")!,
        memo: memo
      )
    )
  }
}

struct InstructionTests {
  /// The desktop's own bytes, through the encoder of this platform.
  @Test func encodesEveryInstructionOfTheDesktop() throws {
    let url = Bundle.module.url(forResource: "instruction-vectors", withExtension: "json")
    let file = try JSONDecoder().decode(JSONValue.self, from: Data(contentsOf: #require(url)))
    let vectors = try #require(file["instructions"]?.object)
    #expect(vectors.count > 20)
    let codec = IrohaCodec()
    for (name, vector) in vectors {
      let frame = try codec.encode(#require(vector["json"]), prefix: 369)
      #expect(vector["wireId"] == .string(frame.wireID), "\(name)")
      #expect(vector["frameHex"] == .string(frame.bytes.hexText), "\(name)")
    }
  }
}

struct IdentityTests {
  @Test func givesTheAccountsOfTheOtherApps() throws {
    let service = LiveWalletService(vault: MemoryVault())
    #expect(!Vector.all.isEmpty)
    for vector in Vector.all {
      let key = try RecoveryPhrase(vector.phrase).publicKey()
      #expect(key.hexText == vector.publicKeyHex)
      #expect(try service.accountID(for: key, on: .taira) == vector.taira)
      #expect(try service.accountID(for: key, on: .minamoto) == vector.minamoto)
    }
  }

  @Test func takesOnlyExactAccountIDsOfTheNetwork() throws {
    let service = LiveWalletService(vault: MemoryVault())
    let id = Vector.all[0].taira
    try service.checkAccountID(id, on: .taira)
    for wrong in [Vector.all[0].minamoto, id + "x", " " + id, "", "alice@wonderland"] {
      #expect(throws: WalletError.invalidAccountID) {
        try service.checkAccountID(wrong, on: .taira)
      }
    }
  }

  @Test func signsNothingWithoutAProvenNetwork() async throws {
    let payer = try Payer(identity: nil)
    let service = LiveWalletService(
      vault: payer.vault, configuration: FakeTorii.configuration { _ in .json("{}") }
    )
    await #expect(throws: WalletError.writesBlocked(.unverified)) {
      try await service.holdings(payer.context)
    }
    #expect(payer.vault.keyUses == 0)
  }
}

struct PaymentCodeTests {
  /// The codes that every Iroha SDK must read and write alike.
  private struct Shared: Decodable {
    struct Valid: Decodable {
      let name: String
      let fields: [String: String]
      let digits: String
    }
    struct Invalid: Decodable {
      let name: String
      let digits: String
    }
    let networkId: String
    let chainDiscriminant: UInt16
    let accountId: String
    let valid: [Valid]
    let invalid: [Invalid]

    static func load() throws -> Shared {
      var root = URL(filePath: #filePath).resolvingSymlinksInPath()
      for _ in 0..<5 { root.deleteLastPathComponent() }
      let file = root.appending(path: "iroha/fixtures/sdk/payment_qr_v1.json")
      return try JSONDecoder().decode(Shared.self, from: Data(contentsOf: file))
    }
  }

  @Test func readsAndWritesTheCodesOfEverySDK() throws {
    let shared = try Shared.load()
    let payer = try Payer(identity: NetworkIdentity(networkID: shared.networkId, prefix: 369))
    let service = LiveWalletService(vault: payer.vault)
    #expect(shared.chainDiscriminant == 369)
    #expect(shared.valid.count >= 7)
    for row in shared.valid {
      let request = PaymentRequest(
        accountID: shared.accountId, assetID: row.fields["assetDefinitionId"],
        amount: row.fields["amount"].flatMap(TokenAmount.init(canonical:)),
        note: row.fields["description"]
      )
      #expect(try service.paymentCode(request, payer.context) == row.digits, "\(row.name)")
      #expect(try service.readPaymentCode(row.digits, payer.context) == request, "\(row.name)")
    }
    for row in shared.invalid {
      #expect(throws: WalletError.self, "\(row.name)") {
        try service.readPaymentCode(row.digits, payer.context)
      }
    }
  }

  @Test func readsNoCodeOfAnotherNetwork() throws {
    let payer = try Payer()
    let service = LiveWalletService(vault: payer.vault)
    let request = PaymentRequest(
      accountID: payer.recipient, assetID: AssetID.xor, amount: TokenAmount("12.5"), note: "喫茶店"
    )
    let code = try service.paymentCode(request, payer.context)
    #expect(PaymentRequest.isCode(code))
    #expect(try service.readPaymentCode("\(code)\n", payer.context) == request)
    #expect(throws: WalletError.unreadableCode) {
      try service.readPaymentCode(String(code.dropLast(5)), payer.context)
    }

    let reset = NetworkIdentity(
      networkID: HashLiteral.literal(hex: String(repeating: "7d", count: 32))!, prefix: 369
    )
    #expect(throws: WalletError.codeNotFor(.taira)) {
      try service.readPaymentCode(code, Payer(identity: reset).context)
    }
    // Without a proven network there is nothing that a code may belong to.
    let unproven = try Payer(identity: nil).context
    #expect(throws: WalletError.writesBlocked(.unverified)) {
      try service.readPaymentCode(code, unproven)
    }
    #expect(throws: WalletError.writesBlocked(.unverified)) {
      try service.paymentCode(request, unproven)
    }
    // The plain address needs no network, so it always works.
    let address = PaymentRequest(accountID: payer.recipient)
    #expect(try service.paymentCode(address, unproven) == payer.recipient)
    #expect(try service.readPaymentCode(payer.recipient, unproven) == address)
    #expect(throws: WalletError.invalidAccountID) {
      try service.readPaymentCode(Vector.all[1].minamoto, payer.context)
    }
  }
}

struct DriverTests {
  private func driver(_ payer: Payer) -> LiveDriver {
    let access = LiveAccess(vault: payer.vault, configuration: FakeTorii.configuration { _ in .json("{}") })
    return LiveDriver(
      access: access, inspector: EndpointInspector(transport: access.transport), codec: IrohaCodec()
    )
  }

  private func quote(_ maximum: String = "0.0021") throws -> FeeQuote {
    let limit = try FeeChargeLimit(kind: .nexus, assetDefinitionId: AssetID.xor, maxAmount: maximum)
    let intent = FeePaymentIntent.authority(chargeLimits: [limit], gasLimit: nil)
    return FeeQuote(terms: try intent.canonicalJSONData(), fees: [], nextBlock: 1)
  }

  @Test func draftsWithoutTheWalletsKeyAndSignsExactlyThat() async throws {
    let payer = try Payer()
    let driver = driver(payer)
    for memo in ["Thanks", nil] {
      let before = payer.vault.keyUses
      let draft = try await driver.draft(payer.transfer(memo: memo), payer.context, at: .now)
      #expect(payer.vault.keyUses == before)
      #expect(draft.unsigned.payload["authority"] == .string(payer.context.accountID))
      #expect(draft.unsigned.instructions == [payer.instruction])

      let (signed, hash) = try driver.sign(draft, quote(), payer.context)
      #expect(payer.vault.keyUses == before + 1)
      #expect(try ToriiClient.externalIntentHash(canonicalV1: signed.norito) == hash)
    }
  }

  /// The SDK has its own builder for a payment. Both must give the same bytes.
  @Test func signsTheHashThatTheSDKWorksOut() async throws {
    let payer = try Payer()
    let draft = try await driver(payer).draft(payer.transfer(), payer.context, at: .now)
    #expect(
      draft.unsigned.signingHash
        == InstructionTransactionV1.signingMessage(payload: draft.unsigned.bytes)
    )
  }

  @Test func refusesATransactionWithAnotherPlan() async throws {
    let payer = try Payer()
    let driver = driver(payer)
    let draft = try await driver.draft(payer.transfer(), payer.context, at: .now)
    let other = try await driver.draft(payer.transfer(memo: "Other"), payer.context, at: .now)
    let someoneElse = try Payer(identity: NetworkIdentity(
      networkID: HashLiteral.literal(hex: String(repeating: "cd", count: 32))!, prefix: 369
    ))
    let uses = payer.vault.keyUses
    #expect(throws: (any Error).self) { try driver.sign(draft, quote("-1"), payer.context) }
    #expect(draft.unsigned.signingHash != other.unsigned.signingHash)
    let elsewhere = try await self.driver(someoneElse)
      .draft(someoneElse.transfer(), someoneElse.context, at: .now)
    #expect(elsewhere.unsigned.signingHash != draft.unsigned.signingHash)
    #expect(payer.vault.keyUses == uses)
  }
}

struct PaymentTests {
  /// A TAIRA made up for one payment. It keeps what it was asked.
  private final class Ledger: Sendable {
    let requests = OSAllocatedUnfairLock<[FakeTorii.Request]>(initialState: [])
    let payer: Payer
    let answersSubmission: Bool

    init(_ payer: Payer, answersSubmission: Bool = true) {
      self.payer = payer
      self.answersSubmission = answersSubmission
    }

    func asked(_ path: String) -> [FakeTorii.Request] {
      requests.withLock { $0.filter { $0.path == path } }
    }

    var service: LiveWalletService {
      LiveWalletService(
        vault: payer.vault, configuration: FakeTorii.configuration { self.answer($0) },
        finalityChecks: 1
      )
    }

    private func answer(_ request: FakeTorii.Request) -> FakeTorii.Answer {
      requests.withLock { $0.append(request) }
      let submitted = asked("/v1/pipeline/transactions").first?.body
      let hash = submitted.flatMap { try? ToriiClient.externalIntentHash(canonicalV1: $0) } ?? ""
      let literal = HashLiteral.literal(hex: hash) ?? ""
      let genesis = Payer.genesis
      if let answer = FakeTorii.Answer.identity(request.path, operations: .transfers) { return answer }
      switch request.path {
      case "/v1/aliases/resolve":
        guard String(data: request.body, encoding: .utf8)?.contains("hana@universal") == true
        else { return .json("{}", status: 404) }
        return .json(
          #"{"alias":"hana@universal","account_id":"\#(payer.recipient)","index":0,"source":"on_chain"}"#
        )
      case "/v1/fees/quote":
        let account = payer.context.accountID
        let kind = #"{"kind":"nexus","value":null}"#
        let charge = #"{"kind":\#(kind),"asset_definition_id":"\#(AssetID.xor)","max_amount":"0.0021"}"#
        return .json(
          """
          {"intent":{"payer":"authority","value":{"charge_limits":[\(charge)],"gas_limit":null}},\
          "observation":{"ledger_time_ms":1,"next_block_height":1,"route_dataspace_id":0},\
          "components":[\(charge)],"capacities":[],\
          "decision":{"status":"accepted","value":{"debit_source":\
          {"kind":"account","value":"\(account)"},"program_revision":null}}}
          """
        )
      case "/v1/node/capabilities":
        return .json(
          """
          {"abi_version":1,"data_model_version":\(ToriiNodeCapabilities.expectedDataModelVersion),\
          "signed_transaction_schema_hash_hex":\
          "\(ToriiNodeCapabilities.expectedSignedTransactionSchemaHashHex)"}
          """
        )
      case "/v1/pipeline/transactions":
        guard answersSubmission else { return .json("{}", status: 502) }
        let headers = ["x-iroha-entrypoint-hash": hash, "x-iroha-signed-transaction-hash": hash]
        return FakeTorii.Answer(status: 202, headers: headers)
      case "/v1/pipeline/transactions/status":
        return .json(
          """
          {"hash":"\(hash)","scope":"global","resolved_from":"state",\
          "status":{"kind":"Applied","block_height":9}}
          """
        )
      case "/v1/explorer/transactions/\(hash)":
        return .json(
          #"{"hash":"\#(literal)","block":9,"status":"Committed","rejection_reason":null}"#
        )
      case "/v1/explorer/blocks/9":
        return .json(
          """
          {"hash":"\(literal)","height":9,"created_at":"2026-12-31T00:00:00Z",\
          "prev_block_hash":"\(genesis)","transactions_hash":"\(literal)",\
          "transactions_rejected":0,"transactions_total":1}
          """
        )
      default: return .json("{}", status: 404)
      }
    }
  }

  private func object(_ data: Data) throws -> [String: Any] {
    try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
  }

  @Test func paysOnlyAfterApprovalAndShowsTheBlock() async throws {
    let payer = try Payer()
    let ledger = Ledger(payer)
    let service = ledger.service

    let review = try await service.prepare(payer.transfer(), payer.context)
    #expect(review.fees.map(\.maximum) == [AssetAmount(AssetID.xor, TokenAmount(canonical: "0.0021")!)])
    #expect(ledger.asked("/v1/pipeline/transactions").isEmpty)
    let question = try #require(ledger.asked("/v1/fees/quote").first)
    let payload = try #require(try object(question.body)["payload"] as? [String: Any])
    #expect(payload["authority"] as? String == payer.context.accountID)
    #expect(payload["metadata"] as? [String: String] == ["memo": "Thanks"])
    #expect(question.headers.keys.contains { $0.lowercased() == "x-iroha-public-key" })

    let outcome = try await service.confirm(review.id, payer.context)
    let sent = try #require(ledger.asked("/v1/pipeline/transactions").first)
    #expect(ledger.asked("/v1/pipeline/transactions").count == 1)
    let hash = try ToriiClient.externalIntentHash(canonicalV1: sent.body)
    #expect(outcome == .finalized(hash: hash, height: 9))
  }

  @Test func findsTheAccountOfANameWithASignedRequest() async throws {
    let payer = try Payer()
    let ledger = Ledger(payer)
    let service = ledger.service
    #expect(try await service.resolveAlias("hana@universal", payer.context) == payer.recipient)
    let asked = try #require(ledger.asked("/v1/aliases/resolve").first)
    let signed = asked.headers.keys.map { $0.lowercased() }
    #expect(signed.contains("x-iroha-public-key"))
    #expect(signed.contains("x-iroha-signature"))
    await #expect(throws: WalletError.aliasNotFound) {
      try await service.resolveAlias("nobody@universal", payer.context)
    }
    await #expect(throws: WalletError.aliasNotFound) {
      try await service.resolveAlias("not a name", payer.context)
    }
    #expect(ledger.asked("/v1/aliases/resolve").count == 2)
  }

  @Test func looksForTheTransactionWhenTheAnswerIsLost() async throws {
    let payer = try Payer()
    let ledger = Ledger(payer, answersSubmission: false)
    let service = ledger.service
    let review = try await service.prepare(payer.transfer(), payer.context)
    let outcome = try await service.confirm(review.id, payer.context)
    let sent = try #require(ledger.asked("/v1/pipeline/transactions").first)
    let hash = try ToriiClient.externalIntentHash(canonicalV1: sent.body)
    #expect(outcome == .finalized(hash: hash, height: 9))
    #expect(ledger.asked("/v1/pipeline/transactions").count == 1)
    #expect(!ledger.asked("/v1/pipeline/transactions/status").isEmpty)
  }

  @Test func writesOnlyWhatTheServerOffers() async throws {
    let payer = try Payer()
    let ledger = Ledger(payer)
    let service = ledger.service
    #expect(service.supportedActions == Set(WalletAction.Kind.allCases))
    await #expect(throws: WalletError.notOffered) {
      try await service.prepare(
        .releaseCitizenship(assetID: AssetID.xor, amount: TokenAmount(canonical: "1")!),
        payer.context
      )
    }
    #expect(ledger.asked("/v1/fees/quote").isEmpty)
  }
}
