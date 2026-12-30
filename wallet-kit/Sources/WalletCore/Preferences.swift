import Foundation

public enum Appearance: String, CaseIterable, Codable, Sendable { case system, light, dark }

/// A payment that was sent but has no block evidence yet. Holds no secret.
public struct PendingTransaction: Codable, Hashable, Identifiable, Sendable {
  public let hash: String
  public let accountID: String
  public let networkID: String
  public let sentAt: Date
  public var id: String { hash }

  public init(hash: String, accountID: String, networkID: String, sentAt: Date = .now) {
    self.hash = hash
    self.accountID = accountID
    self.networkID = networkID
    self.sentAt = sentAt
  }
}

/// Settings only. Keys and phrases never come here.
public struct Preferences: Codable, Equatable, Sendable {
  public var language: String?
  public var appearance = Appearance.system
  public var connection = WalletConnection(network: .taira)
  public var activeWallet: UUID?
  public var pending: [PendingTransaction] = []

  public init() {}
}

public protocol PreferencesStore: Sendable {
  func load() -> Preferences
  func save(_ preferences: Preferences)
  /// The identity pinned for each server. Throws when the record is damaged, so
  /// that damage never counts as a first visit.
  func loadIdentities() throws -> [String: NetworkIdentity]
  func saveIdentities(_ identities: [String: NetworkIdentity])
}

public struct DefaultsStore: PreferencesStore, @unchecked Sendable {
  private let defaults: UserDefaults

  public init(_ defaults: UserDefaults = .standard) { self.defaults = defaults }

  public func load() -> Preferences {
    defaults.data(forKey: "preferences")
      .flatMap { try? JSONDecoder().decode(Preferences.self, from: $0) } ?? Preferences()
  }

  public func save(_ preferences: Preferences) {
    defaults.set(try? JSONEncoder().encode(preferences), forKey: "preferences")
  }

  public func loadIdentities() throws -> [String: NetworkIdentity] {
    guard let stored = defaults.object(forKey: "network-identities") else { return [:] }
    guard let data = stored as? Data else { throw WalletError.unreadableAnswer }
    let identities = try JSONDecoder().decode([String: NetworkIdentity].self, from: data)
    guard identities.values.allSatisfy({ HashLiteral.hex($0.networkID) != nil }) else {
      throw WalletError.unreadableAnswer
    }
    return identities
  }

  public func saveIdentities(_ identities: [String: NetworkIdentity]) {
    defaults.set(try? JSONEncoder().encode(identities), forKey: "network-identities")
  }
}

/// Keeps settings until the app closes. For the sample app and for tests.
public final class MemoryStore: PreferencesStore, @unchecked Sendable {
  private let lock = NSLock()
  private var preferences: Preferences
  private var identities: [String: NetworkIdentity]

  public init(_ preferences: Preferences = Preferences(), identities: [String: NetworkIdentity] = [:]) {
    self.preferences = preferences
    self.identities = identities
  }

  public func load() -> Preferences { lock.withLock { preferences } }
  public func save(_ preferences: Preferences) { lock.withLock { self.preferences = preferences } }
  public func loadIdentities() -> [String: NetworkIdentity] { lock.withLock { identities } }
  public func saveIdentities(_ identities: [String: NetworkIdentity]) {
    lock.withLock { self.identities = identities }
  }
}
