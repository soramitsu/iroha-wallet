import CryptoKit
import Foundation
import WalletCore

/// What an account signs outside of transactions (iroha/specs/account_signing_keys.md).
/// A key of its own does it, over a form that no transaction can have.
public enum OffchainSigning {
  public static let canonicalRequestDomain = "iroha:torii:canonical-request:v1"

  /// It comes back with the recovery phrase, and every app of this wallet derives the same.
  public static func key(from accountKey: Data) throws -> Curve25519.Signing.PrivateKey {
    let seed = HKDF<SHA256>.deriveKey(
      inputKeyMaterial: SymmetricKey(data: accountKey),
      info: Data("iroha:wallet:offchain-signing-key:v1".utf8), outputByteCount: 32
    )
    return try seed.withUnsafeBytes { try .init(rawRepresentation: $0) }
  }

  /// A message from a connected app. Its purpose is fixed here and never the app's choice.
  public static func message(
    _ bytes: Data, domain: String, account: Data, network: Data, generation: UInt32
  ) -> Data {
    var message = Data("iroha:offchain:v1\0".utf8)
    message.append(1)
    message.append(network)
    append(UInt32(account.count), to: &message)
    message.append(account)
    append(generation, to: &message)
    append(UInt32(domain.utf8.count), to: &message)
    message.append(contentsOf: domain.utf8)
    append(UInt64(bytes.count), to: &message)
    message.append(bytes)
    return message
  }

  private static func append(_ number: some FixedWidthInteger, to message: inout Data) {
    withUnsafeBytes(of: number.littleEndian) { message.append(contentsOf: $0) }
  }

  /// A signed request to a server is not a message, whatever an app calls it.
  public static func canSign(under domain: String) -> Bool {
    isReadable(domain) && domain != canonicalRequestDomain
  }

  /// A text that the person cannot read exactly could pass for another one.
  public static func isReadable(_ domain: String) -> Bool {
    let hidden: Set<Unicode.GeneralCategory> = [
      .control, .format, .surrogate, .lineSeparator, .paragraphSeparator,
    ]
    return !domain.isEmpty && domain.utf8.count <= 256
      && domain.trimmingCharacters(in: .whitespacesAndNewlines) == domain
      && domain.precomposedStringWithCanonicalMapping.unicodeScalars
        .elementsEqual(domain.unicodeScalars)
      && !domain.unicodeScalars.contains { hidden.contains($0.properties.generalCategory) }
  }
}

/// The key that the ledger holds for an account's messages.
public struct RegisteredSigningKey: Hashable, Sendable {
  public let publicKey: Data
  /// Goes up with every change, and every signature names it.
  public let generation: UInt32
}

extension ToriiReader {
  /// Nothing when the account never registered one.
  public func signingKey(of accountID: String) async throws -> RegisteredSigningKey? {
    let reply: HTTPReply
    do {
      reply = try await get(["v1", "accounts", accountID, "signing-key"])
    } catch WalletError.notOffered {
      return nil
    }
    let answer = try Self.exact(reply)
    let text = try require(answer["public_key"]?.string)
    try require(answer.object?.count == 2 && text.hasPrefix("ed0120") && text.count == 70)
    let publicKey = try require(Data(hexText: String(text.dropFirst(6))))
    try require("ed0120" + publicKey.hexText.uppercased() == text)
    let generation = try require(answer["generation"]?.number.flatMap(UInt32.init(exactly:)))
    try require(generation > 0)
    return RegisteredSigningKey(publicKey: publicKey, generation: generation)
  }
}
