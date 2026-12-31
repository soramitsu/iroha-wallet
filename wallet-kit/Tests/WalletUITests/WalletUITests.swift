import Foundation
import SwiftUI
import Testing
import WalletCore
import WalletDesign
import WalletSample
import WebKit

@testable import WalletUI

@MainActor
struct RouterTests {
  @Test func aPhoneKeepsItsTabsAndPushesTheRest() {
    let router = Router()
    router.layoutChanged(isCompact: true)
    router.open(.staking)
    #expect(router.root == .feature(.wallet))
    #expect(router.stack == [.feature(.staking)])
    router.open(.receive)
    #expect(router.root == .feature(.receive))
    #expect(router.stack.isEmpty)
  }

  @Test func keepsThePlaceWhenAWindowChangesItsLayout() {
    let router = Router()
    router.open(.governance)
    router.push(.referendum("r"))
    router.layoutChanged(isCompact: true)
    #expect(router.root == .more)
    #expect(router.stack == [.feature(.governance), .referendum("r")])
    router.layoutChanged(isCompact: false)
    #expect(router.root == .feature(.governance))
    #expect(router.stack == [.referendum("r")])
  }

  @Test func leavesTheListOfMoreInAWideWindow() {
    let router = Router()
    router.layoutChanged(isCompact: true)
    router.select(.more)
    router.layoutChanged(isCompact: false)
    #expect(router.root == .feature(.wallet))
  }

