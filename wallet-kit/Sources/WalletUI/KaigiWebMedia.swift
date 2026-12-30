import Observation
import SwiftUI
import WalletCore
import WalletDesign
import WebKit

/// Runs the call page, which has the system's WebRTC. The page gets session
/// descriptions and switches, and nothing else; it can open no other page.
///
/// The system gives a page the microphone only while its view is on screen, so the stage
/// of a call watches `view` and shows it as soon as there is one. A page that nobody sees
/// answers nothing, not even with an error, so every request has a time limit.
@MainActor @Observable
public final class KaigiWebMedia: NSObject, KaigiMedia {
  private static let origin = URL(string: "https://kaigi.invalid/")!

  @ObservationIgnored public var onState: ((KaigiMediaState) -> Void)?
  private(set) var view: WKWebView?
  @ObservationIgnored private var isOpen = false
  @ObservationIgnored private var isLoaded = false
  @ObservationIgnored private var lastID: UInt64 = 0
  @ObservationIgnored private var calls: [UInt64: CheckedContinuation<JSONValue, any Error>] = [:]
  /// Requests that wait for the page to load.
  @ObservationIgnored private var unsent: [(id: UInt64, text: String)] = []

  private let limit: Duration
  private let prepare: (WKWebViewConfiguration) -> Void

  override public convenience init() { self.init { _ in } }

  /// A test puts made-up devices in place of the camera and the microphone.
  init(limit: Duration = .seconds(30), prepare: @escaping (WKWebViewConfiguration) -> Void) {
    self.limit = limit
    self.prepare = prepare
    super.init()
  }

  // MARK: Operations

  public func offer() async throws -> String {
    try await describe("offer")
  }

  public func answer(to offer: String) async throws -> String {
    try await describe("answer", ["description": ["type": "offer", "sdp": .string(offer)]])
  }

  /// The first step of a call. When it fails, the page goes away with every device it
  /// holds or is still about to open.
  private func describe(_ operation: String, _ input: [String: JSONValue] = [:]) async throws
    -> String
  {
    isOpen = true
    do {
      guard let text = try await call(operation, input)["sdp"]?.string else {
        throw KaigiProblem.media("InvalidDescription")
      }
      return text
    } catch {
      // Whoever cancelled it has ended the page already, and may have opened another.
      if !(error is CancellationError) { hangUp() }
      throw error
    }
  }

  public func accept(_ answer: String) async throws {
    _ = try await call("accept", ["description": ["type": "answer", "sdp": .string(answer)]])
  }

  public func setMicrophone(_ isOn: Bool) async throws {
    _ = try await call("microphone", ["on": .bool(isOn)])
  }

  public func setCamera(_ isOn: Bool) async throws {
    _ = try await call("camera", ["on": .bool(isOn)])
  }

  public func flipCamera() async throws { _ = try await call("flip") }

  /// Ends the page itself, so that no camera or microphone can stay on.
  public func hangUp() {
    isOpen = false
    isLoaded = false
    view?.configuration.userContentController.removeAllScriptMessageHandlers()
    view?.navigationDelegate = nil
    view?.uiDelegate = nil
    view?.loadHTMLString("", baseURL: nil)
    view = nil
    failCalls(CancellationError())
    onState?(KaigiMediaState())
  }

  private func failCalls(_ error: any Error) {
    let waiting = calls.values
    calls = [:]
    unsent = []
    waiting.forEach { $0.resume(throwing: error) }
  }

  private func call(_ operation: String, _ input: [String: JSONValue] = [:]) async throws -> JSONValue {
    guard isOpen else { throw KaigiProblem.media("NoCall") }
    try page()
    lastID += 1
    let id = lastID
    var request = input
    request["id"] = .number(id)
    request["op"] = .string(operation)
    let text = String(decoding: try JSONEncoder().encode(JSONValue.object(request)), as: UTF8.self)
    let timer = Task { [weak self, limit] in
      guard (try? await Task.sleep(for: limit)) != nil else { return }
      self?.finish(id, .failure(KaigiProblem.media("TimeoutError")))
    }
    defer { timer.cancel() }
    return try await withCheckedThrowingContinuation { continuation in
      calls[id] = continuation
      unsent.append((id, text))
      if isLoaded { send() }
    }
  }

  private func send() {
    let waiting = unsent
    unsent = []
    for (id, text) in waiting {
      view?.callAsyncJavaScript(
        "void kaigi.receive(text)", arguments: ["text": text], in: nil, in: .page
      ) { [weak self] result in
        if case .failure = result { self?.finish(id, .failure(KaigiProblem.media("Error"))) }
      }
    }
  }

  private func finish(_ id: UInt64, _ result: Result<JSONValue, any Error>) {
    calls.removeValue(forKey: id)?.resume(with: result)
  }

  // MARK: The page

