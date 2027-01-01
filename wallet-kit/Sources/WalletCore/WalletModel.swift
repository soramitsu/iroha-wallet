import Foundation
import Observation
import WalletDesign

/// The state shared by every screen: wallets, network, balances and settings.
@MainActor @Observable
public final class WalletModel {
  public let service: any WalletService
  public let holdings = Resource<[Holding]>()
  public let activity = Resource<Page<ActivityItem>>()
  public let action: ActionFlow

  public private(set) var wallets: [SavedWallet] = []
  public private(set) var vaultProblem: VaultProblem?
  public private(set) var report: EndpointReport?
  public private(set) var isCheckingNetwork = false
  public private(set) var isLoadingMore = false
  public private(set) var preferences: Preferences {
    didSet { store.save(preferences) }
  }

  @ObservationIgnored private let vault: any WalletVault
  @ObservationIgnored private let store: any PreferencesStore
  private var identities: [String: NetworkIdentity]
  private var identitiesAreDamaged = false
  @ObservationIgnored private var networkGeneration = 0

  public init(service: any WalletService, vault: any WalletVault, store: any PreferencesStore) {
    self.service = service
    self.vault = vault
    self.store = store
    preferences = store.load()
    identities = [:]
    action = ActionFlow(service: service)
    do { identities = try store.loadIdentities() } catch { identitiesAreDamaged = true }
    Localizer.shared.select(language)
    loadWallets()
    action.onOutcome = { [weak self] outcome, context in self?.record(outcome, context) }
  }

  // MARK: Wallets

  public var activeWallet: SavedWallet? {
    wallets.first { $0.id == preferences.activeWallet } ?? wallets.first
  }

  public var context: WalletContext? {
    activeWallet.flatMap { wallet in
      accountID(of: wallet).map {
        WalletContext(
          wallet: wallet, accountID: $0, connection: connection,
          identity: identities[connection.server.absoluteString]
        )
      }
    }
  }

  public func accountID(of wallet: SavedWallet) -> String? {
    try? service.accountID(for: wallet.publicKey, on: connection.network)
  }

  private func loadWallets() {
    do {
      wallets = try vault.wallets()
      vaultProblem = nil
    } catch {
      if case .vault(let problem) = WalletError(error) { vaultProblem = problem }
    }
  }

  public func save(_ phrase: RecoveryPhrase, name: String) throws {
    let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
    let wallet = SavedWallet(
      name: trimmed.isEmpty ? "\(t("Wallet")) \(wallets.count + 1)" : trimmed,
      publicKey: try phrase.publicKey()
    )
    try vault.add(wallet, signingKey: phrase.signingKey())
    loadWallets()
    activate(wallet)
  }

  /// The root view refreshes whenever the wallet or the server changes.
  public func activate(_ wallet: SavedWallet) {
    guard wallet.id != preferences.activeWallet else { return }
    preferences.activeWallet = wallet.id
    clearAccountData()
  }

  /// What the wallet page suggests first, if anything.
  public enum NextStep: Sendable { case checkPayment, receiveFunds }

  public var nextStep: NextStep? {
    if !pending.isEmpty { return .checkPayment }
    return holdings.value?.isEmpty == true ? .receiveFunds : nil
  }

  // MARK: Settings

  public var language: WalletLanguage {
    WalletLanguage.all.first { $0.id == preferences.language } ?? .preferred()
  }

  public func choose(_ language: WalletLanguage) {
    preferences.language = language.id
    Localizer.shared.select(language)
  }

  public func choose(_ appearance: Appearance) { preferences.appearance = appearance }

  public var connection: WalletConnection { preferences.connection }

  public func connect(to connection: WalletConnection) {
    guard connection != self.connection else { return }
    preferences.connection = connection
    report = nil
    clearAccountData()
  }

  // MARK: Network

