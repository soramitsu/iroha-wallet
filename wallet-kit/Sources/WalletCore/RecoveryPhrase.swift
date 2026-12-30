import CommonCrypto
import CryptoKit
import Foundation

/// A BIP39 English phrase. The same phrase gives the same Ed25519 key in every
/// Iroha Wallet app: PBKDF2 with no passphrase, first 32 bytes of the seed.
public struct RecoveryPhrase: Equatable, Sendable {
  public enum Length: Int, CaseIterable, Sendable { case twelve = 12, twentyFour = 24 }
  public enum Problem: Error, Equatable, Sendable {
    case wrongLength
    case unknownWord(String)
    case wrongChecksum
  }

  public let words: [String]
  public var text: String { words.joined(separator: " ") }

  static let wordlist: [String] = {
    let url = Bundle.module.url(forResource: "bip39-english", withExtension: "txt")
    let text = url.flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
    return text.split(separator: "\n").map(String.init)
  }()

  public static func generate(_ length: Length = .twentyFour) -> RecoveryPhrase {
    var random = SystemRandomNumberGenerator()
    let entropy = (0..<(length.rawValue * 4 / 3)).map { _ in
      UInt8.random(in: .min ... .max, using: &random)
    }
    return RecoveryPhrase(entropy: entropy)
  }

  init(entropy: [UInt8]) {
    let bytes = entropy + SHA256.hash(data: entropy)
    words = (0..<(entropy.count * 3 / 4)).map { index in
      let value = (0..<11).reduce(0) { $0 << 1 | Self.bit(index * 11 + $1, of: bytes) }
      return Self.wordlist[value]
    }
  }

  public init(_ text: String) throws(Problem) {
    let words = text.lowercased().split(whereSeparator: \.isWhitespace).map(String.init)
    guard Length(rawValue: words.count) != nil else { throw .wrongLength }
    var bits: [Int] = []
    for word in words {
      guard let index = Self.index(of: word) else { throw .unknownWord(word) }
      bits += (0..<11).reversed().map { index >> $0 & 1 }
    }
    let entropyBits = words.count * 32 / 3
    let entropy = stride(from: 0, to: entropyBits, by: 8).map { start in
      UInt8(bits[start..<(start + 8)].reduce(0) { $0 << 1 | $1 })
    }
    let check = Array(SHA256.hash(data: entropy))
    let isValid = (entropyBits..<bits.count).allSatisfy {
      bits[$0] == Self.bit($0 - entropyBits, of: check)
    }
    guard isValid else { throw .wrongChecksum }
    self.words = words
  }

  private static func bit(_ index: Int, of bytes: [UInt8]) -> Int {
    Int(bytes[index / 8] >> (7 - index % 8) & 1)
  }

  private static func index(of word: String) -> Int? {
    var range = 0..<wordlist.count
    while !range.isEmpty {
      let middle = (range.lowerBound + range.upperBound) / 2
      if wordlist[middle] == word { return middle }
      range = wordlist[middle] < word ? (middle + 1)..<range.upperBound : range.lowerBound..<middle
    }
    return nil
  }

  /// The 32-byte Ed25519 private key.
  public func signingKey() throws -> Data {
    let password = Array(text.decomposedStringWithCompatibilityMapping.utf8CString)
    let salt = Array("mnemonic".utf8)
    var seed = [UInt8](repeating: 0, count: 64)
    defer { seed.withUnsafeMutableBytes { _ = memset_s($0.baseAddress, 64, 0, 64) } }
    let status = CCKeyDerivationPBKDF(
      CCPBKDFAlgorithm(kCCPBKDF2), password, password.count - 1, salt, salt.count,
      CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA512), 2048, &seed, seed.count
    )
    guard status == kCCSuccess else { throw WalletError.vault(.failed) }
    return Data(seed.prefix(32))
  }

  public func publicKey() throws -> Data {
    try Curve25519.Signing.PrivateKey(rawRepresentation: signingKey()).publicKey.rawRepresentation
  }
}

// Phrases must not reach logs or crash reports through string interpolation.
extension RecoveryPhrase: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
  public var description: String { "RecoveryPhrase(\(words.count) words)" }
  public var debugDescription: String { description }
  public var customMirror: Mirror { Mirror(self, children: []) }
}