  private func page() throws {
    guard view == nil else { return }
    guard let file = Bundle.module.url(forResource: "kaigi-call", withExtension: "html") else {
      throw KaigiProblem.media("NoPage")
    }
    let configuration = WKWebViewConfiguration()
    configuration.websiteDataStore = .nonPersistent()
    configuration.mediaTypesRequiringUserActionForPlayback = []
    configuration.preferences.javaScriptCanOpenWindowsAutomatically = false
    // A call goes on while its window is hidden.
    configuration.preferences.inactiveSchedulingPolicy = .none
    #if os(iOS)
      configuration.allowsInlineMediaPlayback = true
      configuration.dataDetectorTypes = []
    #endif
    configuration.userContentController.add(MessageRelay(self), name: "kaigi")
    prepare(configuration)
    let view = WKWebView(frame: .zero, configuration: configuration)
    view.navigationDelegate = self
    view.uiDelegate = self
    view.allowsLinkPreview = false
    #if os(iOS)
      view.isOpaque = false
      view.backgroundColor = .black
      view.scrollView.isScrollEnabled = false
      view.scrollView.contentInsetAdjustmentBehavior = .never
    #endif
    self.view = view
    view.loadHTMLString(try String(contentsOf: file, encoding: .utf8), baseURL: Self.origin)
  }

  fileprivate func received(_ text: String) {
    guard let message = try? JSONDecoder().decode(JSONValue.self, from: Data(text.utf8)) else { return }
    if let id = message["id"]?.number {
      if let error = message["error"]?.string {
        finish(id, .failure(KaigiProblem.media(error)))
      } else {
        finish(id, .success(message["value"] ?? .null))
      }
    } else if let state = message["state"], let data = try? JSONEncoder().encode(state),
      let state = try? JSONDecoder().decode(KaigiMediaState.self, from: data), isOpen
    {
      onState?(state)
    }
  }
}

extension KaigiWebMedia: WKNavigationDelegate, WKUIDelegate {
  public func webView(
    _ webView: WKWebView, decidePolicyFor action: WKNavigationAction
  ) async -> WKNavigationActionPolicy {
    let isPage = action.targetFrame?.isMainFrame == true && action.request.url == Self.origin
    return !isLoaded && isPage && action.navigationType == .other ? .allow : .cancel
  }

  public func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
    guard webView === view else { return }
    isLoaded = true
    send()
  }

  public func webView(
    _ webView: WKWebView, didFail navigation: WKNavigation!, withError error: any Error
  ) { broke(webView) }

  public func webView(
    _ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!,
    withError error: any Error
  ) { broke(webView) }

  public func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { broke(webView) }

  /// The page is gone, so nothing it was asked will be answered.
  private func broke(_ webView: WKWebView) {
    guard webView === view else { return }
    failCalls(KaigiProblem.media("Error"))
    onState?(KaigiMediaState(connection: "failed"))
  }

  public func webView(
    _ webView: WKWebView, decideMediaCapturePermissionsFor origin: WKSecurityOrigin,
    initiatedBy frame: WKFrameInfo, type: WKMediaCaptureType
  ) async -> WKPermissionDecision {
    let isPage = origin.protocol == "https" && origin.host == Self.origin.host && frame.isMainFrame
    return isOpen && isPage && webView === view ? .grant : .deny
  }
}

/// WebKit keeps its message handlers, so this one holds the engine weakly.
private final class MessageRelay: NSObject, WKScriptMessageHandler {
  private weak var engine: KaigiWebMedia?

  init(_ engine: KaigiWebMedia) { self.engine = engine }

  func userContentController(
    _ controller: WKUserContentController, didReceive message: WKScriptMessage
  ) {
    if message.frameInfo.isMainFrame, let text = message.body as? String { engine?.received(text) }
  }
}

/// The place of the pictures. It is there from the first moment of a call, covered until
/// there is something to see.
struct CallPicture: View {
  let engine: KaigiWebMedia
  let isShown: Bool

  var body: some View {
    if let view = engine.view {
      KaigiPicture(view: view)
        .overlay { if !isShown { Rectangle().fill(WalletColor.background) } }
        .clipShape(RoundedRectangle(cornerRadius: WalletRadius.stage, style: .continuous))
        .accessibilityLabel(t("Camera preview"))
        .accessibilityHidden(!isShown)
    }
  }
}

/// The page decides which picture is large.
@MainActor
private struct KaigiPicture {
  let view: WKWebView

  fileprivate func attach(to box: PlatformView) {
    guard view.superview !== box else { return }
    view.frame = box.bounds
    #if os(iOS)
      view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    #else
      view.autoresizingMask = [.width, .height]
    #endif
    box.addSubview(view)
  }
}

#if os(iOS)
  private typealias PlatformView = UIView

  extension KaigiPicture: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView { UIView() }
    func updateUIView(_ box: UIView, context: Context) { attach(to: box) }
  }
#else
  private typealias PlatformView = NSView

  extension KaigiPicture: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView { NSView() }
    func updateNSView(_ box: NSView, context: Context) { attach(to: box) }
  }
#endif