  public func checkNetwork() async {
    networkGeneration += 1
    let current = networkGeneration
    let connection = connection
    let key = connection.server.absoluteString
    isCheckingNetwork = true
    var found = await service.inspect(connection, expected: identities[key])
    guard current == networkGeneration else { return }
    isCheckingNetwork = false
    if let proven = found.provenIdentity, !identitiesAreDamaged, found.expected != proven {
      // A first visit is pinned. TAIRA is reset now and then, so its official
      // server is followed. Any other change waits for the owner in Settings.
      let isFollowed = connection.network == .taira && connection.isOfficial
      if found.expected == nil || isFollowed {
        pin(proven, for: key)
        found = found.expecting(proven)
      }
    }
    report = found
  }

  /// A changed identity that the owner can accept in Settings.
  public var identityAwaitingApproval: NetworkIdentity? {
    guard let report, let proven = report.provenIdentity, report.expected != proven else {
      return nil
    }
    return proven
  }

  public func approveIdentity() {
    guard let report, let proven = identityAwaitingApproval else { return }
    identitiesAreDamaged = false
    pin(proven, for: report.connection.server.absoluteString)
    self.report = report.expecting(proven)
  }

  private func pin(_ identity: NetworkIdentity, for server: String) {
    identities[server] = identity
    store.saveIdentities(identities)
  }

  public func availability(of kind: WalletAction.Kind) -> ActionAvailability {
    if !service.supportedActions.contains(kind) { return .notInThisApp }
    guard let report else { return .checkingNetwork }
    if report.access != .readWrite { return .writesBlocked(report.status) }
    return report.supports(kind.operations) ? .available : .notOffered
  }

  // MARK: Account data

  private func clearAccountData() {
    holdings.reset()
    activity.reset()
    action.close()
  }

  public func refresh() async {
    if report?.access != .readWrite { await checkNetwork() }
    guard let context else { return }
    let service = service
    async let balances: Void = holdings.load { try await service.holdings(context) }
    async let latest: Void = activity.load { try await service.activity(context, after: nil) }
    async let checks: Void = checkPending()
    _ = await (balances, latest, checks)
  }

  public func loadMoreActivity() async {
    guard let context, let cursor = activity.value?.next, !isLoadingMore else { return }
    isLoadingMore = true
    defer { isLoadingMore = false }
    guard let page = try? await service.activity(context, after: cursor) else { return }
    guard context == self.context, activity.value?.next == cursor else { return }
    activity.update { shown in
      let known = Set(shown.items.map(\.id))
      shown = Page(shown.items + page.items.filter { !known.contains($0.id) }, next: page.next)
    }
  }

  public func balance(of assetID: String) -> TokenAmount? {
    guard let holdings = holdings.value else { return nil }
    return holdings.first { $0.assetID == assetID && $0.dataspace == nil }?.quantity ?? .zero
  }

  // MARK: Payments without evidence yet

  public var pending: [PendingTransaction] {
    preferences.pending.filter {
      $0.accountID == context?.accountID && $0.networkID == context?.identity?.networkID
    }
  }

  private func record(_ outcome: ActionOutcome, _ context: WalletContext) {
    switch outcome {
    case .pending(let hash):
      guard let networkID = context.identity?.networkID,
        !preferences.pending.contains(where: { $0.hash == hash })
      else { return }
      preferences.pending.append(
        PendingTransaction(hash: hash, accountID: context.accountID, networkID: networkID)
      )
    case .finalized(let hash, _), .rejected(let hash?, _):
      preferences.pending.removeAll { $0.hash == hash }
      if context == self.context { Task { await refresh() } }
    case .rejected, .reviewChanged:
      break
    }
  }

  public func checkPending() async {
    guard let context else { return }
    for item in pending {
      guard let outcome = try? await service.outcome(of: item.hash, context),
        outcome != .pending(hash: item.hash)
      else { continue }
      preferences.pending.removeAll { $0.hash == item.hash }
    }
  }
}
