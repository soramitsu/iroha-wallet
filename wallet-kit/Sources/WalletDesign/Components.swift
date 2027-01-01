import SwiftUI

// MARK: Buttons

/// The one main action of a screen.
public struct PrimaryButtonStyle: ButtonStyle {
  private let onStage: Bool
  private let fills: Bool
  @Environment(\.isEnabled) private var isEnabled
  @Environment(\.colorScheme) private var scheme

  public init(onStage: Bool = false, fills: Bool = false) {
    self.onStage = onStage
    self.fills = fills
  }

  public func makeBody(configuration: Configuration) -> some View {
    let shape = RoundedRectangle(
      cornerRadius: onStage ? 16 : WalletRadius.control, style: .continuous
    )
    configuration.label
      .type(WalletType.strong.with(weight: 700))
      .foregroundStyle(isEnabled ? AnyShapeStyle(.white) : AnyShapeStyle(WalletColor.textMuted))
      .multilineTextAlignment(.center)
      .padding(.horizontal, 18)
      .padding(.vertical, 8)
      .frame(maxWidth: fills ? .infinity : nil, minHeight: onStage ? 52 : 44)
      .background {
        if isEnabled {
          shape.fill(WalletGradient.accent)
            .shadow(
              color: WalletGradient.accent.colors(in: scheme)[0].opacity(0.28), radius: 9, y: 5
            )
        } else {
          shape.fill(WalletColor.surfaceSoft).overlay { shape.strokeBorder(WalletColor.border) }
        }
      }
      .contentShape(shape)
      .opacity(configuration.isPressed ? 0.82 : 1)
      .animation(.easeOut(duration: WalletMotion.fast), value: configuration.isPressed)
  }
}

public struct SecondaryButtonStyle: ButtonStyle {
  public enum Kind: Sendable { case plain, danger, quiet }
  private let kind: Kind
  private let onStage: Bool
  private let fills: Bool
  @Environment(\.isEnabled) private var isEnabled

  public init(_ kind: Kind = .plain, onStage: Bool = false, fills: Bool = false) {
    self.kind = kind
    self.onStage = onStage
    self.fills = fills
  }

  public func makeBody(configuration: Configuration) -> some View {
    let shape = RoundedRectangle(
      cornerRadius: onStage ? 16 : WalletRadius.control, style: .continuous
    )
    let text: ThemeColor =
      switch kind {
      case _ where !isEnabled: WalletColor.textMuted
      case .danger: WalletColor.danger
      case .quiet: WalletColor.accentStrong
      case .plain: WalletColor.textStrong
      }
    configuration.label
      .type(WalletType.strong, text)
      .multilineTextAlignment(.center)
      .padding(.horizontal, kind == .quiet ? 10 : 16)
      .padding(.vertical, 8)
      .frame(maxWidth: fills ? .infinity : nil, minHeight: onStage ? 52 : 44)
      .background {
        if kind != .quiet {
          shape.fill(isEnabled ? WalletColor.surfaceRaised : WalletColor.surfaceSoft)
            .overlay { shape.strokeBorder(WalletColor.border) }
        }
      }
      .contentShape(shape)
      .opacity(configuration.isPressed ? 0.7 : 1)
      .animation(.easeOut(duration: WalletMotion.fast), value: configuration.isPressed)
  }
}

/// An icon and a word, for any of the button styles.
public struct ButtonLabel: View {
  private let title: String
  private let icon: WalletIcon?
  private let isBusy: Bool

  public init(_ title: String, icon: WalletIcon? = nil, isBusy: Bool = false) {
    self.title = title
    self.icon = icon
    self.isBusy = isBusy
  }

  public var body: some View {
    HStack(spacing: 8) {
      if isBusy {
        ProgressView().controlSize(.small)
      } else if let icon {
        IconView(icon, size: 18)
      }
      Text(title)
    }
  }
}

// MARK: Panels

/// A raised panel with one border line and no shadow.
public struct Panel<Content: View>: View {
  private let title: String?
  private let detail: String?
  private let content: Content

  public init(_ title: String? = nil, detail: String? = nil, @ViewBuilder content: () -> Content) {
    self.title = title
    self.detail = detail
    self.content = content()
  }

  public var body: some View {
    VStack(alignment: .leading, spacing: WalletSpace.x4) {
      if let title { SectionTitle(title, detail: detail) }
      content
    }
    .padding(20)
    .frame(maxWidth: .infinity, alignment: .leading)
    .panelBackground()
  }
}

