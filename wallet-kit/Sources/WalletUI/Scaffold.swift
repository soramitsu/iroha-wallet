import SwiftUI
import WalletCore
import WalletDesign

#if canImport(UIKit)
  import UIKit
#else
  import AppKit
#endif

extension EnvironmentValues {
  /// The room a screen has for its panels, for layouts that depend on it.
  @Entry var contentWidth: CGFloat = 0
}

/// Every screen's frame: title, one trailing action, content, and the backdrop.
struct Screen<Content: View, Trailing: View>: View {
  private let title: String
  private let subtitle: String?
  private let refresh: (() async -> Void)?
  private let content: Content
  private let trailing: Trailing

  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router
  @Environment(\.isCompact) private var isCompact
  @State private var width: CGFloat = 0

  init(
    _ title: String, subtitle: String? = nil, refresh: (() async -> Void)? = nil,
    @ViewBuilder content: () -> Content, @ViewBuilder trailing: () -> Trailing = { EmptyView() }
  ) {
    self.title = title
    self.subtitle = subtitle
    self.refresh = refresh
    self.content = content()
    self.trailing = trailing()
  }

  /// The screen of a feature, under the names that every app shows for it.
  init(
    _ feature: WalletFeature, refresh: (() async -> Void)? = nil,
    @ViewBuilder content: () -> Content, @ViewBuilder trailing: () -> Trailing = { EmptyView() }
  ) {
    self.init(
      t(feature.titleKey), subtitle: t(feature.subtitleKey), refresh: refresh, content: content,
      trailing: trailing
    )
  }

  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 18) {
        header
        content
      }
      .frame(maxWidth: 1040, alignment: .leading)
      .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
      .environment(\.contentWidth, width)
      .frame(maxWidth: .infinity)
      .padding(.horizontal, isCompact ? 16 : 28)
      .padding(.top, isCompact ? 6 : 26)
      .padding(.bottom, 28)
    }
    .scrollDismissesKeyboard(.interactively)
    .refreshable { await (refresh ?? model.refresh)() }
    .background { WalletBackdrop() }
    .navigationTitle(title)
    #if os(iOS)
      .navigationBarTitleDisplayMode(.inline)
      .toolbar { ToolbarItem(placement: .principal) { Text("").accessibilityHidden(true) } }
      .toolbarBackground(.hidden, for: .navigationBar)
      .toolbar(router.stack.isEmpty ? .hidden : .automatic, for: .navigationBar)
    #endif
  }

  private var heading: some View {
    Text(title).type(WalletType.title, WalletColor.textStrong).accessibilityAddTraits(.isHeader)
  }

  private var header: some View {
    VStack(alignment: .leading, spacing: 10) {
      if model.service.isSample { Pill(t("Sample data"), tone: .warning) }
      if !isCompact, !router.stack.isEmpty {
        Button { router.back() } label: { ButtonLabel("‹ " + t("Back")) }
          .buttonStyle(SecondaryButtonStyle(.quiet))
          .keyboardShortcut("[", modifiers: .command)
          .padding(.leading, -10)
      }
      VStack(alignment: .leading, spacing: 5) {
        if let subtitle {
          Text(subtitle).type(WalletType.body.with(size: 14), WalletColor.textMuted)
            .fixedSize(horizontal: false, vertical: true)
        }
        // The button moves below a title that would have to break for it.
        ViewThatFits(in: .horizontal) {
          HStack(spacing: 16) {
            heading.lineLimit(1)
            Spacer(minLength: 0)
            trailing
          }
          VStack(alignment: .leading, spacing: 14) {
            heading.fixedSize(horizontal: false, vertical: true)
            trailing
          }
        }
      }
    }
    .padding(.bottom, 2)
  }
}

/// Shows one read: its value, what went wrong, or that it is on its way.
struct ResourceContent<Value: Sendable, Content: View>: View {
  let resource: Resource<Value>
  let retry: () async -> Void
  @ViewBuilder let content: (Value) -> Content

  init(
    _ resource: Resource<Value>, retry: @escaping () async -> Void,
    @ViewBuilder content: @escaping (Value) -> Content
  ) {
    self.resource = resource
    self.retry = retry
    self.content = content
  }

