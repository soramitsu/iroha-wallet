import CryptoKit
import Foundation

/// Seals what two people say to each other through the ledger. The boxes are the ones
/// of the desktop wallet, so either side can be any of the apps.
enum KaigiCrypto {
  private static let secretBox = "iroha-demo-kaigi-secret-box/v1"
  private static let sealedBox = "iroha-demo-kaigi-sealed-box/v1"
  private static let secretInfo = Data("iroha-demo-kaigi-secret-link-v1".utf8)
  private static let keyInfo = Data("iroha-demo-kaigi-link-v1".utf8)

  // MARK: For everyone with the link

  static func seal(_ message: JSONValue, secret: Data) throws -> JSONValue {
    let salt = Data.random(16)
    var box = try encrypt(message, key(secret, salt), salt)
    box["schema"] = .string(secretBox)
    return .object(box)
  }

  static func open(_ box: JSONValue?, secret: Data) throws -> JSONValue {
    let fields = try fields(of: box, secretBox, count: 5)
    return try decrypt(fields, key(secret, try bytes(fields, "saltBase64Url", 16)))
  }

  private static func key(_ secret: Data, _ salt: Data) -> SymmetricKey {
    HKDF<SHA256>.deriveKey(
      inputKeyMaterial: SymmetricKey(data: secret), salt: salt, info: secretInfo,
      outputByteCount: 32
    )
  }

  // MARK: For the host alone

  static func seal(_ message: JSONValue, to publicKey: Data) throws -> JSONValue {
    let own = Curve25519.KeyAgreement.PrivateKey()
    let salt = Data.random(16)
    var box = try encrypt(message, key(own, publicKey, salt), salt)
    box["schema"] = .string(sealedBox)
    box["ephemeralPublicKeyBase64Url"] = .string(own.publicKey.rawRepresentation.base64URL)
    return .object(box)
  }

  static func open(_ box: JSONValue?, with privateKey: Curve25519.KeyAgreement.PrivateKey) throws
    -> JSONValue
  {
    let fields = try fields(of: box, sealedBox, count: 6)
    let sender = try bytes(fields, "ephemeralPublicKeyBase64Url", 32)
    return try decrypt(
      fields, key(privateKey, sender, try bytes(fields, "saltBase64Url", 16))
    )
  }

  private static func key(
    _ own: Curve25519.KeyAgreement.PrivateKey, _ other: Data, _ salt: Data
  ) throws -> SymmetricKey {
    try own.sharedSecretFromKeyAgreement(with: .init(rawRepresentation: other))
      .hkdfDerivedSymmetricKey(
        using: SHA256.self, salt: salt, sharedInfo: keyInfo, outputByteCount: 32
      )
  }

  // MARK: AES-256-GCM

  private static func encrypt(_ message: JSONValue, _ key: SymmetricKey, _ salt: Data) throws
    -> [String: JSONValue]
  {
    let box = try AES.GCM.seal(JSONEncoder().encode(message), using: key)
    return [
      "saltBase64Url": .string(salt.base64URL),
      "ivBase64Url": .string(Data(box.nonce).base64URL),
      "ciphertextBase64Url": .string(box.ciphertext.base64URL),
      "authTagBase64Url": .string(box.tag.base64URL),
    ]
  }

  private static func decrypt(_ fields: [String: JSONValue], _ key: SymmetricKey) throws
    -> JSONValue
  {
    let box = try AES.GCM.SealedBox(
      nonce: .init(data: bytes(fields, "ivBase64Url", 12)),
      ciphertext: bytes(fields, "ciphertextBase64Url"), tag: bytes(fields, "authTagBase64Url", 16)
    )
    return try JSONDecoder().decode(JSONValue.self, from: AES.GCM.open(box, using: key))
  }

  private static func fields(of box: JSONValue?, _ schema: String, count: Int) throws
    -> [String: JSONValue]
  {
    guard let fields = box?.object, fields.count == count, fields["schema"] == .string(schema)
    else { throw KaigiProblem.unreadable }
    return fields
  }

  private static func bytes(_ fields: [String: JSONValue], _ name: String, _ count: Int? = nil)
    throws -> Data
  {
    guard let bytes = fields[name]?.string.flatMap(Data.init(base64URL:)), !bytes.isEmpty,
      count == nil || bytes.count == count
    else { throw KaigiProblem.unreadable }
    return bytes
  }
}
