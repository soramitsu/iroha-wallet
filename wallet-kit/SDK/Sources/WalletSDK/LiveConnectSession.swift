import CryptoKit
import Foundation
import IrohaSwift
import WalletCore
import WalletTorii

/// One pairing over the relay. It holds the traffic keys, never the wallet's key, and
/// answers one request at a time. Anything out of order ends it.
actor LiveConnectSession: WalletCore.ConnectSession {
  private struct Waiting {
    let request: ConnectRequest
    let content: Content
  }

  fileprivate enum Content {
    case transaction(UnsignedTransaction)
    case message(domain: String, bytes: Data, RegisteredSigningKey)
  }

  /// Both a pairing and a request wait this long for the person.
  private static let patience: TimeInterval = 120
  private static let maximumFrame = 512 << 10

  nonisolated let offer: ConnectOffer
  private let context: WalletContext
  private let access: LiveAccess
  private let inspector: EndpointInspector
  private let codec: any InstructionCodec
  private let launch: ConnectWalletRequest
  private let client: ConnectClient
  private let ciphertext: Data
  private let keys: ConnectDirectionKeys
  private var nextApp: UInt64 = 2
  private var nextServer: UInt64
  private var nextWallet: UInt64 = 2
  private var isApproved = false
  private var isClosed = false
  private var waiting: Waiting?
  private var isAnswering = false

  // MARK: Pairing

  /// Joins the relay and reads what the app offers. Nothing is signed.
  static func open(
    _ link: ConnectLink, _ context: WalletContext, access: LiveAccess, inspector: EndpointInspector,
    codec: any InstructionCodec, sockets: ConnectWebSocketFactory
  ) async throws -> LiveConnectSession {
    try await verify(context, inspector)
    guard link.matches(context) else { throw ConnectProblem.otherNetwork }
    let launch: ConnectWalletRequest
    do {
      guard let node = URL(string: link.node) else { throw ConnectProblem.invalidLink }
      launch = try ConnectWalletRequest.parse(
        link.text, expectedNetworkID: NetworkId(literal: access.identity(context).networkID),
        baseURL: node
      )
    } catch { throw ConnectProblem.invalidLink }
    let client = ConnectClient(request: try launch.makeWebSocketRequest(), webSocketFactory: sockets)
    await client.start()
    return try await withTaskCancellationHandler {
      do {
        let (open, nextServer) = try await firstOffer(launch, client)
        let sealed = try ConnectCrypto.encapsulate(
          appPublicKey: launch.appPublicKey, sessionID: launch.sessionID
        )
        return try LiveConnectSession(
          link, context, access, inspector, codec, launch, client, open, sealed, nextServer
        )
      } catch {
        await client.close()
        throw error is ConnectProblem ? error : ConnectProblem.broken
      }
    } onCancel: {
      Task { await client.close() }
    }
  }

  private init(
    _ link: ConnectLink, _ context: WalletContext, _ access: LiveAccess,
    _ inspector: EndpointInspector, _ codec: any InstructionCodec, _ launch: ConnectWalletRequest,
    _ client: ConnectClient, _ open: ConnectOpen,
    _ sealed: (walletCiphertext: Data, keys: ConnectDirectionKeys), _ nextServer: UInt64
  ) throws {
    let methods = open.permissions?.methods ?? []
    let domains = open.permissions?.resources ?? []
    guard methods.count <= 16, domains.count <= 64,
      (methods + domains).allSatisfy(OffchainSigning.isReadable)
    else { throw ConnectProblem.broken }
    let name = open.appMetadata?.name?.trimmingCharacters(in: .whitespacesAndNewlines)
    offer = ConnectOffer(
      appName: name.flatMap { OffchainSigning.isReadable($0) ? String($0.prefix(60)) : nil },
      link: link, accountID: context.accountID,
      canRequestTransactions: methods.contains("sign_transaction"),
      messageDomains: methods.contains("sign_raw") ? domains : [],
      expiresAt: .now + Self.patience
    )
    self.context = context
    self.access = access
    self.inspector = inspector
    self.codec = codec
    self.launch = launch
    self.client = client
    ciphertext = sealed.walletCiphertext
    keys = sealed.keys
    self.nextServer = nextServer
  }

  /// The relay may speak first, but the app's first word has to be its offer.
  private static func firstOffer(_ launch: ConnectWalletRequest, _ client: ConnectClient) async throws
    -> (ConnectOpen, nextServer: UInt64)
  {
    var nextServer: UInt64 = 1
    while true {
      let bytes = try await receive(client)
      guard bytes.count <= maximumFrame else { throw ConnectProblem.broken }
      let frame = try ConnectCodec.decode(bytes)
      guard case .control(.serverEvent) = frame.kind else {
        return (try launch.acceptOpen(bytes), nextServer)
      }
      guard frame.sessionID == launch.sessionID, frame.sequence == nextServer else {
        throw ConnectProblem.broken
      }
      nextServer += 1
    }
  }

  private static func receive(_ client: ConnectClient) async throws -> Data {
    do { return try await client.receive() } catch { throw ConnectProblem.lost }
  }

  /// The server has to be the exact one that the wallet pinned, before every signature.
  private static func verify(_ context: WalletContext, _ inspector: EndpointInspector) async throws {
    let report = await inspector.inspect(context.connection, expected: context.identity)
    guard report.access == .readWrite, report.provenIdentity == context.identity else {
      throw WalletError.writesBlocked(report.status)
    }
    guard report.supports(.connect) else { throw WalletError.notOffered }
  }

  func approve() async throws {
    guard !isApproved, !isClosed else { throw ConnectProblem.broken }
    try await Self.verify(context, inspector)
    guard offer.expiresAt > .now else { throw ConnectProblem.expired }
    guard !isApproved, !isClosed else { throw ConnectProblem.broken }
    let publicKey = try ConnectCrypto.accountPublicKeyFrame(
      algorithm: .ed25519, publicKey: context.wallet.publicKey
    )
    let terms = try launch.buildApprovalPreimage(
      walletCiphertext: ciphertext, accountID: context.accountID, accountPublicKey: publicKey,
      permissions: nil, proof: nil
    )
    let approval = ConnectApprove(
      walletCiphertext: ciphertext, accountID: context.accountID, accountPublicKey: publicKey,
      walletSignature: ConnectWalletSignature(
        algorithm: SigningAlgorithm.ed25519.wireName, signature: try access.sign(terms, context)
      )
    )
    let frame = try NetworkScope.with(prefix: context.connection.network.prefix) {
      try launch.prepareApproval(approval)
    }
    isApproved = true
    try await send(frame)
  }

  // MARK: Frames

  func next() async throws -> WalletCore.ConnectEvent {
    while !isClosed {
      do {
        if let event = try await handle(try await Self.receive(client)) { return event }
      } catch {
        if isClosed { break }
        await close()
        throw error is ConnectProblem ? error : ConnectProblem.broken
      }
    }
    return .closed
  }

  private func handle(_ bytes: Data) async throws -> WalletCore.ConnectEvent? {
    let frame = try ConnectCodec.decode(bytes)
    guard isApproved, frame.sessionID == launch.sessionID, frame.direction == .appToWallet else {
      throw ConnectProblem.broken
    }
    if case .control(.serverEvent) = frame.kind {
      guard frame.sequence == nextServer else { throw ConnectProblem.broken }
      nextServer += 1
      return nil
    }
    guard frame.sequence == nextApp else { throw ConnectProblem.broken }
    nextApp += 1
    switch frame.kind {
    case .control(.ping(let ping)):
      let answer = ConnectFrame(
        sessionID: launch.sessionID, direction: .walletToApp, sequence: nextWallet,
        kind: .control(.pong(ConnectPong(nonce: ping.nonce)))
      )
      nextWallet += 1
      try await send(ConnectCodec.encode(answer))
      return nil
    case .control(.close):
      await close()
      return .closed
    case .control:
      throw ConnectProblem.broken
    case .ciphertext:
      let envelope = try ConnectEnvelope.decrypt(frame: frame, symmetricKey: keys.appToWallet)
      guard envelope.sequence == frame.sequence else { throw ConnectProblem.broken }
      return try await admit(envelope.payload, isLarge: bytes.count > Self.maximumFrame)
    }
  }

  private func admit(_ payload: ConnectEnvelopePayload, isLarge: Bool) async throws -> WalletCore.ConnectEvent? {
    let content: Content
    do {
      switch payload {
      case .signRequestTx(let bytes):
        guard waiting == nil else { throw ConnectRefusal.busy }
        guard offer.canRequestTransactions else { throw ConnectRefusal.notAllowed }
        // Only a game settlement may be this large, and Iroha gives the apps no review of one.
        guard !isLarge else { throw ConnectRefusal.unreadableTransaction }
        content = .transaction(try review(bytes))
      case .signRequestRaw(let domain, let bytes):
        guard waiting == nil else { throw ConnectRefusal.busy }
        guard !isLarge, offer.messageDomains.contains(domain) else { throw ConnectRefusal.notAllowed }
        guard OffchainSigning.canSign(under: domain) else { throw ConnectRefusal.unsupportedDomain }
        content = .message(domain: domain, bytes: bytes, try await registeredKey())
      case .controlClose:
        await close()
        return .closed
      default:
        return nil
      }
    } catch let refusal as ConnectRefusal {
      try await refuse(refusal)
      return .refused(refusal)
    }
    guard !isClosed else { return .closed }
    let request = ConnectRequest(content: content.shown, expiresAt: .now + Self.patience)
    waiting = Waiting(request: request, content: content)
    return .request(request)
  }

  private func review(_ bytes: Data) throws -> UnsignedTransaction {
    do {
      return try codec.review(
        bytes, accountID: context.accountID, network: access.identity(context)
      )
    } catch { throw ConnectRefusal.unreadableTransaction }
  }

  /// The key that the ledger holds now, only if it is this wallet's own.
  private func registeredKey() async throws -> RegisteredSigningKey {
    let registered: RegisteredSigningKey?
    do {
      try await Self.verify(context, inspector)
      registered = try await access.reader(context).signingKey(of: context.accountID)
    } catch { throw ConnectRefusal.signingKeyUnavailable }
    guard let registered else { throw ConnectRefusal.noSigningKey }
    guard registered.publicKey == (try access.messageKey(context)) else {
      throw ConnectRefusal.otherSigningKey
    }
    return registered
  }

}