  @Test func aLinkFillsItsScreenAndNothingMore() async throws {
    let parts = SampleLaunch(arguments: []).parts
    await parts.model.refresh()
    let context = try #require(parts.model.context)

    let meeting = SampleMeeting.host.invite.link
    parts.open(try #require(URL(string: meeting)))
    #expect(parts.router.currentFeature == .kaigi)
    #expect(parts.kaigi.link == meeting)
    #expect(parts.kaigi.phase == .idle)

    for scheme in ["iroha:", "irohaconnect:"] {
      parts.router.open(.wallet)
      let app = scheme + SampleConnectSession.link(for: context).dropFirst(6)
      parts.open(try #require(URL(string: app)))
      #expect(parts.router.currentFeature == .connect)
      guard case .linked = parts.connect.phase else { return #expect(Bool(false), "\(app)") }
    }
    // A page in a browser cannot end the connection that is open.
    await parts.connect.connect(context)
    guard case .offered = parts.connect.phase else { return #expect(Bool(false), "no offer") }
    parts.open(try #require(URL(string: SampleConnectSession.link(for: context))))
    guard case .offered = parts.connect.phase else { return #expect(Bool(false), "replaced") }
    #expect(parts.model.action.phase == nil)

    parts.router.open(.wallet)
    for text in ["iroha://wallet/send?to=x", "iroha://kaigi/join?call=x", "https://example.com"] {
      parts.open(try #require(URL(string: text)))
      #expect(parts.router.currentFeature == .wallet)
    }
  }

  @Test func startsAPaymentWithTheChosenAsset() {
    let router = Router()
    router.send("asset")
    #expect(router.assetToSend == "asset")
    #expect(router.currentFeature == .send)
  }
}

@MainActor @Suite(.serialized)
struct WordingTests {
  private static let errors: [WalletError] = [
    .offline, .notSecured, .unreadableAnswer, .accountNotOnLedger, .permissionRequired, .notOffered, .notFound,
    .notInThisApp, .server(status: 500, code: nil), .invalidAccountID, .aliasNotFound,
    .unreadableCode, .codeNotFor(.taira), .codeNotFor(.minamoto),
    .insufficientFunds, .reviewExpired, .contextChanged, .walletAlreadySaved,
    .writesBlocked(.unreachable), .writesBlocked(.mismatched), .writesBlocked(.conflicting),
    .writesBlocked(.blocked), .writesBlocked(.unverified),
    .vault(.missingKey), .vault(.unavailable), .vault(.failed),
  ]

  private func inJapanese(_ check: () -> Void) {
    let language = Localizer.shared.language
    Localizer.shared.select(.preferred(["ja"]))
    defer { Localizer.shared.select(language) }
    check()
  }

  @Test func everyErrorHasJapaneseWords() {
    inJapanese {
      for error in Self.errors {
        let text = Wording.error(error)
        #expect(text.contains(/[ぁ-んァ-ヶ一-龠]/), "\(error): \(text)")
        #expect(!text.contains("{"), "\(error): \(text)")
      }
    }
  }

  @Test func everyOtherProblemHasJapaneseWords() {
    let refusals: [ConnectRefusal] = [
      .busy, .notAllowed, .unreadableTransaction, .unsupportedDomain, .noSigningKey, .otherSigningKey,
      .signingKeyUnavailable, .signingKeyChanged, .failed,
    ]
    inJapanese {
      let texts =
        [ConnectProblem.invalidLink, .otherNetwork, .lost, .broken, .expired].map(Wording.connect)
        + refusals.map(Wording.refusal)
        + [
          KaigiProblem.invalidInvite, .ended, .unreadable, .media("NotAllowedError"),
          .media("NotFoundError"), .media("TimeoutError"), .media("Other"),
        ].map(Wording.kaigi)
        + [
          BackupProblem.weakPassword, .passwordsDiffer, .unreadableFile, .notVerified, .locked,
          .otherWallet, .otherKey, .timedOut,
        ].map(Wording.backup)
      for text in texts { #expect(text.contains(/[ぁ-んァ-ヶ一-龠]/), "\(text)") }
      #expect(Wording.kaigi(.media("Other")).contains("Other"))
    }
  }

  @Test func knowsEverySeatAndProposal() {
    inJapanese {
      for body in [
        "rules-committee", "agenda-council", "interest-panel", "review-panel",
        "coordination-council", "mpc-committee", "fma-committee", "oversight-committee",
        "policy-jury", "confirmation-jury",
      ] {
        #expect(Wording.body(body) != body)
      }
      #expect(Wording.proposal("RUNTIME_UPGRADE").contains(/[ぁ-んァ-ヶ一-龠]/))
      #expect(Wording.proposal("ECONOMIC_MANDATE") == "Economic Mandate")
    }
  }
}

#if os(macOS)
  /// Two copies of the real engine, each with its own web view, as on two devices.
  @MainActor @Suite(.serialized)
  struct KaigiWebMediaTests {
    /// No real microphone opens, and no server outside this Mac is asked for an address.
    private func useMadeUpDevices(_ configuration: WKWebViewConfiguration) {
      for key in ["MockCaptureDevicesEnabled", "MediaDevicesEnabled"]
      where configuration.preferences.responds(to: Selector(("_set\(key):"))) {
        configuration.preferences.setValue(true, forKey: key.prefix(1).lowercased() + key.dropFirst())
      }
      let script = """
        const Peer = RTCPeerConnection;
        window.RTCPeerConnection = class extends Peer { constructor() { super({}); } };
        """
      configuration.userContentController.addUserScript(
        WKUserScript(source: script, injectionTime: .atDocumentStart, forMainFrameOnly: true)
      )
    }

    /// A window outside every display, because the page gets devices only in a visible one.
    private func stage(_ engine: KaigiWebMedia) -> NSWindow {
      let window = NSWindow(
        contentRect: NSRect(x: -20_000, y: -20_000, width: 320, height: 240),
        styleMask: [.borderless], backing: .buffered, defer: false
      )
      window.isReleasedWhenClosed = false
      window.contentView = NSHostingView(rootView: CallPicture(engine: engine, isShown: false))
      return window
    }

    /// Waits until the stage shows the page by itself. The system would call a window that
    /// nobody can see hidden, so that check is off here.
    private func open(_ window: NSWindow, _ engine: KaigiWebMedia) async throws {
      while engine.view?.window == nil {
        window.contentView?.layoutSubtreeIfNeeded()
        try await Task.sleep(for: .milliseconds(10))
      }
      engine.view?.setValue(false, forKey: "windowOcclusionDetectionEnabled")
      window.orderFrontRegardless()
    }

    @Test(.timeLimit(.minutes(3))) func twoEnginesAgreeOnACall() async throws {
      let (host, guest) = (
        KaigiWebMedia(prepare: useMadeUpDevices), KaigiWebMedia(prepare: useMadeUpDevices)
      )
      var states: [KaigiMediaState] = []
      host.onState = { states.append($0) }
      let windows = [stage(host), stage(guest)]
      defer { windows.forEach { $0.close() } }
      async let hosted = host.offer()
      try await open(windows[0], host)
      let offer = try await hosted
      async let joined = guest.answer(to: offer)
      try await open(windows[1], guest)
      let answer = try await joined
      #expect(offer.hasPrefix("v=0") && answer.hasPrefix("v=0"))
      #expect(offer.contains("m=audio") && offer.contains("m=video"))
      try await host.accept(answer)
      for _ in 0..<150 where states.last?.connection != "connected" {
        try await Task.sleep(for: .milliseconds(100))
      }
      #expect(states.last?.connection == "connected", "\(states)")
      #expect(states.allSatisfy { !$0.microphone && !$0.camera })
      host.hangUp()
      guest.hangUp()
      #expect(host.view == nil)
      #expect(states.last == KaigiMediaState())
      await #expect(throws: KaigiProblem.media("NoCall")) { try await host.accept(answer) }
    }
  }

  @MainActor @Suite(.serialized)
  struct SilentPageTests {
    /// The page is there and loads, but whoever is asked for the microphone never answers.
    private func neverAnswer(_ configuration: WKWebViewConfiguration) {
      let script = """
        Object.defineProperty(navigator, "mediaDevices", {
          value: { getUserMedia: () => new Promise(() => {}), enumerateDevices: async () => [] },
        });
        """
      configuration.userContentController.addUserScript(
        WKUserScript(source: script, injectionTime: .atDocumentStart, forMainFrameOnly: true)
      )
    }

    @Test(.timeLimit(.minutes(1))) func givesUpOnAPageThatNeverAnswers() async throws {
      let engine = KaigiWebMedia(limit: .milliseconds(600), prepare: neverAnswer)
      var states: [KaigiMediaState] = []
      engine.onState = { states.append($0) }
      let timedOut = KaigiProblem.media("TimeoutError")
      await #expect(throws: timedOut) { _ = try await engine.offer() }
      #expect(engine.view == nil)
      #expect(states.last == KaigiMediaState())
      await #expect(throws: timedOut) { _ = try await engine.answer(to: "v=0") }
      #expect(engine.view == nil)
      // Nothing is left that a switch could reach.
      await #expect(throws: KaigiProblem.media("NoCall")) { try await engine.setCamera(true) }
    }

    @Test(.timeLimit(.minutes(1))) func failsAtOnceWhenThePageCannotLoad() async throws {
      let engine = KaigiWebMedia(limit: .seconds(50), prepare: neverAnswer)
      let offer = Task { try await engine.offer() }
      while engine.view == nil { try await Task.sleep(for: .milliseconds(5)) }
      let view = try #require(engine.view)
      engine.webView(view, didFailProvisionalNavigation: nil, withError: URLError(.cannotOpenFile))
      await #expect(throws: KaigiProblem.media("Error")) { _ = try await offer.value }
      #expect(engine.view == nil)
    }

    @Test func aCallThatNeverStartsEndsWithWords() async throws {
      let engine = KaigiWebMedia(limit: .milliseconds(300), prepare: neverAnswer)
      let wallet = WalletModel(
        service: SampleService(), vault: SampleData.vault(), store: MemoryStore()
      )
      await wallet.refresh()
      let kaigi = KaigiModel(model: wallet, engine: engine)
      await kaigi.start(as: "Aoi", title: "Tea", startsAt: nil, try #require(wallet.context))
      #expect(kaigi.phase == .idle)
      #expect(kaigi.kaigiProblem == .media("TimeoutError"))
      #expect(wallet.action.phase == nil)
    }
  }

  /// Draws screens that never come on the display and checks that they are not blank.
  @MainActor @Suite(.serialized)
  struct ScreenTests {
    private func colors(
      _ arguments: [String], width: Double, height: Double = 900
    ) async -> Set<UInt32> {
      let launch = SampleLaunch(arguments: arguments)
      let view = NSHostingView(
        rootView: WalletRootView(launch.parts)
          .environment(\.stillArtwork, true)
      )
      view.frame = NSRect(x: 0, y: 0, width: width, height: height)
      let window = NSWindow(
        contentRect: view.frame, styleMask: [.borderless], backing: .buffered, defer: false
      )
      window.isReleasedWhenClosed = false
      window.contentView = view
      view.layoutSubtreeIfNeeded()
      await launch.open()
      try? await Task.sleep(for: .milliseconds(200))
      view.layoutSubtreeIfNeeded()
      guard let picture = view.bitmapImageRepForCachingDisplay(in: view.bounds) else { return [] }
      view.cacheDisplay(in: view.bounds, to: picture)
      guard let bytes = picture.bitmapData else { return [] }
      var colors = Set<UInt32>()
      for y in stride(from: 0, to: picture.pixelsHigh, by: 6) {
        for x in stride(from: 0, to: picture.pixelsWide, by: 6) {
          let pixel = bytes + y * picture.bytesPerRow + x * picture.bitsPerPixel / 8
          colors.insert((0..<3).reduce(0) { $0 << 5 | UInt32(pixel[$1] >> 3) })
        }
      }
      return colors
    }

    /// The names come from design/features.json, so that no app shows its own.
    @Test func everyFeatureShowsTheSharedNames() throws {
      let folder = URL(filePath: #filePath).deletingLastPathComponent()
        .appending(path: "../../Sources/WalletUI")
      let files = try FileManager.default.contentsOfDirectory(
        at: folder, includingPropertiesForKeys: nil
      )
      let source = try files.filter { $0.pathExtension == "swift" }
        .map { try String(contentsOf: $0, encoding: .utf8) }.joined()
      for feature in WalletFeature.allCases {
        #expect(source.contains("Screen(.\(feature.rawValue)"), "\(feature)")
        #expect(!source.contains("Screen(t(\"\(feature.titleKey)\")"), "\(feature)")
      }
    }

    @Test(arguments: WalletFeature.allCases)
    func everyFeatureDrawsItself(_ feature: WalletFeature) async {
      for width in [390.0, 1180] {
        let drawn = await colors(["-screen", feature.rawValue, "-lang", "ja"], width: width)
        #expect(drawn.count > 25, "\(feature) at \(width)")
      }
    }

    @Test(arguments: [
      "invite", "call", "meeting", "pairing", "request", "question", "payment-code", "words",
      "protect", "restore", "unlock", "found",
    ])
    func everyStepDrawsItself(_ screen: String) async {
      for width in [390.0, 1180] {
        let drawn = await colors(["-screen", screen, "-lang", "ja"], width: width)
        #expect(drawn.count > 15, "\(screen) at \(width)")
      }
    }

    @Test(arguments: ["empty", "offline", "notOnLedger", "readOnly"])
    func everyStateDrawsItself(_ state: String) async {
      for screen in ["wallet", "staking", "governance", "courts", "subscriptions"] {
        let drawn = await colors(["-screen", screen, "-data", state], width: 390)
        #expect(drawn.count > 15, "\(screen) when \(state)")
      }
    }
  }
#endif