public struct SectionTitle: View {
  private let title: String
  private let detail: String?

  public init(_ title: String, detail: String? = nil) {
    self.title = title
    self.detail = detail
  }

  public var body: some View {
    VStack(alignment: .leading, spacing: 5) {
      Text(title).type(WalletType.heading, WalletColor.textStrong)
        .accessibilityAddTraits(.isHeader)
      if let detail { Text(detail).type(WalletType.body.with(size: 14), WalletColor.textMuted) }
    }
    .fixedSize(horizontal: false, vertical: true)
  }
}

extension View {
  public func panelBackground(_ fill: ThemeColor = WalletColor.surfaceRaised) -> some View {
    let shape = RoundedRectangle(cornerRadius: WalletRadius.panel, style: .continuous)
    return background { shape.fill(fill).overlay { shape.strokeBorder(WalletColor.border) } }
  }
}

public struct Hairline: View {
  public init() {}
  public var body: some View {
    Rectangle().fill(WalletColor.border).frame(height: 1).accessibilityHidden(true)
  }
}

// MARK: Status

public enum Tone: Sendable, Hashable {
  case neutral, accent, success, warning, danger

  public var color: ThemeColor {
    switch self {
    case .neutral: WalletColor.textMuted
    case .accent: WalletColor.accentStrong
    case .success: WalletColor.success
    case .warning: WalletColor.warning
    case .danger: WalletColor.danger
    }
  }

  public var soft: ThemeColor {
    switch self {
    case .neutral: WalletColor.surfaceSoft
    // Red text on the red tint falls just short of 4.5:1 in the dark theme.
    case .accent: WalletColor.surfaceSoft
    case .success: WalletColor.successSoft
    case .warning: WalletColor.warningSoft
    case .danger: WalletColor.dangerSoft
    }
  }
}

public struct Pill: View {
  private let text: String
  private let tone: Tone

  public init(_ text: String, tone: Tone = .neutral) {
    self.text = text
    self.tone = tone
  }

  public var body: some View {
    Text(text)
      .type(WalletType.label, tone.color)
      .lineLimit(1)
      .fixedSize()
      .padding(.horizontal, 10)
      .padding(.vertical, 5)
      .background(tone.soft, in: Capsule())
  }
}

/// A message about the screen's state, in words rather than colour alone.
public struct Notice<Actions: View>: View {
  private let title: String?
  private let message: String
  private let tone: Tone
  private let actions: Actions

  public init(
    _ message: String, title: String? = nil, tone: Tone = .neutral,
    @ViewBuilder actions: () -> Actions = { EmptyView() }
  ) {
    self.title = title
    self.message = message
    self.tone = tone
    self.actions = actions()
  }

  public var body: some View {
    let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
    VStack(alignment: .leading, spacing: 10) {
      VStack(alignment: .leading, spacing: 4) {
        if let title { Text(title).type(WalletType.strong, WalletColor.textStrong) }
        Text(message).type(
          WalletType.body.with(size: 14),
          title == nil && tone != .neutral ? tone.color : WalletColor.text
        )
      }
      .fixedSize(horizontal: false, vertical: true)
      actions
    }
    .padding(14)
    .frame(maxWidth: .infinity, alignment: .leading)
    .background { shape.fill(tone.soft) }
    .accessibilityElement(children: .contain)
  }
}

public struct EmptyMessage<Actions: View>: View {
  private let icon: WalletIcon
  private let title: String
  private let message: String?
  private let actions: Actions

  public init(
    _ icon: WalletIcon, _ title: String, message: String? = nil,
    @ViewBuilder actions: () -> Actions = { EmptyView() }
  ) {
    self.icon = icon
    self.title = title
    self.message = message
    self.actions = actions()
  }

  public var body: some View {
    VStack(spacing: 10) {
      IconView(icon, size: 24)
        .foregroundStyle(WalletColor.accentStrong)
        .padding(14)
        .background(WalletColor.accentSoft, in: RoundedRectangle(cornerRadius: 14))
      Text(title).type(WalletType.strong, WalletColor.textStrong)
      if let message { Text(message).type(WalletType.body.with(size: 14), WalletColor.textMuted) }
      actions.padding(.top, 4)
    }
    .multilineTextAlignment(.center)
    .fixedSize(horizontal: false, vertical: true)
    .frame(maxWidth: .infinity)
    .padding(.horizontal, 16)
    .padding(.vertical, 26)
  }
}