  var body: some View {
    if let error = resource.error { ReadProblem(error, retry: retry) }
    if let value = resource.value {
      content(value)
    } else if resource.error == nil {
      HStack(spacing: 10) {
        ProgressView().controlSize(.small)
        Text(t("Loading…")).type(WalletType.body, WalletColor.textMuted)
      }
      .frame(maxWidth: .infinity, minHeight: 120)
      .accessibilityElement(children: .combine)
    }
  }
}

/// Why a read brought nothing. An account without funds is shown the way to its first ones.
struct ReadProblem: View {
  private let error: WalletError
  private let retry: () async -> Void
  @Environment(Router.self) private var router

  init(_ error: WalletError, retry: @escaping () async -> Void) {
    self.error = error
    self.retry = retry
  }

  var body: some View {
    if error == .accountNotOnLedger {
      Notice(Wording.error(error), title: t("Your account is not on this network yet")) {
        Button(t("Receive funds")) { router.open(.receive) }.buttonStyle(SecondaryButtonStyle())
      }
    } else {
      Notice(Wording.error(error), tone: .danger) {
        Button(t("Try again")) { Task { await retry() } }.buttonStyle(SecondaryButtonStyle())
      }
    }
  }
}

/// Says why an action cannot be used, or nothing when it can.
struct AvailabilityNotice: View {
  let kind: WalletAction.Kind
  @Environment(WalletModel.self) private var model
  private let openSettings = OpenWalletSettings()

  init(_ kind: WalletAction.Kind) { self.kind = kind }

  var body: some View {
    switch model.availability(of: kind) {
    case .available: EmptyView()
    case .checkingNetwork: Notice(t("Checking endpoint identity…"))
    case .notInThisApp: Notice(t("This action is not available in this app yet."))
    case .notOffered: Notice(t("This network does not offer this feature yet."), tone: .warning)
    case .writesBlocked(let status):
      Notice(Wording.blocked(status), tone: .warning) {
        Button(t("Open settings")) { openSettings() }.buttonStyle(SecondaryButtonStyle())
      }
    }
  }
}

/// A Mac opens its settings window; a phone or tablet opens the settings screen.
@MainActor
struct OpenWalletSettings: DynamicProperty {
  #if os(macOS)
    @Environment(\.openSettings) private var openSettings
    func callAsFunction() { openSettings() }
  #else
    @Environment(Router.self) private var router
    func callAsFunction() { router.open(.settings) }
  #endif
}

/// The crest and the ID always travel together.
struct AccountLabel: View {
  let accountID: String
  var name: String?
  var size = KamonCrest.Size.regular

  var body: some View {
    HStack(spacing: 11) {
      KamonCrest(id: accountID, size: size)
      VStack(alignment: .leading, spacing: 2) {
        if let name { Text(name).type(WalletType.strong, WalletColor.textStrong).lineLimit(1) }
        Text(AssetID.compact(accountID))
          .type(
            name == nil ? WalletType.strong : WalletType.body.with(size: 13),
            name == nil ? WalletColor.textStrong : WalletColor.textMuted
          )
          .lineLimit(1)
      }
    }
    .accessibilityElement(children: .combine)
  }
}

enum Pasteboard {
  static func copy(_ text: String) {
    #if canImport(UIKit)
      UIPasteboard.general.string = text
    #else
      NSPasteboard.general.clearContents()
      NSPasteboard.general.setString(text, forType: .string)
    #endif
  }
}

/// Copies text and says so in place, for eyes and for VoiceOver.
struct CopyButton: View {
  let title: String
  let text: String
  var kind = SecondaryButtonStyle.Kind.plain
  var fills = false
  @State private var copies = 0
  @State private var isDone = false

  init(_ title: String, _ text: String, kind: SecondaryButtonStyle.Kind = .plain, fills: Bool = false) {
    self.title = title
    self.text = text
    self.kind = kind
    self.fills = fills
  }

