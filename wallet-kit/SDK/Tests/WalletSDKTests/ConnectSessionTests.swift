import CryptoKit
import Foundation
import IrohaSwift
import Testing
import WalletCodec
import WalletCore
import os

@testable import WalletSDK
@testable import WalletTorii

/// Two ends of a relay in memory. This end is the app's.
private final class Relay: ConnectWebSocketTask, @unchecked Sendable {
  private struct State {
    var fromApp: [Data] = []
    var readers: [@Sendable (Result<Data, any Error>) -> Void] = []
    var fromWallet: [Data] = []
    var isClosed = false
  }
  private let state = OSAllocatedUnfairLock(initialState: State())

  func resume() {}

  func send(data: Data, completion: @Sendable @escaping ((any Error)?) -> Void) {
    state.withLock { $0.fromWallet.append(data) }
    completion(nil)
  }

  func receive(completion: @Sendable @escaping (Result<Data, any Error>) -> Void) {
    let next: Result<Data, any Error>? = state.withLock {
      if !$0.fromApp.isEmpty { return .success($0.fromApp.removeFirst()) }
      if $0.isClosed { return .failure(URLError(.networkConnectionLost)) }
      $0.readers.append(completion)
      return nil
    }
    if let next { completion(next) }
  }

  func cancel(closeCode: ConnectCloseCode, reason: Data?) {
    let readers = state.withLock { state in
      defer { state.readers = [] }
      state.isClosed = true
      return state.readers
    }
    for reader in readers { reader(.failure(URLError(.networkConnectionLost))) }
  }

  var isClosed: Bool { state.withLock { $0.isClosed } }

  func say(_ frame: Data) {
    let reader = state.withLock { state -> (@Sendable (Result<Data, any Error>) -> Void)? in
      guard !state.readers.isEmpty else {
        state.fromApp.append(frame)
        return nil
      }
      return state.readers.removeFirst()
    }
    reader?(.success(frame))
  }

  /// What the wallet sent, in order.
  func heard(_ index: Int) async throws -> Data {
    for _ in 0..<2000 {
      if let frame = state.withLock({ $0.fromWallet.count > index ? $0.fromWallet[index] : nil }) {
        return frame
      }
      try await Task.sleep(for: .milliseconds(5))
    }
    throw URLError(.timedOut)
  }
}

/// An app that speaks IrohaConnect as iroha_js does.
private struct App {
  let relay = Relay()
  let keys: ConnectKeyPair
  let nonce = Data(repeating: 2, count: 16)
  let network: NetworkId
  let sessionID: Data

  init() throws {
    keys = try ConnectCrypto.generateKeyPair()
    network = try NetworkId(literal: Payer.genesis)
    sessionID = try ConnectCrypto.deriveSessionID(
      networkID: network, appPublicKey: keys.publicKey, nonce: nonce
    )
  }

  private static func text(_ data: Data) -> String {
    data.base64EncodedString().replacing("+", with: "-").replacing("/", with: "_")
      .replacing("=", with: "")
  }

