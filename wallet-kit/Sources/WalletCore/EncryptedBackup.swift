import CryptoKit
import Foundation

public enum BackupProblem: Error, Equatable, Sendable {
  /// Fewer than 12 characters, or more than 1024 bytes.
  case weakPassword
  case passwordsDiffer
  case unreadableFile
  /// The new file is not at its place, or not as it was written.
  case notVerified
  /// A wrong password and a damaged file look the same, so nobody learns which it was.
  case locked
  case otherWallet
  /// The words belong to another kind of key than this app signs with.
  case otherKey
  case timedOut
}

/// The backup file of every Iroha Wallet app: the recovery phrase under a password, with
/// scrypt and AES-256-GCM. A file cannot ask for weaker settings than these.
public struct EncryptedBackup: Sendable {
  public static let fileName = "sora-wallet-backup.json"
  public static let maximumBytes = 64 * 1024

  public let phrase: RecoveryPhrase
  public let name: String?
  public let createdAt: Date

  public static func accepts(password: String) -> Bool {
    password.unicodeScalars.count >= 12 && password.utf8.count <= 1024
  }

  // MARK: Files

  /// The text of a new file. Takes about a second, and never on the main thread.
  nonisolated public func sealed(password: String) async throws -> Data {
    let name = Self.isLabel(name) ? name : nil
    let contents = Contents(
      schema: Contents.schema, mnemonic: phrase.text, wordCount: phrase.words.count,
      signingAlgorithm: Contents.algorithm, createdAt: Contents.text(of: createdAt),
      displayName: name
    )
    let encoder = JSONEncoder()
    encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
    var plain = try encoder.encode(contents)
    defer { plain.resetBytes(in: 0..<plain.count) }

    var random = SystemRandomNumberGenerator()
    let salt = Data((0..<16).map { _ in UInt8.random(in: .min ... .max, using: &random) })
    let nonce = AES.GCM.Nonce()
    let header = Self.header(salt: salt, nonce: Data(nonce))
    let box = try AES.GCM.seal(
      plain, using: Self.key(password, salt: salt), nonce: nonce, authenticating: Data(header.utf8)
    )
    let file = Data(
      """
      \(header.dropLast(2)),"tag":"\(box.tag.base64EncodedString())",\
      "ciphertext":"\(box.ciphertext.base64EncodedString())"}}
      """.utf8)
    guard file.count <= Self.maximumBytes else { throw BackupProblem.notVerified }
    return file
  }

  /// Opens a file of any Iroha Wallet app.
  nonisolated public static func open(_ file: Data, password: String) async throws
    -> EncryptedBackup
  {
    do {
      guard accepts(password: password) else { throw BackupProblem.locked }
      let envelope = try Envelope(file)
      let box = try AES.GCM.SealedBox(
        nonce: AES.GCM.Nonce(data: envelope.nonce), ciphertext: envelope.ciphertext,
        tag: envelope.tag
      )
      var plain = try AES.GCM.open(
        box, using: key(password, salt: envelope.salt),
        authenticating: Data(header(salt: envelope.salt, nonce: envelope.nonce).utf8)
      )
      defer { plain.resetBytes(in: 0..<plain.count) }
      return try contents(plain)
    } catch let problem as BackupProblem where problem == .otherKey {
      throw problem
    } catch is CancellationError {
      throw CancellationError()
    } catch {
      throw BackupProblem.locked
    }
  }

  // MARK: Format

  private static let schema = "iroha-wallet-encrypted-backup/v1"

  /// The public half of the file, byte for byte as the desktop writes it. The cipher
  /// authenticates it, so nobody can change it unnoticed.
  private static func header(salt: Data, nonce: Data) -> String {
    """
    {"schema":"\(schema)","kdf":{"name":"scrypt","N":131072,"r":8,"p":1,"keyLength":32,\
    "salt":"\(salt.base64EncodedString())"},"cipher":{"name":"aes-256-gcm",\
    "iv":"\(nonce.base64EncodedString())"}}
    """
  }

  private static func key(_ password: String, salt: Data) throws -> SymmetricKey {
    dispatchPrecondition(condition: .notOnQueue(.main))
    var password = Data(password.utf8)
    var key = Data()
    defer {
      password.resetBytes(in: 0..<password.count)
      key.resetBytes(in: 0..<key.count)
    }
    key = try Scrypt.key(password: password, salt: salt, n: 131_072, r: 8, p: 1, length: 32)
    return SymmetricKey(data: key)
  }

  private struct Envelope {
    let salt, nonce, tag, ciphertext: Data

    init(_ file: Data) throws {
      let fields = try StrictJSON.object(file, maximumBytes: EncryptedBackup.maximumBytes)
      let kdf = fields["kdf"]?.object
      let cipher = fields["cipher"]?.object
      guard let kdf, let cipher, Set(fields.keys) == ["schema", "kdf", "cipher"],
        fields["schema"] == .string(EncryptedBackup.schema),
        Set(kdf.keys) == ["name", "N", "r", "p", "keyLength", "salt"],
        kdf["name"] == "scrypt", kdf["N"] == 131_072, kdf["r"] == 8, kdf["p"] == 1,
        kdf["keyLength"] == 32, Set(cipher.keys) == ["name", "iv", "tag", "ciphertext"],
        cipher["name"] == "aes-256-gcm"
      else { throw BackupProblem.locked }
      salt = try Self.bytes(kdf["salt"], count: 16)
      nonce = try Self.bytes(cipher["iv"], count: 12)
      tag = try Self.bytes(cipher["tag"], count: 16)
      ciphertext = try Self.bytes(cipher["ciphertext"])
    }

