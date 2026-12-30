import CryptoKit
import Foundation
import Security

public struct SavedWallet: Codable, Hashable, Identifiable, Sendable {
  public let id: UUID
  public var name: String
  public let publicKey: Data
  public let createdAt: Date

  public init(id: UUID = UUID(), name: String, publicKey: Data, createdAt: Date = .now) {
    self.id = id
    self.name = name
    self.publicKey = publicKey
    self.createdAt = createdAt
  }
}

/// Holds the signing keys on this device, and never the recovery phrases. It also holds the
/// list of wallets, so a listed wallet always has its key.
public protocol WalletVault: Sendable {
  func wallets() throws -> [SavedWallet]
  func add(_ wallet: SavedWallet, signingKey: Data) throws
  func signingKey(of id: SavedWallet.ID) throws -> Data
}

public enum VaultProblem: Equatable, Sendable {
  case missingKey, unavailable, failed
}

/// Keychain items that never leave this device, not even in a backup.
public struct KeychainVault: WalletVault {
  private let service: String

  public init(service: String = "jp.co.soramitsu.irohawallet") { self.service = service }

  private func query(_ id: UUID? = nil) -> [CFString: Any] {
    var query: [CFString: Any] = [
      kSecClass: kSecClassGenericPassword,
      kSecAttrService: "\(service).signing-key",
      kSecAttrSynchronizable: false,
      // On a Mac, the older login keychain cannot keep an item on this device only.
      kSecUseDataProtectionKeychain: true,
    ]
    if let id { query[kSecAttrAccount] = id.uuidString }
    return query
  }

  public func wallets() throws -> [SavedWallet] {
    var query = query()
    query[kSecMatchLimit] = kSecMatchLimitAll
    query[kSecReturnAttributes] = true
    var result: CFTypeRef?
    let status = SecItemCopyMatching(query as CFDictionary, &result)
    if status == errSecItemNotFound { return [] }
    try Self.check(status)
    let items = result as? [[CFString: Any]] ?? []
    return try items.map { item in
      guard let data = item[kSecAttrGeneric] as? Data else { throw WalletError.vault(.failed) }
      return try JSONDecoder().decode(SavedWallet.self, from: data)
    }
    .sorted { $0.createdAt < $1.createdAt }
  }

  public func add(_ wallet: SavedWallet, signingKey: Data) throws {
    guard try !wallets().contains(where: { $0.publicKey == wallet.publicKey }) else {
      throw WalletError.walletAlreadySaved
    }
    var item = query(wallet.id)
    item[kSecAttrAccessible] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
    item[kSecAttrGeneric] = try JSONEncoder().encode(wallet)
    item[kSecValueData] = signingKey
    try Self.check(SecItemAdd(item as CFDictionary, nil))
  }

  public func signingKey(of id: UUID) throws -> Data {
    var query = query(id)
    query[kSecReturnData] = true
    var result: CFTypeRef?
    try Self.check(SecItemCopyMatching(query as CFDictionary, &result))
    guard let data = result as? Data else { throw WalletError.vault(.failed) }
    return data
  }

  private static func check(_ status: OSStatus) throws {
    switch status {
    case errSecSuccess: return
    case errSecItemNotFound: throw WalletError.vault(.missingKey)
    case errSecMissingEntitlement, errSecInteractionNotAllowed, errSecNotAvailable:
      throw WalletError.vault(.unavailable)
    default: throw WalletError.vault(.failed)
    }
  }
}

/// Forgets everything when the app closes. For the sample app and for tests.
public final class MemoryVault: WalletVault, @unchecked Sendable {
  private let lock = NSLock()
  private var items: [(wallet: SavedWallet, key: Data)] = []

  public init() {}

  public func wallets() -> [SavedWallet] { lock.withLock { items.map(\.wallet) } }

  public func add(_ wallet: SavedWallet, signingKey: Data) throws {
    try lock.withLock {
      guard !items.contains(where: { $0.wallet.publicKey == wallet.publicKey }) else {
        throw WalletError.walletAlreadySaved
      }
      items.append((wallet, signingKey))
    }
  }

  public func signingKey(of id: UUID) throws -> Data {
    guard let item = lock.withLock({ items.first { $0.wallet.id == id } }) else {
      throw WalletError.vault(.missingKey)
    }
    return item.key
  }
}