  var body: some View {
    Button {
      Pasteboard.copy(text)
      copies += 1
    } label: {
      ButtonLabel(isDone ? t("Copied.") : title)
    }
    .buttonStyle(SecondaryButtonStyle(kind, fills: fills))
    .task(id: copies) {
      guard copies > 0 else { return }
      isDone = true
      AccessibilityNotification.Announcement(t("Copied.")).post()
      try? await Task.sleep(for: .seconds(2))
      isDone = false
    }
  }
}

/// Puts two panels side by side when they fit, and one above the other when not.
struct Columns<Leading: View, Trailing: View>: View {
  @Environment(\.contentWidth) private var width
  private let leading: Leading
  private let trailing: Trailing

  init(@ViewBuilder leading: () -> Leading, @ViewBuilder trailing: () -> Trailing) {
    self.leading = leading()
    self.trailing = trailing()
  }

  var body: some View {
    if width < 700 {
      VStack(alignment: .leading, spacing: 18) {
        leading
        trailing
      }
    } else {
      HStack(alignment: .top, spacing: 18) {
        VStack(alignment: .leading, spacing: 18) { leading }.frame(maxWidth: .infinity)
        VStack(alignment: .leading, spacing: 18) { trailing }.frame(width: 340)
      }
    }
  }
}

/// An amount in the display type, with quiet decimals.
struct BalanceText: View {
  let amount: TokenAmount?
  var style = WalletType.display

  var body: some View {
    let parts = amount?.parts(locale: Localizer.shared.language.locale)
    // Whole steps instead of a scale factor, which would shrink the digits but not
    // the space taken from between them.
    ViewThatFits(in: .horizontal) {
      ForEach([1, 0.88, 0.76, 0.66, 0.56], id: \.self) { step in
        text(parts, style.with(size: style.size * step))
      }
      text(parts, style.with(size: style.size * 0.46)).minimumScaleFactor(0.5)
    }
    .accessibilityElement(children: .ignore)
    .accessibilityLabel(amount.map(Wording.amount) ?? t("Balances unavailable"))
  }

  private func text(_ parts: TokenAmount.Parts?, _ style: TypeStyle) -> some View {
    (Text(Self.spaced(parts?.whole ?? "—")).foregroundStyle(WalletColor.textStrong)
      + Text(Self.spaced(parts?.fraction ?? "")).foregroundStyle(WalletColor.textMuted))
      .type(style)
      .monospacedDigit()
      .lineLimit(1)
  }

  /// Large digits stand close together, but the marks between them need room on both sides.
  private static func spaced(_ digits: String) -> AttributedString {
    var text = AttributedString(digits)
    var index = text.startIndex
    while index < text.endIndex {
      let next = text.characters.index(after: index)
      if !text.characters[index].isNumber {
        let before = index > text.startIndex ? text.characters.index(before: index) : index
        text[before..<next].tracking = 0
      }
      index = next
    }
    // What follows the last digit is the decimal mark.
    if let last = text.characters.indices.last { text[last...].tracking = 0 }
    return text
  }
}

/// A row that opens another screen.
/// Chooses one of the wallet's assets, drawn like the other fields.
struct AssetField: View {
  @Binding var assetID: String
  let choices: [Holding]

  var body: some View {
    Field(t("Asset")) {
      Menu {
        ForEach(choices) { holding in
          Button("\(AssetID.label(holding.assetID)) · \(Wording.amount(holding.quantity))") {
            assetID = holding.assetID
          }
        }
      } label: {
        HStack(spacing: 10) {
          KamonCrest(id: assetID, size: .small)
          Text(AssetID.label(assetID))
          Spacer()
          IconView(.chevron, size: 16).rotationEffect(.degrees(90)).foregroundStyle(WalletColor.textMuted)
        }
        .contentShape(Rectangle())
      }
      .menuStyle(.button)
      .buttonStyle(.plain)
      .menuIndicator(.hidden)
    }
  }
}

struct LinkRow<Label: View>: View {
  let action: () -> Void
  @ViewBuilder let label: Label

  var body: some View {
    Button(action: action) {
      HStack(spacing: 12) {
        HStack(spacing: 12) { label }.frame(maxWidth: .infinity, alignment: .leading)
        IconView(.chevron, size: 16).foregroundStyle(WalletColor.textMuted)
      }
      .frame(minHeight: 48)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
  }
}
