import CryptoKit
import Foundation
import Testing

@testable import WalletCore

/// A file that the desktop wallet's own encoder wrote.
struct BackupVector: Decodable {
  let password: String
  let file: String
  let publicKeyHex: String

  static func load() throws -> BackupVector {
    let url = try #require(Bundle.module.url(forResource: "backup-vectors", withExtension: "json"))
    return try JSONDecoder().decode(BackupVector.self, from: Data(contentsOf: url))
  }
}

struct BackupTests {
  private static let password = "correct horse battery"

  /// The second and third vectors of RFC 7914, section 12.
  @Test(arguments: [
    (
      "password", "NaCl", 1024, 16,
      "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b373162"
        + "2eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640"
    ),
    (
      "pleaseletmein", "SodiumChloride", 16384, 1,
      "7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2"
        + "d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887"
    ),
  ])
  func derivesTheKeysOfTheStandard(
    _ password: String, _ salt: String, _ n: Int, _ p: Int, _ key: String
  ) throws {
    let made = try Scrypt.key(
      password: Data(password.utf8), salt: Data(salt.utf8), n: n, r: 8, p: p, length: 64
    )
    #expect(made.hexText == key)
  }

  @Test func opensTheDesktopsFileWithItsPasswordOnly() async throws {
    let sample = try BackupVector.load()
    let file = Data(sample.file.utf8)
    let backup = try await EncryptedBackup.open(file, password: sample.password)
    #expect(try backup.phrase.publicKey().hexText == sample.publicKeyHex)
    #expect(backup.name == "花のウォレット")
    #expect(backup.createdAt == Date(timeIntervalSince1970: 1_798_675_200))
    #expect("\(backup)" == "EncryptedBackup")
    await #expect(throws: BackupProblem.locked) {
      try await EncryptedBackup.open(file, password: sample.password + " ")
    }
    await #expect(throws: BackupProblem.locked) {
      try await EncryptedBackup.open(file, password: "short")
    }
  }

  @Test func writesWhatItCanRead() async throws {
    let phrase = RecoveryPhrase.generate()
    let made = Date(timeIntervalSince1970: 1_798_675_200.75)
    let backup = EncryptedBackup(phrase: phrase, name: "Tea / \"花\"", createdAt: made)
    let file = try await backup.sealed(password: Self.password)
    let text = String(decoding: file, as: UTF8.self)
    let start = #"{"schema":"iroha-wallet-encrypted-backup/v1","kdf":{"name":"scrypt","N":131072,"#
      + #""r":8,"p":1,"keyLength":32,"salt":""#
    #expect(text.hasPrefix(start))
    let shape = /.*"},"cipher":{"name":"aes-256-gcm","iv":"[^"]{16}","tag":"[^"]{24}","ciphertext":"[^"]+"}}/
    #expect(text.wholeMatch(of: shape) != nil, "\(text)")

    let read = try await EncryptedBackup.open(file, password: Self.password)
    #expect(read.phrase == phrase)
    #expect(read.name == backup.name)
    #expect(read.createdAt == Date(timeIntervalSince1970: 1_798_675_200))
  }

  /// For the desktop's decoder: `WALLET_BACKUP_FILE=<path> swift test --filter BackupTests`.
  @Test(.enabled(if: ProcessInfo.processInfo.environment["WALLET_BACKUP_FILE"] != nil))
  func writesAFileForTheDesktop() async throws {
    let path = try #require(ProcessInfo.processInfo.environment["WALLET_BACKUP_FILE"])
    let sample = try BackupVector.load()
    // Published test words, which hold nothing.
    let phrase = try RecoveryPhrase(String(repeating: "abandon ", count: 11) + "about")
    #expect(try phrase.publicKey().hexText == sample.publicKeyHex)
    let backup = EncryptedBackup(phrase: phrase, name: "花のウォレット", createdAt: .now)
    try await backup.sealed(password: sample.password).write(to: URL(filePath: path))
  }

  /// None of these gets as far as the slow key, except the last ones.
  @Test func refusesEveryOtherFile() async throws {
    let sample = try BackupVector.load()
    let text = sample.file
    let changes: [(String, String)] = [
      (#""r":8"#, #""r":4"#), (#""N":131072"#, #""N":16384"#), (#""N":131072"#, #""N":"131072""#),
      (#""p":1"#, #""p":1,"p":1"#), (#""p":1"#, #""p":1,"\u0070":1"#), (#""p":1"#, #""p":1,"q":1"#),
      ("/v1", "/v2"), ("aes-256-gcm", "aes-128-gcm"), (#""keyLength":32,"#, ""),
      (#""salt":""#, #""salt":"A"#), (#""tag":""#, #""tag":" "#), ("}}", "}"), ("}}", "}}x"),
    ]
    var files = changes.map { Data(text.replacingOccurrences(of: $0, with: $1).utf8) }
    #expect(files.allSatisfy { $0 != Data(text.utf8) })
    files += [Data(), Data("[]".utf8), Data((text + String(repeating: " ", count: 65_536)).utf8)]
    // The public half is authenticated too: another nonce of the right form.
    let nonce = try #require(text.firstMatch(of: /"iv":"([^"]+)"/)).output.1
    let other = Data(repeating: 7, count: 12).base64EncodedString()
    files.append(Data(text.replacingOccurrences(of: nonce, with: other).utf8))
    for file in files {
      await #expect(throws: BackupProblem.locked, "\(String(decoding: file, as: UTF8.self))") {
        try await EncryptedBackup.open(file, password: sample.password)
      }
    }
  }

  @Test func measuresPasswordsAsTheDesktopDoes() {
    #expect(!EncryptedBackup.accepts(password: "elevenchars"))
    #expect(EncryptedBackup.accepts(password: "twelve chars"))
    #expect(EncryptedBackup.accepts(password: "電池電池電池電池電池電池"))
    #expect(EncryptedBackup.accepts(password: String(repeating: "x", count: 1024)))
    #expect(!EncryptedBackup.accepts(password: String(repeating: "x", count: 1025)))
  }

  @Test func stopsWhenThePersonLeaves() async {
    let phrase = RecoveryPhrase.generate()
    let work = Task {
      try await EncryptedBackup(phrase: phrase, name: nil, createdAt: .now).sealed(password: Self.password)
    }
    work.cancel()
    await #expect(throws: CancellationError.self) { try await work.value }
  }
}
