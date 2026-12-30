import Observation
import WalletCore
import WalletDesign

/// Where the person is. Both layouts share it, so a window can change its size
/// without losing the place.
@MainActor @Observable
public final class Router {
  public enum Root: Hashable, Sendable {
    case feature(WalletFeature)
    /// The phone's list of everything that has no tab of its own.
    case more
  }

  public enum Page: Hashable, Sendable {
    case feature(WalletFeature)
    case activity(ActivityItem)
    case referendum(String)
    case newReferendum
    case escrow(String)
    case setup
  }

  public static let tabs: [Root] = [.feature(.wallet), .feature(.send), .feature(.receive), .more]

  public private(set) var root = Root.feature(.wallet)
  public var stack: [Page] = []
  /// Set by the layout: a phone has tabs, a wide window has a sidebar.
  var isCompact = false
  /// The asset a payment starts with.
  public private(set) var assetToSend: String?

  public init() {}

  public func open(_ feature: WalletFeature) {
    let target = Root.feature(feature)
    if !isCompact || Self.tabs.contains(target) {
      root = target
      stack = []
    } else {
      push(.feature(feature))
    }
  }

  public func select(_ tab: Root) {
    root = tab
    stack = []
  }

  public func push(_ page: Page) {
    if stack.last != page { stack.append(page) }
  }

  public func back() { _ = stack.popLast() }

  public func send(_ assetID: String) {
    assetToSend = assetID
    open(.send)
  }

  /// Keeps the open screen when the window changes between the two layouts.
  func layoutChanged(isCompact: Bool) {
    guard isCompact != self.isCompact else { return }
    self.isCompact = isCompact
    if isCompact, !Self.tabs.contains(root), case .feature(let feature) = root {
      root = .more
      stack.insert(.feature(feature), at: 0)
    } else if !isCompact, root == .more {
      if case .feature(let feature) = stack.first {
        root = .feature(feature)
        stack.removeFirst()
      } else {
        root = .feature(.wallet)
      }
    }
  }

  /// The feature that is marked as chosen in the sidebar.
  var currentFeature: WalletFeature? {
    if case .feature(let feature) = root { feature } else { nil }
  }
}
