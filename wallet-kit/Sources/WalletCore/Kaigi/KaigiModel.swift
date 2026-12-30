import Foundation
import Observation

public struct KaigiMediaState: Equatable, Sendable, Decodable {
  public let connection: String
  public let microphone: Bool
  public let camera: Bool
  public let remoteVideo: Bool

  public init(
    connection: String = "idle", microphone: Bool = false, camera: Bool = false,
    remoteVideo: Bool = false
  ) {
    self.connection = connection
    self.microphone = microphone
    self.camera = camera
    self.remoteVideo = remoteVideo
  }
}

/// The sound and picture of one call. It never sees a key, a secret or an account.
@MainActor
public protocol KaigiMedia: AnyObject {
  var onState: ((KaigiMediaState) -> Void)? { get set }
  func offer() async throws -> String
  func answer(to offer: String) async throws -> String
  func accept(_ answer: String) async throws
  func setMicrophone(_ isOn: Bool) async throws
  func setCamera(_ isOn: Bool) async throws
  func flipCamera() async throws
  func hangUp()
}

/// One call from its link to its end. Creating and joining are ordinary transactions
/// with their own review; the rest happens between the two devices.
@MainActor @Observable
public final class KaigiModel {
  public enum Phase: Equatable, Sendable {
    case idle
    case opening
    case invited(KaigiMeeting)
    /// The devices get ready and the transaction is approved.
    case starting(isHost: Bool)
    case waiting(KaigiInvite)
    case inCall(with: String)
  }

  public private(set) var phase = Phase.idle
  public private(set) var problem: WalletError?
  public private(set) var kaigiProblem: KaigiProblem?
  public private(set) var media = KaigiMediaState()
  /// Set while the host cannot read the answers. It keeps trying.
  public private(set) var isListening = true

  /// The invite in the field, typed or from a link that opened the app.
  public var link = ""
  public private(set) var connectedAt: Date?

  public let engine: any KaigiMedia
  @ObservationIgnored private let service: any WalletService
  @ObservationIgnored private let flow: ActionFlow
  @ObservationIgnored private let pause: @Sendable () async -> Void
  @ObservationIgnored private var hosted: (id: String, context: WalletContext)?
  @ObservationIgnored private var listener: Task<Void, Never>?
  @ObservationIgnored private var generation = 0

  public init(
    model: WalletModel, engine: any KaigiMedia,
    pause: @escaping @Sendable () async -> Void = { try? await Task.sleep(for: .seconds(4)) }
  ) {
    service = model.service
    flow = model.action
    self.engine = engine
    self.pause = pause
    engine.onState = { [weak self] state in
      guard let self else { return }
      media = state
      if state.connection == "connected", connectedAt == nil { connectedAt = .now }
    }
  }

  /// Whether the call needs the whole screen.
  public var isOnStage: Bool {
    switch phase {
    case .starting, .waiting, .inCall: true
    default: false
    }
  }

  /// Leaving ends the call for everyone.
  public var isHosting: Bool {
    switch phase {
    case .starting(let isHost): isHost
    case .waiting: true
    default: hosted != nil
    }
  }

  // MARK: Guest

  public func offer(_ link: String) {
    close()
    self.link = link
  }

  public func open(_ context: WalletContext) async {
    let link = link
    await attempt(leavingTo: .opening) { current in
      let invite = try KaigiInvite(link)
      let record = try await self.service.kaigiCall(invite.callID, context)
      guard current == self.generation else { return }
      self.phase = .invited(try KaigiMeeting(record, invite, now: .now))
    }
  }

  public func join(as name: String, _ context: WalletContext) async {
    guard case .invited(let meeting) = phase else { return }
    await attempt(leavingTo: .starting(isHost: false)) { current in
      let sdp = try await self.engine.answer(to: meeting.offer)
      guard current == self.generation else { return }
      let answer = try meeting.answer(
        from: context.accountID, named: self.name(name), sdp: sdp, now: .now
      )
      let outcome = await self.flow.run(.joinCall(answer), context)
      guard current == self.generation else { return }
      guard case .finalized = outcome else {
        self.leave()
        self.phase = .invited(meeting)
        return
      }
      self.phase = .inCall(with: meeting.hostName)
    }
  }

  // MARK: Host

  public func start(
    as name: String, title: String, startsAt: Date?, _ context: WalletContext
  ) async {
    await attempt(leavingTo: .starting(isHost: true)) { current in
      let host = KaigiHost(accountID: context.accountID)
      let offer = try await self.engine.offer()
      guard current == self.generation else { return }
      let room = try host.room(
        named: self.name(name), title: KaigiMessages.name(title), startsAt: startsAt, offer: offer
      )
      let outcome = await self.flow.run(.createCall(room), context)
      guard current == self.generation else { return }
      guard case .finalized = outcome else { return self.leave() }
      self.hosted = (room.callID, context)
      self.phase = .waiting(host.invite)
      self.listener = Task { await self.listen(as: host, context) }
    }
  }

  /// Looks for the guest's answer until one of them connects.
  private func listen(as host: KaigiHost, _ context: WalletContext) async {
    var seen = Set<String>()
    var cursor: String?
    while !Task.isCancelled {
      do {
        let page = try await service.kaigiSignals(host.invite.callID, context, after: cursor)
        isListening = true
        // The last page ends this look. The next one starts again, for later answers.
        cursor = page.next
        for signal in page.items.sorted(by: { $0.createdAt < $1.createdAt })
        where seen.insert(signal.transactionHash).inserted {
          // Anyone in the call can write such a message, so a bad one is skipped.
          guard let answer = try? host.answer(in: signal) else { continue }
          guard (try? await engine.accept(answer.sdp)) != nil, !Task.isCancelled else { continue }
          phase = .inCall(with: answer.name)
          return
        }
      } catch {
        isListening = false
        cursor = nil
      }
      await pause()
    }
  }

  // MARK: During the call

  public func setMicrophone(_ isOn: Bool) async { await device { try await $0.setMicrophone(isOn) } }
  public func setCamera(_ isOn: Bool) async { await device { try await $0.setCamera(isOn) } }
  public func flipCamera() async { await device { try await $0.flipCamera() } }

  private func device(_ change: @MainActor (any KaigiMedia) async throws -> Void) async {
    kaigiProblem = nil
    do { try await change(engine) } catch { report(error) }
  }

  /// Stops the devices at once. A host also ends the call for everyone, which is a
  /// transaction with its own review.
  public func hangUp() async {
    let hosted = hosted
    leave()
    if let hosted { _ = await flow.run(.endCall(hosted.id), hosted.context) }
  }

  public func close() {
    leave()
    problem = nil
    kaigiProblem = nil
  }

  private func leave() {
    generation += 1
    listener?.cancel()
    listener = nil
    hosted = nil
    isListening = true
    connectedAt = nil
    engine.hangUp()
    phase = .idle
  }

  // MARK: Steps

  private func name(_ text: String) -> String { KaigiMessages.name(text) ?? "Guest" }

  private func attempt(leavingTo next: Phase, _ steps: (Int) async throws -> Void) async {
    let before = phase
    generation += 1
    let current = generation
    problem = nil
    kaigiProblem = nil
    phase = next
    do {
      try await steps(current)
    } catch {
      guard current == generation else { return }
      leave()
      // An invite stays open, so that a refused microphone can be tried again.
      if case .invited = before { phase = before }
      report(error)
    }
  }

  private func report(_ error: any Error) {
    if error is CancellationError { return }
    if let error = error as? KaigiProblem { kaigiProblem = error } else { problem = WalletError(error) }
  }
}
