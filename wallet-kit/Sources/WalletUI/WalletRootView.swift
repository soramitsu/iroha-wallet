import SwiftUI
import WalletCore
import WalletDesign

/// The whole app, for a phone, a tablet and a Mac window.
public struct WalletRootView: View {
  private let parts: WalletParts
  private var model: WalletModel { parts.model }
  private var router: Router { parts.router }
  @Environment(\.scenePhase) private var phase

  public init(_ parts: WalletParts) { self.parts = parts }

  public var body: some View {
    GeometryReader { proxy in
      let isCompact = proxy.size.width < 720
      Group {
        if isCompact { PhoneShell() } else { WideShell() }
      }
      .environment(\.isCompact, isCompact)
      .onChange(of: isCompact, initial: true) { router.layoutChanged(isCompact: isCompact) }
    }
    .overlay { if parts.kaigi.isOnStage { CallStage() } }
    .actionSheet(model)
    .connectSheet(parts)
    .walletEnvironment(model, isInCall: parts.kaigi.isOnStage)
    .environment(router)
    .environment(parts.kaigi)
    .environment(parts.connect)
    .environment(parts.receive)
    .environment(parts.setup)
    .background { WalletBackdrop() }
    .onOpenURL { parts.open($0) }
    // A new wallet, server or approved identity needs fresh reads.
    .task(id: model.context) { await model.refresh() }
    // A connected app was told one account on one network.
    .onChange(of: model.context) { parts.connect.close() }
    .onChange(of: phase) { _, phase in
      if phase == .active, model.report?.access == .offline { Task { await model.refresh() } }
    }
  }
}

extension View {
  /// Language, direction, theme and tint, for the app and for its settings window.
  /// A call is dark, whatever the rest of the app wears.
  public func walletEnvironment(_ model: WalletModel, isInCall: Bool = false) -> some View {
    modifier(WalletEnvironment(model: model, isInCall: isInCall))
  }
}

private struct WalletEnvironment: ViewModifier {
  let model: WalletModel
  let isInCall: Bool

  func body(content: Content) -> some View {
    let language = model.language
    let scheme: ColorScheme? =
      switch model.preferences.appearance {
      case .system: nil
      case .light: .light
      case .dark: .dark
      }
    content
      .environment(model)
      .environment(\.locale, language.locale)
      .environment(\.layoutDirection, language.isRightToLeft ? .rightToLeft : .leftToRight)
      .tint(WalletColor.accentStrong)
      .preferredColorScheme(isInCall ? .dark : scheme)
      .onChange(of: model.connection, initial: true) {
        Wording.networkName = model.connection.network.shortName
      }
  }
}

/// The screen of a feature, or of a page inside one.
struct PageView: View {
  let page: Router.Page

  var body: some View {
    switch page {
    case .feature(let feature): FeatureScreen(feature: feature)
    case .activity(let item): ActivityDetailScreen(item: item)
    case .referendum(let id): ReferendumScreen(id: id)
    case .newReferendum: NewReferendumScreen()
    case .escrow(let id): EscrowScreen(id: id)
    case .setup: SetupScreen()
    }
  }
}

struct FeatureScreen: View {
  let feature: WalletFeature
  @Environment(WalletModel.self) private var model

  var body: some View {
    if feature.requiresAccount, model.activeWallet == nil {
      SetupScreen()
    } else {
      switch feature {
      case .account: AccountScreen()
      case .wallet: WalletScreen()
      case .activity: ActivityScreen()
      case .send: SendScreen(wallet: model)
      case .receive: ReceiveScreen()
      case .kaigi: KaigiScreen()
      case .staking: StakingScreen()
      case .subscriptions: SubscriptionsScreen()
      case .governance: ParliamentScreen()
      case .courts: CourtsScreen()
      case .stats: StatsScreen()
      case .soracloud: SoraCloudScreen()
      case .vpn: VPNScreen()
      case .explore: ExploreScreen()
      case .sccp: BridgeScreen()
      case .offline: OfflineScreen()
      case .connect: ConnectScreen()
      case .settings: SettingsScreen()
      }
    }
  }
}