// MARK: Facts

public struct Fact: Identifiable, Sendable {
  public let label: String
  public let value: String
  public let isCode: Bool
  public var id: String { label }

  public init(_ label: String, _ value: String, isCode: Bool = false) {
    self.label = label
    self.value = value
    self.isCode = isCode
  }
}

/// Labels beside values, or above them when there is no room.
public struct FactList: View {
  private let facts: [Fact]

  public init(_ facts: [Fact]) { self.facts = facts }

  public var body: some View {
    VStack(alignment: .leading, spacing: 0) {
      ForEach(Array(facts.enumerated()), id: \.offset) { index, fact in
        if index > 0 { Hairline() }
        row(fact).padding(.vertical, 10)
      }
    }
  }

  private func row(_ fact: Fact) -> some View {
    ViewThatFits(in: .horizontal) {
      HStack(alignment: .firstTextBaseline, spacing: 16) {
        label(fact)
        Spacer(minLength: 12)
        value(fact).lineLimit(1)
      }
      VStack(alignment: .leading, spacing: 4) {
        label(fact)
        value(fact).fixedSize(horizontal: false, vertical: true)
      }
      .frame(maxWidth: .infinity, alignment: .leading)
    }
    .accessibilityElement(children: .combine)
  }

  private func label(_ fact: Fact) -> some View {
    Text(fact.label).type(WalletType.body.with(size: 14), WalletColor.textMuted)
  }

  private func value(_ fact: Fact) -> some View {
    Text(fact.value)
      .font(
        fact.isCode ? .system(.footnote, design: .monospaced) : WalletType.strong.with(size: 14).font
      )
      .monospacedDigit()
      .foregroundStyle(WalletColor.textStrong)
      .textSelection(.enabled)
  }
}

/// Two to four numbers side by side, for a screen's main figures.
public struct FigureGrid: View {
  private let facts: [Fact]

  public init(_ facts: [Fact]) { self.facts = facts }

  public var body: some View {
    LazyVGrid(
      columns: [GridItem(.adaptive(minimum: 138), spacing: 12, alignment: .top)], spacing: 12
    ) {
      ForEach(facts) { fact in
        VStack(alignment: .leading, spacing: 6) {
          Text(fact.label).type(WalletType.label, WalletColor.textMuted)
          Text(fact.value)
            .type(WalletType.heading, WalletColor.textStrong)
            .monospacedDigit()
            .minimumScaleFactor(0.6)
            .lineLimit(1)
        }
        .padding(14)
        .frame(maxWidth: .infinity, minHeight: 74, alignment: .topLeading)
        .background(WalletColor.surfaceSoft, in: RoundedRectangle(cornerRadius: 14))
        .accessibilityElement(children: .combine)
      }
    }
  }
}

// MARK: Forms

public struct Field<Content: View>: View {
  private let label: String
  private let help: String?
  private let error: String?
  private let isBoxed: Bool
  private let content: Content

  /// `isBoxed` is off for a control that draws its own frame.
  public init(
    _ label: String, help: String? = nil, error: String? = nil, isBoxed: Bool = true,
    @ViewBuilder content: () -> Content
  ) {
    self.label = label
    self.help = help
    self.error = error
    self.isBoxed = isBoxed
    self.content = content()
  }

  public var body: some View {
    VStack(alignment: .leading, spacing: 7) {
      Text(label).type(WalletType.strong.with(size: 14), WalletColor.textStrong)
        .accessibilityHidden(true)
      content
        .type(WalletType.body, WalletColor.textStrong)
        .padding(.horizontal, isBoxed ? 13 : 0)
        .padding(.vertical, isBoxed ? 6 : 0)
        .frame(maxWidth: .infinity, minHeight: 46, alignment: .leading)
        .background { if isBoxed { box } }
        .modifier(FieldName(label: label, hint: error ?? help ?? "", isGroup: !isBoxed))
      if let note = error ?? help {
        Text(note)
          .type(WalletType.body.with(size: 13), error == nil ? WalletColor.textMuted : Tone.danger.color)
          .fixedSize(horizontal: false, vertical: true)
      }
    }
  }

