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
    WindowGroup {
      WalletRootView(parts)
        #if SAMPLE
          .task { await launch.open() }
        #endif
    }
    .commands { WalletCommands(model: parts.model, router: parts.router) }
  }
}
