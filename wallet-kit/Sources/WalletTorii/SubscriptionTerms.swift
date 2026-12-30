import Foundation
import WalletCore

/// When a plan charges, and for which period. The wallet works this out by itself, so
/// a server cannot slip another date or price into a draft.
struct SubscriptionTerms {
  enum Cadence {
    case period(UInt64)
    /// A day of each month, in UTC. A short month uses its last day.
    case monthly(day: Int, time: UInt64)
  }

  let provider: String
  let cadence: Cadence
  let paysAfterwards: Bool
  let chargesByUse: Bool

  init(_ plan: JSONValue) throws {
    provider = try require(plan["provider"]?.string)
    let billing = plan["billing"]
    let detail = billing?["cadence"]?["detail"]
    switch billing?["cadence"]?["kind"]?.string {
    case "fixed_period":
      let period = try require(detail?["period_ms"]?.number)
      try require(period > 0)
      cadence = .period(period)
    case "monthly_calendar":
      let day = try require(detail?["anchor_day"]?.number)
      let time = try require(detail?["anchor_time_ms"]?.number)
      try require((1...31).contains(day) && time < 86_400_000)
      cadence = .monthly(day: Int(day), time: time)
    default: throw WalletError.unreadableAnswer
    }
    switch billing?["bill_for"]?["period"]?.string {
    case "previous_period": paysAfterwards = true
    case "next_period": paysAfterwards = false
    default: throw WalletError.unreadableAnswer
    }
    switch plan["pricing"]?["kind"]?.string {
    case "fixed": chargesByUse = false
    case "usage": chargesByUse = true
    default: throw WalletError.unreadableAnswer
    }
  }

  /// The period that a charge at this time pays for.
  func period(at charge: UInt64) throws -> (start: UInt64, end: UInt64) {
    switch cadence {
    case .period(let length):
      if paysAfterwards {
        try require(charge >= length)
        return (charge - length, charge)
      }
      return (charge, try sum(charge, length))
    case .monthly:
      let anchor = try anchor(charge, isNext: false)
      if paysAfterwards {
        try require(anchor > 0)
        return (try self.anchor(anchor - 1, isNext: false), anchor)
      }
      return (anchor, try self.anchor(anchor, isNext: true))
    }
  }

  /// The first charge when nobody chose a time.
  func firstCharge(at now: UInt64) throws -> UInt64 {
    switch cadence {
    case .period(let length): return paysAfterwards ? try sum(now, length) : now
    case .monthly:
      return try anchor(now, isNext: false) == now ? now : anchor(now, isNext: true)
    }
  }

  /// Whether the server's own choice fits the time of the request.
  func allows(_ charge: UInt64, askedBetween window: ClosedRange<UInt64>) throws -> Bool {
    let first = try firstCharge(at: window.lowerBound)
    let last = try firstCharge(at: window.upperBound)
    if case .period = cadence { return (first...last).contains(charge) }
    return charge == first || charge == last
  }

  // MARK: Months

  /// The latest charge day up to `time`, or the first one after it.
  private func anchor(_ time: UInt64, isNext: Bool) throws -> UInt64 {
    guard case .monthly(let day, let clock) = cadence else { throw WalletError.unreadableAnswer }
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = .gmt
    let date = Date(milliseconds: time)
    let month = try require(calendar.dateInterval(of: .month, for: date)?.start)
    func anchor(monthsAway: Int) throws -> UInt64 {
      let start = try require(calendar.date(byAdding: .month, value: monthsAway, to: month))
      let days = try require(calendar.range(of: .day, in: .month, for: start)?.count)
      let seconds = Int64(start.timeIntervalSince1970) + Int64(min(day, days) - 1) * 86_400
      try require(seconds >= 0)
      return try sum(UInt64(seconds) * 1000, clock)
    }
    let current = try anchor(monthsAway: 0)
    return if isNext {
      time < current ? current : try anchor(monthsAway: 1)
    } else {
      time < current ? try anchor(monthsAway: -1) : current
    }
  }

  private func sum(_ a: UInt64, _ b: UInt64) throws -> UInt64 {
    let sum = a.addingReportingOverflow(b)
    try require(!sum.overflow)
    return sum.partialValue
  }
}
