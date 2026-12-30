import Foundation
import Observation

/// Pairs with one app at a time and puts each of its requests in front of the person.
@MainActor @Observable
public final class ConnectModel {
  public enum Phase: Equatable, Sendable {
    case idle
    case linked(ConnectLink)
    case connecting(ConnectLink)
    case offered(ConnectOffer)
    case approving(ConnectOffer)
    case connected(ConnectOffer)

    public var isBusy: Bool {
      switch self {
      case .connecting, .approving: true
      default: false
      }
    }
  }

  public private(set) var phase = Phase.idle
  public private(set) var request: ConnectRequest?
  public private(set) var isAnswering = false
  /// The last thing that happened, for the connection's own page.
  public private(set) var lastAnswer: ConnectAnswer?
  public private(set) var problem: ConnectProblem?
  public private(set) var error: WalletError?

  @ObservationIgnored private let service: any WalletService
  @ObservationIgnored private var session: (any ConnectSession)?
  @ObservationIgnored private var listener: Task<Void, Never>?
  @ObservationIgnored private var generation = 0

  public init(service: any WalletService) { self.service = service }

  /// Shows what the link says. Nothing is contacted yet.
  public func open(_ text: String, _ context: WalletContext) {
    close()
    do {
      let link = try ConnectLink(text)
      phase = .linked(link)
      if !link.matches(context) { problem = .otherNetwork }
    } catch { problem = .invalidLink }
  }

  public func connect(_ context: WalletContext) async {
    guard case .linked(let link) = phase, link.matches(context) else { return }
    await attempt(.connecting(link)) { current in
      let session = try await self.service.connect(to: link, context)
      guard current == self.generation else { return await session.close() }
      self.session = session
      self.phase = .offered(session.offer)
    }
  }

  public func approve() async {
    guard case .offered(let offer) = phase, let session else { return }
    await attempt(.approving(offer)) { current in
      try await session.approve()
      guard current == self.generation else { return }
      self.phase = .connected(offer)
      self.listener = Task { await self.listen(to: session, current) }
    }
  }

  private func listen(to session: any ConnectSession, _ current: Int) async {
    while current == generation {
      do {
        let event = try await session.next()
        guard current == generation else { return }
        switch event {
        case .request(let request): self.request = request
        case .refused(let refusal): lastAnswer = .refused(refusal)
        case .closed: return close()
        }
      } catch {
        if current == generation { fail(error) }
        return
      }
    }
  }

  public func answer(approves: Bool) async {
    guard let request, let session, !isAnswering else { return }
    let current = generation
    isAnswering = true
    defer { if current == generation { isAnswering = false } }
    do {
      let answer = try await session.answer(request.id, approves: approves)
      guard current == generation else { return }
      lastAnswer = answer
      self.request = nil
    } catch {
      if current == generation { fail(error) }
    }
  }

  public func close() {
    generation += 1
    listener?.cancel()
    listener = nil
    if let session { Task { await session.close() } }
    session = nil
    request = nil
    isAnswering = false
    lastAnswer = nil
    problem = nil
    error = nil
    phase = .idle
  }

  private func attempt(_ next: Phase, _ steps: (Int) async throws -> Void) async {
    let current = generation
    problem = nil
    error = nil
    phase = next
    do { try await steps(current) } catch { if current == generation { fail(error) } }
  }

  /// A pairing never goes on after a fault. The app has to offer a new one.
  private func fail(_ error: any Error) {
    close()
    if let problem = error as? ConnectProblem {
      self.problem = problem
    } else {
      self.error = WalletError(error)
    }
  }
}