// MARK: Answers

extension LiveConnectSession {
  func answer(_ request: ConnectRequest.ID, approves: Bool) async throws -> ConnectAnswer {
    guard let waiting, waiting.request.id == request, !isAnswering, !isClosed else {
      throw WalletError.contextChanged
    }
    isAnswering = true
    defer {
      isAnswering = false
      self.waiting = nil
    }
    guard waiting.request.expiresAt > .now else {
      try await refuse(code: "REQUEST_EXPIRED", "The person did not answer in time.")
      return .expired
    }
    guard approves else {
      try await refuse(code: "USER_REJECTED", "Rejected by user.")
      return .declined
    }
    let signature: Data
    do {
      signature = try await sign(waiting.content)
    } catch {
      let refusal = error as? ConnectRefusal ?? .failed
      try await refuse(refusal)
      return .refused(refusal)
    }
    let sequence = nextWallet
    nextWallet += 1
    try await send(
      ConnectEnvelopeCodec.encryptSignResultOk(
        sequence: sequence, signature: signature, algorithm: SigningAlgorithm.ed25519.wireName,
        key: keys.walletToApp, sessionID: launch.sessionID, direction: .walletToApp
      )
    )
    return .signed
  }

  /// The person approved this content. It is worked out once more and has to be the same.
  private func sign(_ content: Content) async throws -> Data {
    try await Self.verify(context, inspector)
    switch content {
    case .transaction(let approved):
      guard try review(approved.bytes) == approved, !isClosed else { throw ConnectRefusal.failed }
      return try access.sign(approved.signingHash, context)
    case .message(let domain, let bytes, let approved):
      guard try await registeredKey() == approved else { throw ConnectRefusal.signingKeyChanged }
      guard !isClosed else { throw ConnectRefusal.failed }
      let message = OffchainSigning.message(
        bytes, domain: domain,
        account: try AccountAddress.fromI105(
          context.accountID, expectedPrefix: access.identity(context).prefix
        ).canonicalBytes(),
        network: try NetworkId(literal: access.identity(context).networkID).bytes,
        generation: approved.generation
      )
      return try access.signMessage(message, context)
    }
  }

  private func refuse(_ refusal: ConnectRefusal) async throws {
    try await refuse(code: refusal.rawValue, "The wallet refused this request.")
  }

  private func refuse(code: String, _ text: String) async throws {
    let sequence = nextWallet
    nextWallet += 1
    try await send(
      ConnectEnvelopeCodec.encryptSignResultErr(
        sequence: sequence, code: code, message: text, key: keys.walletToApp,
        sessionID: launch.sessionID, direction: .walletToApp
      )
    )
  }

  private func send(_ frame: Data) async throws {
    guard !isClosed else { throw ConnectProblem.lost }
    do { try await client.send(data: frame) } catch { throw ConnectProblem.lost }
  }

  func close() async {
    guard !isClosed else { return }
    isClosed = true
    waiting = nil
    await client.close()
  }
}

extension LiveConnectSession.Content {
  fileprivate var shown: ConnectRequest.Content {
    switch self {
    case .transaction(let transaction): .transaction(transaction.request)
    case .message(let domain, let bytes, let key):
      .message(.init(domain: domain, bytes: bytes, signingKey: key.publicKey.hexText))
    }
  }
}