  func link() throws -> ConnectLink {
    var parts = URLComponents()
    parts.scheme = "iroha"
    parts.host = "connect"
    parts.queryItems = [
      ("app_pk", Self.text(keys.publicKey)), ("network_id", network.literal),
      ("node", "https://taira.sora.org"), ("nonce", Self.text(nonce)),
      ("relay", Self.text(Data(repeating: 8, count: 32))), ("role", "wallet"),
      ("sid", Self.text(sessionID)), ("token", Self.text(Data(repeating: 7, count: 32))), ("v", "1"),
    ].map { URLQueryItem(name: $0.0, value: $0.1) }
    return try ConnectLink(try #require(parts.string))
  }

  func offer(_ methods: [String], _ domains: [String]) throws {
    let open = ConnectOpen(
      appPublicKey: keys.publicKey,
      appMetadata: ConnectAppMetadata(name: "Sora Cars", iconURL: nil, description: nil),
      constraints: ConnectConstraints(networkID: network),
      permissions: ConnectPermissions(methods: methods, resources: domains)
    )
    let frame = ConnectFrame(
      sessionID: sessionID, direction: .appToWallet, sequence: 1, kind: .control(.open(open))
    )
    relay.say(try ConnectCodec.encode(frame, launchNonce: nonce))
  }

  // MARK: Requests

  func ask(_ payload: Data, _ sequence: UInt64, _ traffic: ConnectDirectionKeys) throws {
    var body = Data()
    for field in [Self.number(sequence), payload] {
      body += Self.number(UInt64(field.count)) + field
    }
    // The header up to the length is the same for every envelope.
    let header = try ConnectEnvelopeCodec.encodeSignResultErr(sequence: 1, code: "a", message: "b")
    let envelope = header.prefix(23) + Self.number(UInt64(body.count)) + Self.number(Self.crc(body))
      + Data([0]) + body
    relay.say(
      try ConnectEnvelopeCodec.encryptEnvelope(
        Data(envelope), key: traffic.appToWallet, sessionID: sessionID, direction: .appToWallet
      )
    )
  }

  static func message(_ domain: String, _ bytes: Data) -> Data {
    Data([1, 0, 0, 0]) + field(field(Data(domain.utf8))) + field(field(bytes))
  }

  static func transaction(_ bytes: Data) -> Data { Data([2, 0, 0, 0]) + field(field(bytes)) }

  private static func field(_ bytes: Data) -> Data { number(UInt64(bytes.count)) + bytes }

  private static func number(_ number: UInt64) -> Data {
    withUnsafeBytes(of: number.littleEndian) { Data($0) }
  }

  private static func crc(_ bytes: Data) -> UInt64 {
    ~bytes.reduce(UInt64.max) { crc, byte in
      (0..<8).reduce(crc ^ UInt64(byte)) { crc, _ in
        crc & 1 == 0 ? crc >> 1 : (crc >> 1) ^ 0xc96c_5795_d787_0f42
      }
    }
  }
}

struct ConnectSessionTests {
  private let payer: Payer
  private let app: App

  init() throws {
    payer = try Payer()
    app = try App()
  }

  /// The wallet's own key for messages, as the ledger would list it.
  private var messageKey: Data {
    get throws {
      try OffchainSigning.key(from: payer.vault.signingKey(of: payer.context.wallet.id))
        .publicKey.rawRepresentation
    }
  }

