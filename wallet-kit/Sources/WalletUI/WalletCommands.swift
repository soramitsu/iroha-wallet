import SwiftUI
import WalletCore
import WalletDesign

/// The menu bar of a Mac, and the keyboard shortcuts of an iPad.
public struct WalletCommands: Commands {
  private let model: WalletModel
  private let router: Router

  public init(model: WalletModel, router: Router) {
    self.model = model
    self.router = router
  }

  public var body: some Commands {
    CommandGroup(replacing: .newItem) {
      Button(t("Add another wallet")) {
        router.open(.account)
        router.push(.setup)
      }
      .keyboardShortcut("n")
    }
    CommandGroup(after: .pasteboard) {
      Button(t("Copy address")) {
        if let accountID = model.context?.accountID { Pasteboard.copy(accountID) }
      }
      .keyboardShortcut("c", modifiers: [.command, .shift])
      .disabled(model.context == nil)
    }
    CommandMenu(t("Navigate")) {
      let features = WalletNavGroup.allCases.flatMap(\.features)
      ForEach(Array(features.enumerated()), id: \.element) { index, feature in
        if index < 9 {
          item(feature).keyboardShortcut(KeyEquivalent(Character("\(index + 1)")))
        } else {
          item(feature)
        }
      }
      Divider()
      item(.activity).keyboardShortcut("y")
      item(.account)
      item(.connect)
      Divider()
      Button(t("Refresh")) { Task { await model.refresh() } }
        .keyboardShortcut("r")
        .disabled(model.context == nil)
    }
  }

  private func item(_ feature: WalletFeature) -> some View {
    Button(t(feature.titleKey)) { router.open(feature) }
      .disabled(model.action.phase != nil)
  }
}

/// The Mac's settings window.
public struct WalletSettingsWindow: View {
  private let model: WalletModel
  @State private var router = Router()

  public init(model: WalletModel) { self.model = model }

  public var body: some View {
    SettingsScreen()
      .safeAreaPadding(.top, 10)
      .walletEnvironment(model)
      .environment(router)
      .environment(\.isCompact, true)
      .frame(minWidth: 520, idealWidth: 560, minHeight: 480, idealHeight: 720)
  }
}
