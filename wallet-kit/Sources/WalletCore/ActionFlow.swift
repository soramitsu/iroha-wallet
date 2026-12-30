import Foundation
import Observation

/// The one path of every write: prepare, review, confirm, prove.
@MainActor @Observable
public final class ActionFlow {
  public enum Phase: Equatable, Sendable {
    /// These terms take a signature of their own before the transaction exists.
    case terms(WalletAction)
    case preparing(WalletAction)
    /// `previousFees` is set when the fee changed since the last review.
    case review(ActionReview, previousFees: [ActionReview.Fee]?)
    case confirming(ActionReview)
    case finished(ActionReview, ActionOutcome)
    case failed(WalletAction, WalletError)
  }

  public private(set) var phase: Phase?
  @ObservationIgnored private let service: any WalletService
  @ObservationIgnored private var context: WalletContext?
  @ObservationIgnored private var generation = 0
  @ObservationIgnored private var waiter: CheckedContinuation<ActionOutcome?, Never>?
  /// Called with each outcome, so balances and pending payments stay current.
  @ObservationIgnored var onOutcome: (ActionOutcome, WalletContext) -> Void = { _, _ in }

  init(service: any WalletService) { self.service = service }

  public var isBusy: Bool {
    switch phase {
    case .preparing, .confirming: true
    default: false
    }
  }

  public func start(_ action: WalletAction, _ context: WalletContext) async {
    if case .confirming = phase { return }
    settle(nil)
    await begin(action, context)
  }

  /// For a step inside a larger task, such as joining a call. It returns by itself once
  /// a block holds the action, or else when the person leaves the flow.
  public func run(_ action: WalletAction, _ context: WalletContext) async -> ActionOutcome? {
    if case .confirming = phase { return nil }
    settle(nil)
    return await withCheckedContinuation { continuation in
      waiter = continuation
      Task { await begin(action, context) }
    }
  }

  private func settle(_ outcome: ActionOutcome?) {
    waiter?.resume(returning: outcome)
    waiter = nil
  }

  private func begin(_ action: WalletAction, _ context: WalletContext) async {
    generation += 1
    self.context = context
    if action.kind == .joinLease {
      phase = .terms(action)
    } else {
      await prepare(action, context)
    }
  }

  /// The person agrees that the wallet signs the terms shown.
  public func agree() async {
    guard case .terms(let action) = phase, let context else { return }
    await prepare(action, context)
  }

  private func prepare(_ action: WalletAction, _ context: WalletContext) async {
    let current = generation
    phase = .preparing(action)
    do {
      let review = try await service.prepare(action, context)
      guard current == generation else { return await service.cancel(review.id) }
      phase = .review(review, previousFees: nil)
    } catch {
      if current == generation { phase = .failed(action, WalletError(error)) }
    }
  }

  public func confirm() async {
    guard case .review(let review, _) = phase, let context else { return }
    phase = .confirming(review)
    do {
      let outcome = try await service.confirm(review.id, context)
      if case .reviewChanged(let changed) = outcome {
        phase = .review(changed, previousFees: review.fees)
      } else {
        finish(review, outcome, context)
      }
    } catch {
      phase = .failed(review.action, WalletError(error))
    }
  }

  /// Looks for block evidence again. It never signs or sends anything.
  public func checkAgain() async {
    guard case .finished(let review, .pending(let hash)) = phase, let context else { return }
    guard let outcome = try? await service.outcome(of: hash, context) else { return }
    finish(review, outcome, context)
  }

  private func finish(_ review: ActionReview, _ outcome: ActionOutcome, _ context: WalletContext) {
    phase = .finished(review, outcome)
    onOutcome(outcome, context)
    if waiter != nil, case .finalized = outcome { close() }
  }

  public func reviewAgain() async {
    if case .failed(let action, _) = phase, let context { await begin(action, context) }
  }

  /// Leaves the flow. A payment being sent cannot be called back.
  public func close() {
    var outcome: ActionOutcome?
    switch phase {
    case .confirming: return
    case .review(let review, _): Task { [service] in await service.cancel(review.id) }
    case .finished(_, let last): outcome = last
    default: break
    }
    generation += 1
    phase = nil
    settle(outcome)
  }
}