  private func service(registered: Data?) -> LiveWalletService {
    let account = payer.context.accountID
    let configuration = FakeTorii.configuration { request in
      switch request.path {
      case "/v1/accounts/\(account)/signing-key":
        guard let registered else { return .json(#"{"code":"not_found","message":""}"#, status: 404) }
        return .json(
          #"{"public_key":"ed0120\#(registered.hexText.uppercased())","generation":4}"#
        )
      case let path: return .identity(path, operations: .connect) ?? .json("{}", status: 404)
      }
    }
    let relay = app.relay
    return LiveWalletService(
      vault: payer.vault, configuration: configuration,
      sockets: ConnectWebSocketFactory { _ in relay }
    )
  }

  /// Pairs and returns the keys that the app worked out for itself.
  private func pair(_ session: any WalletCore.ConnectSession) async throws -> ConnectDirectionKeys {
    try await session.approve()
    let frame = try ConnectCodec.decode(try await app.relay.heard(0))
    guard case .control(.approve(let approval)) = frame.kind else { throw URLError(.badServerResponse) }
    #expect(approval.accountID == payer.context.accountID)
    try ConnectCrypto.verifyApprovalSignature(
      networkID: app.network, sessionID: app.sessionID, appPublicKey: app.keys.publicKey,
      walletCiphertext: approval.walletCiphertext, accountID: approval.accountID,
      accountPublicKey: approval.accountPublicKey, permissions: nil, proof: nil,
      relayAuthHash: ConnectCrypto.relayAuthHash(
        sessionID: app.sessionID,
        relayToken: Data(repeating: 8, count: 32).base64EncodedString().replacing("=", with: "")
      ),
      walletSignature: approval.walletSignature
    )
    return try ConnectCrypto.decapsulate(
      privateKey: app.keys.privateKey, walletCiphertext: approval.walletCiphertext,
      sessionID: app.sessionID
    )
  }

  private func answer(_ index: Int, _ keys: ConnectDirectionKeys) async throws -> ConnectEnvelopePayload {
    let frame = try ConnectCodec.decode(try await app.relay.heard(index))
    return try ConnectEnvelope.decrypt(frame: frame, symmetricKey: keys.walletToApp).payload
  }

  private func request(_ event: WalletCore.ConnectEvent) throws -> ConnectRequest {
    guard case .request(let request) = event else { throw URLError(.badServerResponse) }
    return request
  }

  @Test func pairsAndSignsAReviewedTransaction() async throws {
    try app.offer(["sign_transaction"], [])
    let session = try await service(registered: nil).connect(to: app.link(), payer.context)
    #expect(session.offer.appName == "Sora Cars")
    #expect(session.offer.canRequestTransactions)
    let keys = try await pair(session)

    let builder = TransactionBuilder(
      codec: IrohaCodec(), accountID: payer.context.accountID, network: Payer.identity
    )
    let plan = ActionPlan(
      action: payer.transfer(), instructions: [payer.instruction], metadata: ["memo": "Thanks"]
    )
    let bytes = try builder.draft(plan, at: .now).unsigned.bytes
    try app.ask(App.transaction(bytes), 2, keys)
    let request = try request(try await session.next())
    guard case .transaction(let shown) = request.content else {
      return #expect(Bool(false), "not a transaction")
    }
    #expect(shown.instructions == [payer.instruction])
    #expect(try await session.answer(request.id, approves: true) == .signed)

    guard case .signResultOk(let signature) = try await answer(1, keys) else {
      return #expect(Bool(false), "no signature")
    }
    let key = try Curve25519.Signing.PublicKey(rawRepresentation: payer.context.wallet.publicKey)
    #expect(key.isValidSignature(signature.signature, for: Blake2b.marked(bytes)))
    // An approval is spent with its request.
    await #expect(throws: WalletError.contextChanged) {
      try await session.answer(request.id, approves: true)
    }
    await session.close()
    #expect(app.relay.isClosed)
  }

  @Test func signsMessagesWithTheRegisteredKeyOnly() async throws {
    try app.offer(["sign_raw"], ["sora-cars/login"])
    let session = try await service(registered: messageKey).connect(to: app.link(), payer.context)
    let keys = try await pair(session)
    try app.ask(App.message("sora-cars/login", Data("hello".utf8)), 2, keys)
    let request = try request(try await session.next())
    #expect(try await session.answer(request.id, approves: true) == .signed)
    guard case .signResultOk(let signature) = try await answer(1, keys) else {
      return #expect(Bool(false), "no signature")
    }
    let message = OffchainSigning.message(
      Data("hello".utf8), domain: "sora-cars/login",
      account: try AccountAddress.fromI105(payer.context.accountID, expectedPrefix: 369)
        .canonicalBytes(),
      network: app.network.bytes, generation: 4
    )
    let key = try Curve25519.Signing.PublicKey(rawRepresentation: messageKey)
    #expect(key.isValidSignature(signature.signature, for: message))

    // Another domain, and a transaction that was never allowed.
    try app.ask(App.message("other", Data("hello".utf8)), 3, keys)
    #expect(try await session.next() == .refused(.notAllowed))
    try app.ask(App.transaction(Data([1, 2, 3])), 4, keys)
    #expect(try await session.next() == .refused(.notAllowed))
    await session.close()
  }

  @Test func refusesWithoutAsking() async throws {
    try app.offer(["sign_transaction", "sign_raw"], ["sora-cars/login"])
    let session = try await service(registered: Data(repeating: 9, count: 32))
      .connect(to: app.link(), payer.context)
    let keys = try await pair(session)
    try app.ask(App.message("sora-cars/login", Data("hello".utf8)), 2, keys)
    #expect(try await session.next() == .refused(.otherSigningKey))
    guard case .signResultErr(let code, _) = try await answer(1, keys) else {
      return #expect(Bool(false), "no refusal")
    }
    #expect(code == "SIGNING_KEY_MISMATCH")
    try app.ask(App.transaction(Data([1, 2, 3])), 3, keys)
    #expect(try await session.next() == .refused(.unreadableTransaction))
    let used = payer.vault.keyUses
    // A repeated number means that somebody replays, so the session ends.
    try app.ask(App.transaction(Data([1, 2, 3])), 3, keys)
    await #expect(throws: ConnectProblem.broken) { try await session.next() }
    #expect(app.relay.isClosed)
    #expect(payer.vault.keyUses == used)
  }

  @Test func contactsNoRelayForAnotherNetwork() async throws {
    let context = WalletContext(
      wallet: payer.context.wallet, accountID: payer.context.accountID,
      connection: WalletConnection(network: .taira),
      identity: NetworkIdentity(
        networkID: HashLiteral.literal(hex: String(repeating: "cd", count: 32))!, prefix: 369
      )
    )
    await #expect(throws: (any Error).self) {
      try await service(registered: nil).connect(to: app.link(), context)
    }
    #expect(payer.vault.keyUses == 0)
  }
}