  private var box: some View {
    let shape = RoundedRectangle(cornerRadius: WalletRadius.control, style: .continuous)
    return shape.fill(WalletColor.surfaceInset)
      .overlay { shape.strokeBorder(error == nil ? WalletColor.borderStrong : WalletColor.danger) }
  }
}

/// What a screen reader calls a field. A control with several choices is a named group,
/// so that each choice keeps its own name.
private struct FieldName: ViewModifier {
  let label: String
  let hint: String
  let isGroup: Bool

  func body(content: Content) -> some View {
    if isGroup {
      content.accessibilityElement(children: .contain).accessibilityLabel(label).accessibilityHint(hint)
    } else {
      content.accessibilityLabel(label).accessibilityHint(hint)
    }
  }
}

/// A choice among a few options that all stay in view.
public struct Segments<Value: Hashable>: View {
  private let options: [(value: Value, title: String)]
  @Binding private var selection: Value

  public init(_ options: [(value: Value, title: String)], selection: Binding<Value>) {
    self.options = options
    _selection = selection
  }

  public var body: some View {
    HStack(spacing: 4) {
      ForEach(options, id: \.value) { option in
        let isSelected = option.value == selection
        Button {
          withAnimation(.easeOut(duration: WalletMotion.fast)) { selection = option.value }
        } label: {
          Text(option.title)
            .type(
              WalletType.strong.with(size: 14),
              isSelected ? WalletColor.textStrong : WalletColor.textMuted
            )
            .lineLimit(1)
            .minimumScaleFactor(0.75)
            .padding(.horizontal, 8)
            .frame(maxWidth: .infinity, minHeight: 44)
            .background {
              if isSelected {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                  .fill(WalletColor.surfaceRaised)
                  .overlay {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                      .strokeBorder(WalletColor.border)
                  }
              }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
      }
    }
    .padding(3)
    .background(WalletColor.surfaceInset, in: RoundedRectangle(cornerRadius: 13))
  }
}

/// Where a decision or a sale stands, as a list of steps.
public struct StageTrack: View {
  public struct Step: Identifiable, Sendable {
    public enum State: Sendable { case done, current, upcoming }
    public let title: String
    public let state: State
    public var id: String { title }
    public init(_ title: String, _ state: State) {
      self.title = title
      self.state = state
    }
  }

  private let steps: [Step]
  public init(_ steps: [Step]) { self.steps = steps }

  public var body: some View {
    VStack(alignment: .leading, spacing: 12) {
      ForEach(steps) { step in
        HStack(spacing: 12) {
          marker(step.state)
          Text(step.title).type(
            step.state == .current ? WalletType.strong : WalletType.body,
            step.state == .upcoming ? WalletColor.textMuted : WalletColor.textStrong
          )
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(step.state == .current ? .isSelected : [])
      }
    }
  }

  private func marker(_ state: Step.State) -> some View {
    ZStack {
      Circle().strokeBorder(
        state == .upcoming ? WalletColor.borderStrong : WalletColor.accent, lineWidth: 2
      )
      if state == .done { Circle().fill(WalletColor.accent).padding(5) }
      if state == .current { Circle().fill(WalletColor.accent) }
    }
    .frame(width: 18, height: 18)
  }
}

/// A disclosure with the wallet's own look and a full-width touch target.
public struct MoreDetails<Content: View>: View {
  private let title: String
  private let content: Content
  @State private var isOpen: Bool

  public init(_ title: String, isOpen: Bool = false, @ViewBuilder content: () -> Content) {
    self.title = title
    _isOpen = State(initialValue: isOpen)
    self.content = content()
  }

  public var body: some View {
    VStack(alignment: .leading, spacing: 8) {
      Button {
        withAnimation(.easeOut(duration: WalletMotion.route)) { isOpen.toggle() }
      } label: {
        HStack {
          Text(title).type(WalletType.strong, WalletColor.textStrong)
          Spacer()
          IconView(.chevron, size: 16)
            .foregroundStyle(WalletColor.textMuted)
            .rotationEffect(.degrees(isOpen ? 90 : 0))
        }
        .frame(minHeight: 44)
        .contentShape(Rectangle())
      }
      .buttonStyle(.plain)
      .accessibilityValue(isOpen ? t("Expanded") : t("Collapsed"))
      if isOpen { content.transition(.opacity) }
    }
  }
}
