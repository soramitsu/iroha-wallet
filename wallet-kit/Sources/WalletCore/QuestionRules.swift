import Foundation

/// When, for how long and with which text a citizen may put a question to the vote.
/// The ledger gives the limits. The choices offered within them are the wallet's.
public struct QuestionRules: Hashable, Sendable {
  public enum Refusal: String, Sendable {
    case notActive = "FEATURE_NOT_ACTIVE"
    case votingDisabled = "PLAIN_VOTING_DISABLED"
    case citizensOnly = "CITIZENSHIP_REQUIRED"
    case questionOpen = "ACTIVE_REFERENDUM_EXISTS"
  }
  public enum TextProblem: Sendable { case empty, tooLong, characters }

  public let refusal: Refusal?
  public let earliestStart: UInt64
  public let latestStart: UInt64
  public let minimumBlocks: UInt64
  public let maximumBlocks: UInt64
  public let titleBytes: Int
  public let questionBytes: Int

  public init(
    refusal: Refusal?, earliestStart: UInt64, latestStart: UInt64, minimumBlocks: UInt64,
    maximumBlocks: UInt64, titleBytes: Int = 160, questionBytes: Int = 2000
  ) {
    self.refusal = refusal
    self.earliestStart = earliestStart
    self.latestStart = latestStart
    self.minimumBlocks = minimumBlocks
    self.maximumBlocks = maximumBlocks
    self.titleBytes = titleBytes
    self.questionBytes = questionBytes
  }

  /// A voting window counts both its first and its last block.
  public func allows(start: UInt64, end: UInt64) -> Bool {
    refusal == nil && end >= start && (earliestStart...max(earliestStart, latestStart)).contains(start)
      && (minimumBlocks...max(minimumBlocks, maximumBlocks)).contains(end - start + 1)
  }

  // MARK: Choices

  private static let minute: UInt64 = 60
  private static let hour = 60 * minute
  private static let day = 24 * hour

  /// The ledger judges a start height only when the transaction runs, so the first
  /// choice leaves time to read the review and to reach a block.
  public func starts(_ clock: LedgerClock) -> [UInt64] {
    let withMargin = earliestStart + clock.blocks(in: 5 * Self.minute)
    let soonest =
      withMargin <= latestStart
      ? withMargin : earliestStart + (max(latestStart, earliestStart) - earliestStart) / 2
    let later = [Self.hour, 6 * Self.hour, Self.day, 3 * Self.day, 7 * Self.day]
      .map { clock.height + clock.blocks(in: $0) }
      .filter { $0 > soonest && $0 <= latestStart }
    return Set([soonest] + later).sorted()
  }

  /// Voting lengths in blocks, always with the longest one allowed.
  public func lengths(_ clock: LedgerClock) -> [UInt64] {
    let offered = [
      10 * Self.minute, 30 * Self.minute, Self.hour, 6 * Self.hour, Self.day, 3 * Self.day,
      7 * Self.day, 14 * Self.day, 30 * Self.day,
    ].map { clock.blocks(in: $0) }.filter { $0 >= minimumBlocks && $0 < maximumBlocks }
    return Set(offered + [maximumBlocks]).sorted()
  }

  // MARK: Text

  /// The ledger refuses space at the ends, which a person cannot see and does not mean.
  public static func cleaned(_ text: String) -> String {
    text.replacing("\r\n", with: "\n").replacing("\r", with: "\n")
      .trimmingCharacters(in: .whitespacesAndNewlines)
  }

  public func titleProblem(_ title: String) -> TextProblem? {
    title.contains("\n") ? .characters : Self.problem(title, titleBytes)
  }

  public func questionProblem(_ question: String) -> TextProblem? {
    Self.problem(question, questionBytes)
  }

  private static func problem(_ text: String, _ maximumBytes: Int) -> TextProblem? {
    if text.isEmpty { return .empty }
    if text.utf8.count > maximumBytes { return .tooLong }
    return text.unicodeScalars.contains(where: isHidden) ? .characters : nil
  }

  /// Control, separator and text-direction characters, except a line break.
  private static func isHidden(_ scalar: Unicode.Scalar) -> Bool {
    switch scalar.value {
    case 0x0A: false
    case ..<0x20, 0x7F...0x9F, 0x061C, 0x200E, 0x200F, 0x2028...0x202E, 0x2066...0x2069: true
    default: false
    }
  }
}

extension LedgerClock {
  /// Rounded up. Nothing when the network does not say how fast its blocks are.
  func blocks(in seconds: UInt64) -> UInt64 {
    let blockTime = UInt64((blockTime * 1000).rounded())
    return blockTime == 0 ? 0 : (seconds * 1000 + blockTime - 1) / blockTime
  }
}
