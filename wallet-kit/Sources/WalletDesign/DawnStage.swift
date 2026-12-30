import SwiftUI

/// The dawn panel. The balance sits on it, and so does the first screen of a new
/// wallet. Text belongs in its upper leading corner, clear of the sun.
public struct DawnStage<Content: View>: View {
  private let content: Content

  public init(@ViewBuilder content: () -> Content) { self.content = content() }

  public var body: some View {
    content
      .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
      .background { DawnArtwork() }
      .clipShape(RoundedRectangle(cornerRadius: WalletRadius.stage, style: .continuous))
      .overlay {
        RoundedRectangle(cornerRadius: WalletRadius.stage, style: .continuous)
          .strokeBorder(WalletColor.border)
      }
  }
}

public struct DawnArtwork: View {
  @Environment(\.colorScheme) private var scheme
  @Environment(\.layoutDirection) private var direction
  @Environment(\.accessibilityReduceMotion) private var reduceMotion
  @Environment(\.stillArtwork) private var still
  @State private var hasRisen = false

  public init() {}

  public var body: some View {
    let risen = hasRisen || still || reduceMotion
    GeometryReader { proxy in
      let scale = Self.scale(for: proxy.size)
      ZStack {
        layer(proxy.size, draw: Self.drawSky)
        if scheme == .dark {
          let clear = Self.clearSky(for: proxy.size)
          layer(proxy.size) { Self.drawStars(&$0, $1, in: clear) }
        }
        layer(proxy.size, draw: Self.drawSun)
          .offset(y: risen ? 0 : 84 * scale)
          .opacity(risen ? 1 : 0)
        layer(proxy.size, draw: Self.drawWaves)
      }
    }
    .scaleEffect(x: direction == .rightToLeft ? -1 : 1)
    .onAppear {
      withAnimation(.easeOut(duration: WalletMotion.sunrise)) { hasRisen = true }
    }
    .accessibilityHidden(true)
    .allowsHitTesting(false)
  }

  /// Covers the panel with the field, whatever the panel's proportions are.
  nonisolated static func scale(for size: CGSize) -> CGFloat {
    max(size.width / DawnStageGeometry.size.width, size.height / DawnStageGeometry.size.height)
  }

  /// The part of the field that no amount reaches. Behind an amount, a star reads as a
  /// decimal point, so a narrow panel has none.
  nonisolated static func clearSky(for size: CGSize) -> ClosedRange<CGFloat>? {
    guard size.width >= narrowest else { return nil }
    let end = DawnStageGeometry.size.width
    return (end - size.width / scale(for: size) * 0.4)...end
  }

  /// Narrower than this, the amount takes the panel's whole width.
  nonisolated static let narrowest: CGFloat = 580

  private func layer(
    _ size: CGSize, draw: @escaping (inout GraphicsContext, ColorScheme) -> Void
  ) -> some View {
    Canvas { context, bounds in
      let scale = Self.scale(for: bounds)
      let field = DawnStageGeometry.size
      context.translateBy(
        x: bounds.width - field.width * scale, y: bounds.height - field.height * scale
      )
      context.scaleBy(x: scale, y: scale)
      draw(&context, scheme)
    }
    .frame(width: size.width, height: size.height)
  }

  private static func circle(_ center: CGPoint, _ radius: CGFloat) -> Path {
    Path(
      ellipseIn: CGRect(
        x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2
      )
    )
  }

  private static func drawSky(_ context: inout GraphicsContext, _ scheme: ColorScheme) {
    let field = CGRect(origin: .zero, size: DawnStageGeometry.size)
    context.fill(
      Path(field),
      with: .linearGradient(
        Gradient(colors: WalletGradient.stage.colors(in: scheme)),
        startPoint: .zero, endPoint: CGPoint(x: 0, y: field.maxY)
      )
    )
  }

  private static func drawStars(
    _ context: inout GraphicsContext, _ scheme: ColorScheme, in clear: ClosedRange<CGFloat>?
  ) {
    for star in DawnStageGeometry.stars where clear?.contains(star.center.x) == true {
      context.fill(
        circle(star.center, star.radius), with: .color(WalletColor.textStrong.color(in: scheme))
      )
    }
  }

