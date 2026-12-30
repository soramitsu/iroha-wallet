import Foundation
import Security
import Testing
import WalletCore

/// The real Keychain needs an app around it, so these run inside the sample app.
@Suite(.serialized)
struct KeychainVaultTests {
  private static let service = "jp.co.soramitsu.irohawallet.tests"
  private let vault = KeychainVault(service: service)
  private let phrase: RecoveryPhrase
  private let wallet: SavedWallet

  init() throws {
    Self.erase()
    phrase = RecoveryPhrase.generate(.twelve)
    wallet = SavedWallet(name: "Test", publicKey: try phrase.publicKey())
  }

  private static func erase() {
    SecItemDelete(
      [
        kSecClass: kSecClassGenericPassword, kSecAttrService: "\(service).signing-key",
        kSecUseDataProtectionKeychain: true,
      ] as CFDictionary)
  }

  @Test func keepsAWalletAndItsKey() throws {
    defer { Self.erase() }
    #expect(try vault.wallets().isEmpty)
    try vault.add(wallet, signingKey: phrase.signingKey())
    #expect(try vault.wallets().map(\.id) == [wallet.id])
    #expect(try vault.signingKey(of: wallet.id) == phrase.signingKey())
  }

  @Test func refusesTheSameWalletTwice() throws {
    defer { Self.erase() }
    try vault.add(wallet, signingKey: phrase.signingKey())
    let again = SavedWallet(name: "Again", publicKey: wallet.publicKey)
    #expect(throws: WalletError.walletAlreadySaved) { try vault.add(again, signingKey: phrase.signingKey()) }
    #expect(try vault.wallets().count == 1)
  }

  @Test func aMissingKeyIsAnError() {
    #expect(throws: WalletError.vault(.missingKey)) { try vault.signingKey(of: UUID()) }
  }

  @Test func nothingLeavesTheDevice() throws {
    defer { Self.erase() }
    try vault.add(wallet, signingKey: phrase.signingKey())
    var result: CFTypeRef?
    let status = SecItemCopyMatching(
      [
        kSecClass: kSecClassGenericPassword, kSecUseDataProtectionKeychain: true,
        kSecReturnAttributes: true, kSecReturnData: true, kSecMatchLimit: kSecMatchLimitAll,
      ] as CFDictionary, &result)
    #expect(status == errSecSuccess)
    let items = try #require(result as? [[CFString: Any]])
      .filter { ($0[kSecAttrService] as? String)?.hasPrefix(Self.service) == true }
    // One item, the key. The words are nowhere.
    #expect(items.count == 1)
    for item in items {
      #expect(item[kSecValueData] as? Data == (try phrase.signingKey()))
      #expect(item[kSecAttrSynchronizable] as? Bool != true)
      #expect(
        item[kSecAttrAccessible] as? String
          == kSecAttrAccessibleWhenUnlockedThisDeviceOnly as String)
    }
  }
}
