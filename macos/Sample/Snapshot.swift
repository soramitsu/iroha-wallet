import AppKit
import SwiftUI
import WalletDesign
import WalletSample
import WalletUI

/// `-snapshot 1180x820` draws one window that never comes on screen, writes it as
/// a PNG to standard output, and quits. Nothing else on the Mac is captured.
@MainActor
enum Snapshot {
  static func start(_ launch: SampleLaunch) {
    guard let size = launch["snapshot"]?.split(separator: "x").compactMap({ Double($0) }),
      size.count == 2
    else { return }
    NSApplication.shared.setActivationPolicy(.prohibited)
    Task {
      let frame = NSRect(x: 0, y: 0, width: size[0], height: size[1])
      let isDark = launch["theme"] == "dark"
      let content: AnyView =
        if launch["screen"] == "settings" {
          AnyView(WalletSettingsWindow(model: launch.parts.model))
        } else {
          AnyView(WalletRootView(launch.parts))
        }
      let view = NSHostingView(
        rootView: content.environment(\.stillArtwork, true)
          .environment(\.colorScheme, isDark ? .dark : .light)
      )
      let window = NSWindow(contentRect: frame, styleMask: [.borderless], backing: .buffered, defer: false)
      window.appearance = NSAppearance(named: isDark ? .darkAqua : .aqua)
      window.contentView = view
      view.frame = frame
      view.layoutSubtreeIfNeeded()
      await launch.open()
      await launch.parts.model.refresh()
      try? await Task.sleep(for: .seconds(launch["wait"].flatMap(Double.init) ?? 4))
      let model = launch.parts.model
      let shown: NSView
      if model.action.phase == nil {
        shown = view
      } else {
        // A window that never comes on screen gets no sheet, so the review is drawn alone.
        shown = NSHostingView(rootView: ActionSheet().walletEnvironment(model))
        shown.frame.size = shown.fittingSize
        window.contentView = shown
        try? await Task.sleep(for: .seconds(1))
      }
      shown.layoutSubtreeIfNeeded()
      if let picture = shown.bitmapImageRepForCachingDisplay(in: shown.bounds) {
        shown.cacheDisplay(in: shown.bounds, to: picture)
        if let data = picture.representation(using: .png, properties: [:]) {
          try? FileHandle.standardOutput.write(contentsOf: data)
        }
      }
      exit(0)
    }
  }
}