  private static func drawSun(_ context: inout GraphicsContext, _ scheme: ColorScheme) {
    let (center, radius) = (DawnStageGeometry.sunCenter, DawnStageGeometry.sunRadius)
    context.fill(
      circle(center, DawnStageGeometry.glowRadius),
      with: .radialGradient(
        Gradient(colors: WalletGradient.sunGlow.colors(in: scheme)),
        center: center, startRadius: 0, endRadius: DawnStageGeometry.glowRadius
      )
    )
    context.fill(
      circle(center, radius),
      with: .linearGradient(
        Gradient(colors: WalletGradient.sun.colors(in: scheme)),
        startPoint: CGPoint(x: 0, y: center.y - radius),
        endPoint: CGPoint(x: 0, y: center.y + radius)
      )
    )
  }

  private static func drawWaves(_ context: inout GraphicsContext, _ scheme: ColorScheme) {
    let mist = WalletGradient.stage.colors(in: scheme)[1]
    for bar in DawnStageGeometry.mist {
      context.fill(Path(roundedRect: bar, cornerRadius: bar.height / 2), with: .color(mist))
    }
    let fill = WalletColor.waveFill.color(in: scheme)
    let line = WalletColor.waveLine.color(in: scheme)
    for center in DawnStageGeometry.waveCenters {
      context.fill(circle(center, DawnStageGeometry.waveRadius), with: .color(fill))
      for ring in DawnStageGeometry.waveRings {
        context.stroke(
          circle(center, DawnStageGeometry.waveRadius * ring), with: .color(line), lineWidth: 1.2
        )
      }
    }
  }
}

/// A slow drift of petals behind everything, never over text.
public struct SakuraLayer: View {
  @Environment(\.colorScheme) private var scheme
  @Environment(\.accessibilityReduceMotion) private var reduceMotion
  @Environment(\.stillArtwork) private var still
  @Environment(\.scenePhase) private var phase

  private let count: Int
  private static let petal = VectorPath.path(KamonPetalPaths.path(shape: "sakura", petals: 5))

  public init(count: Int = 14) { self.count = count }

  public var body: some View {
    let isStill = still || reduceMotion
    TimelineView(.animation(minimumInterval: 1 / 24, paused: isStill || phase == .background)) { timeline in
      let time = isStill ? 40 : timeline.date.timeIntervalSinceReferenceDate
      Canvas { context, size in
        let color = WalletColor.petal.color(in: scheme)
        for index in 0..<count { Self.draw(index, at: time, color, in: context, size: size) }
      }
    }
    .accessibilityHidden(true)
    .allowsHitTesting(false)
  }

  private static func draw(
    _ index: Int, at time: TimeInterval, _ color: Color, in context: GraphicsContext, size: CGSize
  ) {
    // Golden-ratio steps spread the petals evenly without a stored random seed.
    let seed = (Double(index) * 0.618_034).truncatingRemainder(dividingBy: 1)
    let other = (Double(index) * 0.414_214 + 0.3).truncatingRemainder(dividingBy: 1)
    let travel = size.height + 80
    let speed = 11 + 13 * other
    let fall = (seed * travel + time * speed).truncatingRemainder(dividingBy: travel)
    let sway = sin(time * (0.25 + 0.2 * seed) + Double(index)) * 26
    var petal = context
    petal.opacity = 0.35 + 0.4 * other
    petal.translateBy(x: other * size.width + sway, y: fall - 40)
    petal.rotate(by: .radians(time * (0.18 + 0.2 * seed) + seed * 6))
    petal.scaleBy(x: 0.55 + 0.45 * cos(time * 0.5 + seed * 6), y: 0.7 + 0.5 * seed)
    petal.fill(Self.petal, with: .color(color))
  }
}

/// The page behind every panel: paper or night sky, one warm corner, petals.
public struct WalletBackdrop: View {
  @Environment(\.colorScheme) private var scheme
  @Environment(\.isCompact) private var isCompact

  public init() {}

  public var body: some View {
    ZStack {
      Rectangle().fill(WalletColor.background)
      RadialGradient(
        colors: [
          WalletGradient.sun.colors(in: scheme)[0].opacity(scheme == .dark ? 0.16 : 0.13), .clear,
        ],
        center: .topTrailing, startRadius: 0, endRadius: 520
      )
      SakuraLayer(count: isCompact ? 6 : 14)
    }
    .ignoresSafeArea()
  }
}
