import SwiftUI
import WalletCore
import WalletDesign

// MARK: Phone

struct PhoneShell: View {
  @Environment(Router.self) private var router
  @State private var isTyping = false

  var body: some View {
    @Bindable var router = router
    NavigationStack(path: $router.stack) {
      Group {
        switch router.root {
        case .feature(let feature): FeatureScreen(feature: feature)
        case .more: MoreScreen()
        }
      }
      .navigationDestination(for: Router.Page.self) { PageView(page: $0) }
    }
    // On top of a keyboard the bar would cover the field that is being filled in.
    .safeAreaInset(edge: .bottom, spacing: 0) { if !isTyping { TabBar() } }
    #if os(iOS)
      .onReceive(keyboard(UIResponder.keyboardWillShowNotification)) { _ in isTyping = true }
      .onReceive(keyboard(UIResponder.keyboardWillHideNotification)) { _ in isTyping = false }
    #endif
  }

  #if os(iOS)
    private func keyboard(_ name: Notification.Name) -> NotificationCenter.Publisher {
      NotificationCenter.default.publisher(for: name)
    }
  #endif
}

private struct TabBar: View {
  @Environment(Router.self) private var router

  var body: some View {
    HStack(spacing: 0) {
      ForEach(Router.tabs, id: \.self) { tab in
        let isSelected = tab == router.root
        Button { router.select(tab) } label: {
          VStack(spacing: 4) {
            IconTile(icon: icon(tab), isSelected: isSelected)
            Text(title(tab))
              .type(
                WalletType.label.with(size: 11),
                isSelected ? WalletColor.textStrong : WalletColor.textMuted
              )
              .lineLimit(1)
              .minimumScaleFactor(0.7)
          }
          .frame(maxWidth: .infinity, minHeight: 54)
          .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
      }
    }
    // The bar keeps its size; larger text opens the large-content viewer instead.
    .dynamicTypeSize(...DynamicTypeSize.xLarge)
    .padding(.horizontal, 8)
    .padding(.top, 6)
    .background {
      Rectangle().fill(WalletColor.surface)
        .overlay(alignment: .top) { Hairline() }
        .ignoresSafeArea(edges: .bottom)
    }
  }

  private func title(_ tab: Router.Root) -> String {
    if case .feature(let feature) = tab { t(feature.navKey) } else { t("More") }
  }

  private func icon(_ tab: Router.Root) -> WalletIcon {
    if case .feature(let feature) = tab { feature.icon } else { .menu }
  }
}

struct IconTile: View {
  let icon: WalletIcon
  var isSelected = false

  var body: some View {
    IconView(icon, size: 18)
      .foregroundStyle(isSelected ? AnyShapeStyle(.white) : AnyShapeStyle(WalletColor.textMuted))
      .frame(width: 32, height: 32)
      .background {
        if isSelected {
          RoundedRectangle(cornerRadius: 10, style: .continuous).fill(WalletGradient.accent)
        }
      }
  }
}

/// Everything a phone reaches without a tab.
struct MoreScreen: View {
  @Environment(Router.self) private var router
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(t("More")) {
      if let wallet = model.activeWallet, let accountID = model.accountID(of: wallet) {
        LinkRow { router.open(.account) } label: {
          AccountLabel(accountID: accountID, name: wallet.name)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .panelBackground()
      }
      ForEach(groups, id: \.title) { group in
        VStack(alignment: .leading, spacing: 8) {
          Text(group.title).type(WalletType.label, WalletColor.textMuted)
            .padding(.leading, 6)
            .accessibilityAddTraits(.isHeader)
          VStack(spacing: 0) {
            ForEach(group.features) { feature in
              if feature != group.features.first { Hairline().padding(.leading, 62) }
              row(feature)
            }
          }
          .panelBackground()
        }
      }
    }
  }

  private var groups: [(title: String, features: [WalletFeature])] {
    let tabs: Set<WalletFeature> = [.wallet, .send, .receive]
    return WalletNavGroup.allCases.map { group in
      (t(group.labelKey), group.features.filter { !tabs.contains($0) })
    }
    .filter { !$0.1.isEmpty } + [(t("Settings"), [.connect, .settings])]
  }

  private func row(_ feature: WalletFeature) -> some View {
    LinkRow { router.open(feature) } label: {
      HStack(spacing: 14) {
        IconView(feature.icon, size: 19)
          .foregroundStyle(WalletColor.accentStrong)
          .frame(width: 34, height: 34)
          .background(WalletColor.accentSoft, in: RoundedRectangle(cornerRadius: 10))
        VStack(alignment: .leading, spacing: 2) {
          Text(t(feature.navKey)).type(WalletType.strong, WalletColor.textStrong)
          Text(t(feature.subtitleKey)).type(WalletType.body.with(size: 13), WalletColor.textMuted)
        }
        .multilineTextAlignment(.leading)
        .fixedSize(horizontal: false, vertical: true)
      }
    }
    .padding(.horizontal, 14)
    .padding(.vertical, 8)
  }
}

// MARK: Tablet and Mac

struct WideShell: View {
  @Environment(Router.self) private var router

