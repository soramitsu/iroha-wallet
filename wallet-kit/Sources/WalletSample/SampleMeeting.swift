import Foundation
import WalletCore

/// A meeting that nobody holds, and an app that does not exist.
public enum SampleMeeting {
  public static let host = KaigiHost(accountID: SampleData.people[0])

  static func record() throws -> KaigiRecord {
    let room = try host.room(
      named: "Hana Mori", title: "Tea and planning", startsAt: nil, offer: "v=0 sample"
    )
    return KaigiRecord(
      callID: room.callID, title: room.title, hostID: SampleData.people[0], status: .active,
      isPublic: true, createdAt: .now.addingTimeInterval(-600), startsAt: nil,
      expiresAt: .now.addingTimeInterval(85_800), metadata: room.metadata
    )
  }
}

/// The one call on the sample ledger. Nobody answers it unless a test does.
public final class SampleCalls: @unchecked Sendable {
  private let lock = NSLock()
  private var kept: (record: KaigiRecord?, signals: [KaigiSignal]) = (try? SampleMeeting.record(), [])

  public var record: KaigiRecord? {
    get { lock.withLock { kept.record } }
    set { lock.withLock { kept.record = newValue } }
  }

  public var signals: [KaigiSignal] {
    get { lock.withLock { kept.signals } }
    set { lock.withLock { kept.signals = newValue } }
  }
}

/// Plays a call without a camera, a microphone or a network.
@MainActor
public final class SampleMedia: KaigiMedia {
  public var onState: ((KaigiMediaState) -> Void)?
  private var state = KaigiMediaState() { didSet { onState?(state) } }

  public init() {}

  public func offer() async throws -> String {
    state = KaigiMediaState(connection: "new")
    return "v=0 sample"
  }

  public func answer(to offer: String) async throws -> String {
    state = KaigiMediaState(connection: "connected")
    return "v=0 sample"
  }

  public func accept(_ answer: String) async throws { state = KaigiMediaState(connection: "connected") }

  public func setMicrophone(_ isOn: Bool) async throws { change(microphone: isOn, camera: state.camera) }
  public func setCamera(_ isOn: Bool) async throws { change(microphone: state.microphone, camera: isOn) }
  public func flipCamera() async throws {}
  public func hangUp() { state = KaigiMediaState() }

  private func change(microphone: Bool, camera: Bool) {
    state = KaigiMediaState(connection: state.connection, microphone: microphone, camera: camera)
  }
}

/// Asks for one signature after it is approved, then stays quiet.
public actor SampleConnectSession: ConnectSession {
  public nonisolated let offer: ConnectOffer
  private let request: ConnectRequest
  private var hasAsked = false
  private var isClosed = false
  public private(set) var answers: [Bool] = []

  init(_ link: ConnectLink, _ context: WalletContext) {
    offer = ConnectOffer(
      appName: "Sakura Market", link: link, accountID: context.accountID,
      canRequestTransactions: true, messageDomains: ["sakura-market/login"],
      expiresAt: .now + 120
    )
    let amount: JSONValue = [
      "source": .string("\(AssetID.xor)#\(context.accountID)"), "object": "25",
      "destination": .string(SampleData.people[1]),
    ]
    request = ConnectRequest(
      content: .transaction(
        .init(
          hash: String(repeating: "5a", count: 32), size: 412,
          payload: [
            "authority": .string(context.accountID), "creation_time_ms": 1_798_675_200_000,
            "domain": ["kind": "network", "value": .string(context.identity?.networkID ?? "")],
            "fee_payment": [
              "payer": "authority",
              "value": ["charge_limits": [], "gas_limit": .null],
            ],
            "metadata": [:], "nonce": .null, "time_to_live_ms": 300_000, "attachments": .null,
          ],
          instructions: [["Transfer": ["Asset": amount]]]
        )
      ),
      expiresAt: .now + 120
    )
  }

  public static func link(for context: WalletContext) -> String {
    var parts = URLComponents()
    parts.scheme = "iroha"
    parts.host = "connect"
    parts.queryItems = [
      "sid": "c2FtcGxlLXNhbXBsZS1zYW1wbGUtc2FtcGxlLXNhbXA", "network_id": context.identity?.networkID ?? "",
      "app_pk": "sample", "nonce": "sample", "node": context.connection.server.absoluteString, "v": "1",
      "role": "wallet", "token": "sample", "relay": "sample",
    ].map { URLQueryItem(name: $0.key, value: $0.value) }
    return parts.string ?? ""
  }

  public func approve() {}

  public func next() async throws -> ConnectEvent {
    if !hasAsked {
      hasAsked = true
      return .request(request)
    }
    while !isClosed { try await Task.sleep(for: .milliseconds(50)) }
    return .closed
  }

  public func answer(_ request: ConnectRequest.ID, approves: Bool) -> ConnectAnswer {
    answers.append(approves)
    return approves ? .signed : .declined
  }

  public func close() { isClosed = true }
}
