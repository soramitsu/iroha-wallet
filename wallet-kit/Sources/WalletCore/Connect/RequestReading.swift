import CryptoKit
import Foundation

extension JSONValue {
  /// The name of an instruction, such as "Transfer · Asset", and what it holds.
  public var namedFields: (name: String, fields: JSONValue) {
    var names: [String] = []
    var value = self
    while names.count < 3, let fields = value.object, fields.count == 1, let (name, next) = fields.first,
      name.first?.isUppercase == true
    {
      names.append(name)
      value = next
    }
    return (names.joined(separator: " · "), value)
  }

  /// Every value in it with the way to it, in a fixed order, also the empty ones.
  public var leaves: [(path: String, text: String)] {
    switch self {
    case .object(let fields) where !fields.isEmpty:
      fields.sorted { $0.key < $1.key }.flatMap { name, value in
        value.leaves.map { ($0.path.isEmpty ? name : "\(name).\($0.path)", $0.text) }
      }
    case .array(let values) where !values.isEmpty:
      values.enumerated().flatMap { index, value in
        value.leaves.map { ($0.path.isEmpty ? "\(index + 1)" : "\(index + 1).\($0.path)", $0.text) }
      }
    case .object: [("", "{}")]
    case .array: [("", "[]")]
    case .null: [("", "null")]
    case .bool(let bool): [("", String(bool))]
    case .number(let number): [("", String(number))]
    case .string(let text): [("", Self.visible(text))]
    }
  }

  /// An app wrote this text. What it hides in there has to show.
  private static func visible(_ text: String) -> String {
    text.unicodeScalars.reduce(into: "") { shown, scalar in
      if scalar.isHidden {
        shown += "\\u{\(String(scalar.value, radix: 16))}"
      } else {
        shown.unicodeScalars.append(scalar)
      }
    }
  }
}

extension Unicode.Scalar {
  fileprivate var isHidden: Bool {
    switch properties.generalCategory {
    case .control, .format, .surrogate, .privateUse, .unassigned, .lineSeparator, .paragraphSeparator:
      true
    default: false
    }
  }
}

extension ConnectRequest.Message {
  public var digest: String { Data(SHA256.hash(data: bytes)).hexText }

  /// Nothing when the bytes are not a text, or one that hides a part of itself.
  public var readableText: String? {
    guard bytes.count <= 4096, let text = String(data: bytes, encoding: .utf8),
      Data(text.utf8) == bytes
    else { return nil }
    let hides = text.unicodeScalars.contains { $0.isHidden && $0 != "\n" && $0 != "\t" }
    return hides ? nil : text
  }
}