  var body: some View {
    HStack(spacing: 0) {
      Sidebar()
      Group {
        if let page = router.stack.last {
          PageView(page: page).id(page)
        } else if let feature = router.currentFeature {
          FeatureScreen(feature: feature).id(feature)
        }
      }
      .frame(maxWidth: .infinity, maxHeight: .infinity)
      .transition(.opacity)
    }
  }
}

private struct Sidebar: View {
  @Environment(Router.self) private var router
  @Environment(WalletModel.self) private var model
  private let openSettings = OpenWalletSettings()

  var body: some View {
    VStack(alignment: .leading, spacing: 0) {
      HStack(spacing: 10) {
        BrandMark().frame(width: 28, height: 28)
        Text(verbatim: "Iroha Wallet").type(WalletType.heading.with(size: 17), WalletColor.textStrong)
      }
      .padding(.horizontal, 20)
      .padding(.top, topInset)
      .padding(.bottom, 14)

      ScrollViewReader { proxy in
        ScrollView { groups }
          // A shortcut or a link can open a page whose row is out of sight.
          .onAppear { proxy.scrollTo(router.currentFeature) }
          .onChange(of: router.currentFeature) { _, feature in
            withAnimation { proxy.scrollTo(feature) }
          }
      }

      Hairline()
      VStack(alignment: .leading, spacing: 2) {
        SidebarRow(feature: .connect)
        networkRow
        accountRow
      }
      .padding(10)
    }
    .frame(width: 232)
    .background {
      Rectangle().fill(WalletColor.surface)
        .overlay(alignment: .trailing) { Rectangle().fill(WalletColor.border).frame(width: 1) }
        .ignoresSafeArea()
    }
  }

  private var groups: some View {
    VStack(alignment: .leading, spacing: 18) {
      ForEach(WalletNavGroup.allCases, id: \.self) { group in
        VStack(alignment: .leading, spacing: 2) {
          Text(t(group.labelKey)).type(WalletType.label, WalletColor.textMuted)
            .padding(.leading, 12)
            .padding(.bottom, 4)
            .accessibilityAddTraits(.isHeader)
          ForEach(group.features) { SidebarRow(feature: $0).id($0) }
        }
      }
    }
    .padding(.horizontal, 10)
    .padding(.bottom, 16)
  }

  /// Leaves room for a Mac window's three buttons.
  private var topInset: CGFloat {
    #if os(macOS)
      40
    #else
      18
    #endif
  }

  private var networkRow: some View {
    let status = Wording.network(model.report)
    return Button { openSettings() } label: {
      HStack(spacing: 10) {
        Circle().fill(status.tone.color).frame(width: 9, height: 9).frame(width: 32)
        VStack(alignment: .leading, spacing: 1) {
          Text(model.connection.network.shortName).type(WalletType.strong.with(size: 14), WalletColor.textStrong)
          Text(status.text).type(WalletType.body.with(size: 12), WalletColor.textMuted)
        }
        .lineLimit(1)
        Spacer(minLength: 0)
      }
      .padding(.horizontal, 6)
      .frame(minHeight: 46)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    .accessibilityElement(children: .combine)
    .accessibilityHint(t("Open settings"))
  }

  @ViewBuilder private var accountRow: some View {
    if let wallet = model.activeWallet, let accountID = model.accountID(of: wallet) {
      Button { router.open(.account) } label: {
        AccountLabel(accountID: accountID, name: wallet.name, size: .small)
          .padding(.horizontal, 9)
          .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
          .contentShape(Rectangle())
      }
      .buttonStyle(.plain)
    }
  }
}

private struct SidebarRow: View {
  let feature: WalletFeature
  @Environment(Router.self) private var router
  @State private var isHovered = false

  var body: some View {
    let isSelected = router.currentFeature == feature
    Button { router.open(feature) } label: {
      HStack(spacing: 10) {
        IconTile(icon: feature.icon, isSelected: isSelected)
        Text(t(feature.navKey))
          .type(
            WalletType.strong.with(size: 14), isSelected ? WalletColor.textStrong : WalletColor.text
          )
          .lineLimit(1)
          .minimumScaleFactor(0.8)
        Spacer(minLength: 0)
      }
      .padding(.horizontal, 6)
      .frame(minHeight: 44)
      .background {
        RoundedRectangle(cornerRadius: 13, style: .continuous)
          .fill(isSelected ? WalletColor.accentSoft : WalletColor.surfaceSoft)
          .opacity(isSelected || isHovered ? 1 : 0)
      }
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    .onHover { isHovered = $0 }
    .accessibilityAddTraits(isSelected ? .isSelected : [])
  }
}