    /// Only the one exact spelling of the bytes in Base64.
    private static func bytes(_ value: JSONValue?, count: Int? = nil) throws -> Data {
      guard let text = value?.string, let data = Data(base64Encoded: text), !data.isEmpty,
        data.base64EncodedString() == text, count == nil || data.count == count
      else { throw BackupProblem.locked }
      return data
    }
  }

  private struct Contents: Encodable {
    static let schema = "iroha-wallet-backup/v1"
    static let algorithm = "ed25519"

    let schema, mnemonic: String
    let wordCount: Int
    let signingAlgorithm, createdAt: String
    let displayName: String?

    /// Whole seconds, in the spelling of JavaScript's `toISOString`.
    static func text(of date: Date) -> String {
      let seconds = Date(timeIntervalSince1970: date.timeIntervalSince1970.rounded(.down))
      return "\(seconds.formatted(.iso8601).dropLast()).000Z"
    }

    static func date(of text: String) -> Date? {
      guard text.wholeMatch(of: /\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z/) != nil,
        let date = try? Date(text.dropLast(5) + "Z", strategy: .iso8601),
        self.text(of: date).dropLast(4) == text.dropLast(4)
      else { return nil }
      return date
    }
  }

  private static func contents(_ plain: Data) throws -> EncryptedBackup {
    let fields = try StrictJSON.object(plain, maximumBytes: maximumBytes)
    let required: Set = ["schema", "mnemonic", "wordCount", "signingAlgorithm", "createdAt"]
    let labels: Set = ["displayName", "domain"]
    let names = Set(fields.keys)
    guard names.isSuperset(of: required), names.isSubset(of: required.union(labels)),
      fields["schema"] == .string(Contents.schema),
      labels.allSatisfy({ fields[$0] == nil || isLabel(fields[$0]?.string) }),
      let text = fields["mnemonic"]?.string, let algorithm = fields["signingAlgorithm"]?.string,
      let createdAt = fields["createdAt"]?.string.flatMap(Contents.date)
    else { throw BackupProblem.locked }
    let phrase = try RecoveryPhrase(text)
    guard phrase.text == text, fields["wordCount"] == .number(UInt64(phrase.words.count)) else {
      throw BackupProblem.locked
    }
    guard algorithm == Contents.algorithm else { throw BackupProblem.otherKey }
    return EncryptedBackup(
      phrase: phrase, name: fields["displayName"]?.string, createdAt: createdAt
    )
  }

  private static func isLabel(_ text: String?) -> Bool {
    guard let text, !text.isEmpty else { return false }
    return text.trimmingCharacters(in: .whitespacesAndNewlines) == text && text.utf8.count <= 1024
  }
}

/// JSON in which each object names a field once. The system's reader would silently keep
/// one of two, so two apps could read the same file differently.
enum StrictJSON {
  struct Refused: Error {}

  static func object(_ data: Data, maximumBytes: Int) throws -> [String: JSONValue] {
    guard data.count <= maximumBytes, String(bytes: data, encoding: .utf8) != nil, !data.contains(0),
      let fields = try JSONDecoder().decode(JSONValue.self, from: data).object,
      namesAreUnique([UInt8](data))
    else { throw Refused() }
    return fields
  }

  private struct Frame {
    let isObject: Bool
    var expectsName: Bool
    var names: Set<String> = []
  }

  /// `bytes` is valid JSON already.
  private static func namesAreUnique(_ bytes: [UInt8]) -> Bool {
    var frames: [Frame] = []
    var index = 0
    while index < bytes.count {
      switch bytes[index] {
      case UInt8(ascii: "\""):
        let start = index
        index += 1
        while index < bytes.count, bytes[index] != UInt8(ascii: "\"") {
          index += bytes[index] == UInt8(ascii: "\\") ? 2 : 1
        }
        if frames.last?.expectsName == true {
          guard index < bytes.count,
            let name = try? JSONDecoder().decode(String.self, from: Data(bytes[start...index])),
            frames[frames.count - 1].names.insert(name).inserted
          else { return false }
        }
      case UInt8(ascii: "{"): frames.append(Frame(isObject: true, expectsName: true))
      case UInt8(ascii: "["): frames.append(Frame(isObject: false, expectsName: false))
      case UInt8(ascii: "}"), UInt8(ascii: "]"): _ = frames.popLast()
      case UInt8(ascii: ":"): if !frames.isEmpty { frames[frames.count - 1].expectsName = false }
      case UInt8(ascii: ","):
        if let last = frames.last { frames[frames.count - 1].expectsName = last.isObject }
      default: break
      }
      index += 1
    }
    return true
  }
}

// As with the phrase itself, nothing here may reach a log or a crash report.
extension EncryptedBackup: CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
  public var description: String { "EncryptedBackup" }
  public var debugDescription: String { description }
  public var customMirror: Mirror { Mirror(self, children: []) }
}
