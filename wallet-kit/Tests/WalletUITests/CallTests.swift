import SwiftUI
import Testing
import WalletCore
import WebKit

@testable import WalletUI

/// Two copies of the real engine, each with its own web view, as on two devices. The iPhone
/// app runs this too: there it needs an app around it.
@MainActor @Suite(.serialized)
struct CallTests {
  /// No real microphone opens, and no server outside this device is asked for an address.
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

  /// Gives up after 15 seconds; the check after it then says what is missing.
  private func wait(until isTrue: () -> Bool) async throws {
    for _ in 0..<150 where !isTrue() { try await Task.sleep(for: .milliseconds(100)) }
  }

  @Test(.timeLimit(.minutes(6))) func twoEnginesAgreeOnACall() async throws {
    // A busy computer needs longer to start two web views than a call may take.
    let engine = { KaigiWebMedia(limit: .seconds(120), prepare: useMadeUpDevices) }
    let (host, guest) = (engine(), engine())
    var states: [KaigiMediaState] = []
    var seen = KaigiMediaState()
    host.onState = { states.append($0) }
    guest.onState = { seen = $0 }
    let stages = try [Stage(host), Stage(guest)]
    defer { stages.forEach { $0.close() } }
    async let hosted = host.offer()
    try await stages[0].open(host)
    let offer = try await hosted
    async let joined = guest.answer(to: offer)
    try await stages[1].open(guest)
    let answer = try await joined
    #expect(offer.hasPrefix("v=0") && answer.hasPrefix("v=0"))
    #expect(offer.contains("m=audio") && offer.contains("m=video"))
    try await host.accept(answer)
    try await wait { states.last?.connection == "connected" && seen.connection == "connected" }
    #expect(states.last?.connection == "connected", "\(states)")
    #expect(states.allSatisfy { !$0.microphone && !$0.camera })

    try await host.setMicrophone(true)
    try await host.setCamera(true)
    try await wait { states.last?.camera == true && seen.remoteVideo }
    #expect(states.last?.microphone == true && states.last?.camera == true)
    #expect(seen.remoteVideo, "the other side sees the picture")
    try await host.setCamera(false)
    try await wait { !seen.remoteVideo }
    #expect(states.last?.camera == false && !seen.remoteVideo)

    host.hangUp()
    guest.hangUp()
    #expect(host.view == nil)
    #expect(states.last == KaigiMediaState())
    await #expect(throws: KaigiProblem.media("NoCall")) { try await host.accept(answer) }
  }
}

/// A window that shows the picture of a call, because the page gets devices only in a visible one.
@MainActor
private struct Stage {
  #if os(macOS)
    private let window: NSWindow

    /// Outside every display.
    init(_ engine: KaigiWebMedia) {
      window = NSWindow(
        contentRect: NSRect(x: -20_000, y: -20_000, width: 320, height: 240),
        styleMask: [.borderless], backing: .buffered, defer: false
      )
      window.isReleasedWhenClosed = false
      window.contentView = NSHostingView(rootView: CallPicture(engine: engine, isShown: false))
    }

    /// Waits until the stage shows the page by itself. The system would call a window that
    /// nobody can see hidden, so that check is off here.
    func open(_ engine: KaigiWebMedia) async throws {
      while engine.view?.window == nil {
        window.contentView?.layoutSubtreeIfNeeded()
        try await Task.sleep(for: .milliseconds(10))
      }
      engine.view?.setValue(false, forKey: "windowOcclusionDetectionEnabled")
      window.orderFrontRegardless()
    }

    func close() { window.close() }
  #else
    private let window: UIWindow

    init(_ engine: KaigiWebMedia) throws {
      let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
      window = UIWindow(windowScene: try #require(scenes.first))
      window.rootViewController = UIHostingController(
        rootView: CallPicture(engine: engine, isShown: false)
      )
      window.isHidden = false
    }

    /// Waits until the stage shows the page by itself.
    func open(_ engine: KaigiWebMedia) async throws {
      while engine.view?.window == nil {
        window.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(10))
      }
    }

    func close() { window.isHidden = true }
  #endif
}
