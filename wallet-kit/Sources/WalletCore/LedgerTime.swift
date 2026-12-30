import Foundation

/// The ledger counts time in milliseconds since 1970.
extension Date {
  public init(milliseconds: UInt64) {
    self.init(timeIntervalSince1970: Double(milliseconds) / 1000)
  }

  public var milliseconds: UInt64 { UInt64(timeIntervalSince1970 * 1000) }
}
