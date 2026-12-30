import Foundation

public struct FeeQuote: Equatable, Sendable {
  /// Identifies the exact payment terms, so any change is noticed.
  public let terms: Data
  public let fees: [ActionReview.Fee]
  /// The block that the transaction can be part of at the earliest.
  public let nextBlock: UInt64

  public init(terms: Data, fees: [ActionReview.Fee], nextBlock: UInt64) {
    self.terms = terms
    self.fees = fees
    self.nextBlock = nextBlock
  }

  func hasSameTerms(as other: FeeQuote) -> Bool { terms == other.terms && fees == other.fees }
}

/// A transaction that is complete but for its fee and its signature.
public protocol ActionDraft: Sendable {
  /// The action with the values that the ledger decided, such as the exact reward.
  var action: WalletAction { get }
  /// The code of what it creates, for others to find it by.
  var createdID: String? { get }
  /// The ledger refuses it after this block.
  var lastBlock: UInt64? { get }
}

/// The steps that need the SDK or the network. The rules between them are here.
public protocol ReviewDriver: Sendable {
  associatedtype Draft: ActionDraft
  associatedtype Signed: Sendable

  /// Throws unless the server still is the exact network and offers this action.
  func verify(_ action: WalletAction, _ context: WalletContext) async throws
  func draft(_ action: WalletAction, _ context: WalletContext, at date: Date) async throws -> Draft
  func quote(_ draft: Draft, _ context: WalletContext) async throws -> FeeQuote
  func sign(_ draft: Draft, _ quote: FeeQuote, _ context: WalletContext) async throws
    -> (signed: Signed, hash: String)
  func submit(_ signed: Signed, _ context: WalletContext) async throws
  /// Block evidence for this hash, or `pending` when there is none yet.
  func outcome(of hash: String, _ context: WalletContext) async throws -> ActionOutcome
}

/// Quote, review, sign once, prove. A review is good for one confirmation, for
/// one account on one network, and for two minutes.
public actor ReviewBoundary<Driver: ReviewDriver> {
  private struct Entry {
    let draft: Driver.Draft
    let quote: FeeQuote
    let review: ActionReview
    let context: WalletContext
  }

  private static var capacity: Int { 32 }

  private let driver: Driver
  private let finalityChecks: Int
  private let now: @Sendable () -> Date
  private let pause: @Sendable () async -> Void
  private var entries: [ActionReview.ID: Entry] = [:]

  public init(
    driver: Driver, finalityChecks: Int = 30, now: @escaping @Sendable () -> Date = { .now },
    pause: @escaping @Sendable () async -> Void = { try? await Task.sleep(for: .seconds(2)) }
  ) {
    self.driver = driver
    self.finalityChecks = finalityChecks
    self.now = now
    self.pause = pause
  }

  public func prepare(_ action: WalletAction, _ context: WalletContext) async throws
    -> ActionReview
  {
    guard let identity = context.identity else { throw WalletError.writesBlocked(.unverified) }
    try await driver.verify(action, context)
    let started = now()
    let draft = try await driver.draft(action, context, at: started)
    let quote = try await quote(draft, context)
    let review = ActionReview(
      action: draft.action, createdID: draft.createdID, accountID: context.accountID,
      network: identity, fees: quote.fees,
      expiresAt: started.addingTimeInterval(ActionReview.lifetime)
    )
    store(Entry(draft: draft, quote: quote, review: review, context: context))
    return review
  }

  public func cancel(_ id: ActionReview.ID) { entries[id] = nil }

  public func confirm(_ id: ActionReview.ID, _ context: WalletContext) async throws
    -> ActionOutcome
  {
    // Taken out first, so a second press can never sign the same review again.
    guard let entry = entries.removeValue(forKey: id), entry.review.expiresAt > now() else {
      throw WalletError.reviewExpired
    }
    guard entry.context == context else { throw WalletError.contextChanged }
    try await driver.verify(entry.review.action, context)
    let quote = try await quote(entry.draft, context)
    guard quote.hasSameTerms(as: entry.quote) else {
      let changed = ActionReview(
        action: entry.review.action, createdID: entry.review.createdID,
        accountID: context.accountID, network: entry.review.network, fees: quote.fees,
        expiresAt: entry.review.expiresAt
      )
      store(Entry(draft: entry.draft, quote: quote, review: changed, context: context))
      return .reviewChanged(changed)
    }
    guard entry.review.expiresAt > now() else { throw WalletError.reviewExpired }

    let (signed, hash) = try await driver.sign(entry.draft, quote, context)
    do {
      try await driver.submit(signed, context)
    } catch {
      // An error does not prove that the server refused it. Only the ledger can,
      // so look for evidence and never sign again.
    }
    return await waitForOutcome(of: hash, context)
  }

  public func outcome(of hash: String, _ context: WalletContext) async throws -> ActionOutcome {
    try await driver.outcome(of: hash, context)
  }

  private func quote(_ draft: Driver.Draft, _ context: WalletContext) async throws -> FeeQuote {
    let quote = try await driver.quote(draft, context)
    if let last = draft.lastBlock, quote.nextBlock > last { throw WalletError.reviewExpired }
    return quote
  }

  private func waitForOutcome(of hash: String, _ context: WalletContext) async -> ActionOutcome {
    for attempt in 0..<finalityChecks where !Task.isCancelled {
      if attempt > 0 { await pause() }
      let outcome = try? await driver.outcome(of: hash, context)
      if let outcome, outcome != .pending(hash: hash) { return outcome }
    }
    return .pending(hash: hash)
  }

  private func store(_ entry: Entry) {
    entries = entries.filter { $0.value.review.expiresAt > now() }
    if entries.count >= Self.capacity,
      let oldest = entries.min(by: { $0.value.review.expiresAt < $1.value.review.expiresAt })
    {
      entries[oldest.key] = nil
    }
    entries[entry.review.id] = entry
  }
}
