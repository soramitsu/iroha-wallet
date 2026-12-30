import Foundation

/// An exact, never negative quantity. Digits are kept as digits, so no value is
/// ever rounded or passed through floating point.
public struct TokenAmount: Hashable, Sendable {
  public static let maximumScale = 28
  static let maximumDigits = 155

  /// The canonical form Iroha signs: no leading zeros and no trailing fraction zeros.
  public let literal: String
  let digits: [UInt8]
  public let scale: Int

  public static let zero = TokenAmount(digits: [0], scale: 0)

  /// Accepts only the canonical form.
  public init?(canonical text: String) {
    guard let amount = TokenAmount(text), amount.literal == text else { return nil }
    self = amount
  }

  /// Accepts plain digits with at most one point, and makes the form canonical.
  public init?(_ text: String) {
    let parts = text.split(separator: ".", omittingEmptySubsequences: false)
    guard (1...2).contains(parts.count), !parts[0].isEmpty, parts.count == 1 || !parts[1].isEmpty,
      parts.joined().utf8.allSatisfy({ (48...57).contains($0) })
    else { return nil }
    var fraction = parts.count == 2 ? parts[1] : ""
    while fraction.last == "0" { fraction.removeLast() }
    let digits = (parts[0] + fraction).utf8.map { $0 - 48 }
    guard fraction.count <= Self.maximumScale, digits.count <= Self.maximumDigits else {
      return nil
    }
    self.init(digits: digits, scale: fraction.count)
  }

  private init(digits: [UInt8], scale: Int) {
    var digits = digits
    var scale = scale
    while scale > 0, digits.last == 0 {
      digits.removeLast()
      scale -= 1
    }
    while digits.count > scale + 1, digits.first == 0 { digits.removeFirst() }
    while digits.count < scale + 1 { digits.insert(0, at: 0) }
    self.digits = digits
    self.scale = scale
    let text = digits.map { String($0) }.joined()
    literal =
      scale == 0 ? text : "\(text.dropLast(scale)).\(text.suffix(scale))"
  }

  public var isZero: Bool { digits.allSatisfy { $0 == 0 } }

  private static func aligned(_ left: TokenAmount, _ right: TokenAmount) -> ([UInt8], [UInt8], Int) {
    let scale = max(left.scale, right.scale)
    var first = left.digits + [UInt8](repeating: 0, count: scale - left.scale)
    var second = right.digits + [UInt8](repeating: 0, count: scale - right.scale)
    let length = max(first.count, second.count)
    first.insert(contentsOf: [UInt8](repeating: 0, count: length - first.count), at: 0)
    second.insert(contentsOf: [UInt8](repeating: 0, count: length - second.count), at: 0)
    return (first, second, scale)
  }

  public static func + (left: TokenAmount, right: TokenAmount) -> TokenAmount {
    let (first, second, scale) = aligned(left, right)
    var result: [UInt8] = []
    var carry: UInt8 = 0
    for index in first.indices.reversed() {
      let sum = first[index] + second[index] + carry
      result.append(sum % 10)
      carry = sum / 10
    }
    result.append(carry)
    return TokenAmount(digits: result.reversed(), scale: scale)
  }

  /// Nothing when the result would be negative.
  public func subtracting(_ other: TokenAmount) -> TokenAmount? {
    guard self >= other else { return nil }
    let (first, second, scale) = Self.aligned(self, other)
    var result: [UInt8] = []
    var borrow = 0
    for index in first.indices.reversed() {
      var value = Int(first[index]) - Int(second[index]) - borrow
      borrow = value < 0 ? 1 : 0
      if value < 0 { value += 10 }
      result.append(UInt8(value))
    }
    return TokenAmount(digits: result.reversed(), scale: scale)
  }
}

extension TokenAmount: Comparable {
  public static func < (left: TokenAmount, right: TokenAmount) -> Bool {
    let (first, second, _) = aligned(left, right)
    return first.lexicographicallyPrecedes(second)
  }
}

extension TokenAmount: Codable {
  public init(from decoder: any Decoder) throws {
    let container = try decoder.singleValueContainer()
    guard let amount = TokenAmount(canonical: try container.decode(String.self)) else {
      throw DecodingError.dataCorruptedError(
        in: container, debugDescription: "Not a canonical quantity"
      )
    }
    self = amount
  }

  public func encode(to encoder: any Encoder) throws {
    var container = encoder.singleValueContainer()
    try container.encode(literal)
  }
}

// MARK: Display

extension TokenAmount {
  public struct Parts: Equatable, Sendable {
    public let whole: String
    /// With its separator, or empty.
    public let fraction: String
  }

  /// Grouping and digits for the reader's language. The value itself is untouched.
  public func parts(locale: Locale) -> Parts {
    let formatter = NumberFormatter()
    formatter.locale = locale
    formatter.numberStyle = .decimal
    formatter.maximumFractionDigits = 0
    formatter.usesGroupingSeparator = true
    let wholeText = String(literal.prefix { $0 != "." })
    // NSDecimalNumber is exact up to 38 digits.
    let whole =
      wholeText.count <= 38
      ? formatter.string(from: NSDecimalNumber(string: wholeText)) ?? wholeText : wholeText
    guard scale > 0 else { return Parts(whole: whole, fraction: "") }
    let fraction = digits.suffix(scale).map {
      formatter.string(from: NSNumber(value: $0)) ?? String($0)
    }
    return Parts(whole: whole, fraction: (formatter.decimalSeparator ?? ".") + fraction.joined())
  }

  public func formatted(locale: Locale) -> String {
    let parts = parts(locale: locale)
    return parts.whole + parts.fraction
  }

  /// Reads what a person typed. A decimal comma counts as a point where the
  /// device's keyboard has one; grouping marks are refused, not guessed at.
  public init?(typed text: String, decimalSeparator: String? = Locale.current.decimalSeparator) {
    var text = text.trimmingCharacters(in: .whitespacesAndNewlines)
    if decimalSeparator == ",", !text.contains(".") {
      text = text.replacingOccurrences(of: ",", with: ".")
    }
    let latin = text.map { character -> String in
      character.wholeNumberValue.map(String.init) ?? String(character)
    }
    self.init(latin.joined())
  }
}
