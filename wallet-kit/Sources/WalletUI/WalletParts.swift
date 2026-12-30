import Foundation
import WalletCore

/// The state of one running app: the wallet, the place in it, a call, a connected app, and
/// the forms that take more than one step.
@MainActor
public struct WalletParts {
  public let model: WalletModel
  public let router: Router
  public let kaigi: KaigiModel
  public let connect: ConnectModel
  public let receive: ReceiveModel
  public let setup: SetupModel

  public init(model: WalletModel, media: (any KaigiMedia)? = nil) {
    self.model = model
    router = Router()
    kaigi = KaigiModel(model: model, engine: media ?? KaigiWebMedia())
    connect = ConnectModel(service: model.service)
    receive = ReceiveModel(wallet: model)
    setup = SetupModel(wallet: model)
  }

  /// `iroha://` links of a meeting or of an app that wants to connect. A link only fills
  /// a screen. Joining and connecting still take a tap.
  func open(_ url: URL) {
    guard !kaigi.isOnStage, model.action.phase == nil else { return }
    let link = url.absoluteString
    if (try? KaigiInvite(link)) != nil {
      router.open(.kaigi)
      kaigi.offer(link)
    } else if (try? ConnectLink(link)) != nil, let context = model.context {
      router.open(.connect)
      switch connect.phase {
      case .idle, .linked: connect.open(link, context)
      // Any page can open a link, so it never ends a connection.
      case .connecting, .offered, .approving, .connected: break
      }
    }
  }
}
