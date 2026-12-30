import SwiftUI
import WalletCore
import WalletUI

#if SAMPLE
  import WalletSample
#else
  import WalletSDK
#endif

@main
struct WalletApp: App {
  private let parts: WalletParts

  #if SAMPLE
    private let launch: SampleLaunch

    init() {
      launch = SampleLaunch()
      parts = launch.parts
      Snapshot.start(launch)
    }
  #else
    init() {
      let vault = KeychainVault()
      parts = WalletParts(
        model: WalletModel(service: LiveWalletService(vault: vault), vault: vault, store: DefaultsStore())
      )
    }
  #endif

  var body: some Scene {
    Window("Iroha Wallet", id: "wallet") {
      WalletRootView(parts)
        .frame(minWidth: 460, minHeight: 560)
        #if SAMPLE
          .task { if launch["snapshot"] == nil { await launch.open() } }
        #endif
    }
    .windowStyle(.hiddenTitleBar)
    .defaultSize(width: 1180, height: 820)
    .commands { WalletCommands(model: parts.model, router: parts.router) }

    Settings { WalletSettingsWindow(model: parts.model) }
  }
}
