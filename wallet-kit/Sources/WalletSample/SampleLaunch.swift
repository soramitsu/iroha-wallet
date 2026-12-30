import Foundation
import WalletCore
import WalletDesign
import WalletUI

/// Starts a sample app on a chosen screen, for looking at it and for pictures:
/// `-screen receive -theme dark -lang ja -data empty`. The real app has no such
/// arguments, because it does not link this file.
@MainActor
public struct SampleLaunch {
  public let parts: WalletParts
  private var model: WalletModel { parts.model }
  private var router: Router { parts.router }
  private let values: [String: String]

  public init(arguments: [String] = ProcessInfo.processInfo.arguments) {
    var values: [String: String] = [:]
    for (name, value) in zip(arguments, arguments.dropFirst()) where name.hasPrefix("-") {
      values[String(name.dropFirst())] = value
    }
    self.values = values

    var preferences = Preferences()
    preferences.appearance = values["theme"].flatMap(Appearance.init) ?? .system
    preferences.language = values["lang"].map { WalletLanguage.preferred([$0]).id }
    let fees = values["review"] == "changed" ? ["0.0021", "0.0065"] : ["0.0021"]
    let model = WalletModel(
      service: SampleService(
        values["data"].flatMap(SampleService.Scenario.init) ?? .normal, driver: SampleDriver(fees: fees)
      ),
      vault: values["screen"] == "welcome" ? MemoryVault() : SampleData.vault(),
      store: MemoryStore(preferences)
    )
    parts = WalletParts(model: model, media: SampleMedia())
  }

  /// The value of any other argument, such as `-snapshot`.
  public subscript(name: String) -> String? { values[name] }

  /// Goes to the screen that the arguments name, once the first reads are in.
  public func open() async {
    switch values["screen"] {
    case "referendum": router.open(.governance); router.push(.referendum("park-lights-1f2e3d4c5b6a"))
    case "question": router.open(.governance); router.push(.newReferendum)
    case "escrow":
      router.open(.courts)
      let context = model.context
      if let context, let first = try? await model.service.courts(context).escrows.first {
        router.push(.escrow(first.id))
      }
    case "setup": router.open(.account); router.push(.setup)
    case "words", "protect", "restore", "unlock", "found": await setUp()
    case "payment-code":
      router.open(.receive)
      parts.receive.asksAmount = true
      parts.receive.amount = "120.5"
      parts.receive.note = "Two tickets"
    case "more": router.select(.more)
    case "invite", "call":
      router.open(.kaigi)
      await model.refresh()
      parts.kaigi.offer(SampleMeeting.host.invite.link)
      if let context = model.context { await parts.kaigi.open(context) }
      if values["screen"] == "call", let context = model.context {
        await answering { await parts.kaigi.join(as: "Aoi", context) }
      }
    case "meeting":
      router.open(.kaigi)
      await model.refresh()
      if let context = model.context {
        await answering {
          await parts.kaigi.start(as: "Aoi", title: "Tea and planning", startsAt: nil, context)
        }
      }
    case "pairing", "request":
      router.open(.connect)
      await model.refresh()
      guard let context = model.context else { break }
      parts.connect.open(SampleConnectSession.link(for: context), context)
      await parts.connect.connect(context)
      if values["screen"] == "request" { await parts.connect.approve() }
    case "detail": router.push(.activity(SampleData.activity(page: 0)[0]))
    case let name?: if let feature = WalletFeature(rawValue: name) { router.open(feature) }
    case nil: break
    }
    if values["review"] != nil { await review() }
  }

  /// Stops at one step of making or restoring a wallet.
  private func setUp() async {
    let setup = parts.setup
    var file = Data()
    if values["screen"] == "found" {
      setup.name = "Travel"
      setup.makePhrase()
      (setup.password, setup.repeatedPassword) = ("sample password", "sample password")
      await setup.seal()
      file = setup.sealedFile ?? file
    }
    router.open(.account)
    router.push(.setup)
    // The screen forgets everything whenever it leaves, and a new stack may move it once.
    try? await Task.sleep(for: .seconds(1))
    switch values["screen"] {
    case "words", "protect":
      setup.makePhrase()
      if values["screen"] == "protect" { setup.protect() }
    case "restore": setup.mode = .restore
    default:
      setup.mode = .restore
      setup.choose { file }
      setup.password = "sample password"
      if !file.isEmpty { await setup.unlock() }
    }
  }

  /// Approves the transaction that a call needs, as the person would.
  private func answering(_ steps: @escaping @MainActor () async -> Void) async {
    let call = Task { await steps() }
    for _ in 0..<200 {
      if case .review = model.action.phase {
        await model.action.confirm()
        return await call.value
      }
      try? await Task.sleep(for: .milliseconds(20))
    }
  }

  private func review() async {
    await model.refresh()
    guard let context = model.context else { return }
    let transfer = WalletAction.Transfer(
      assetID: AssetID.xor, recipient: SampleData.people[0], amount: SampleData.amount("120.5"),
      memo: "Thanks for lunch"
    )
    await model.action.start(.transfer(transfer), context)
    if values["review"] == "changed" || values["review"] == "done" { await model.action.confirm() }
  }
}
