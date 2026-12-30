import CoreText
import SwiftUI

/// One colour for each theme, as 0xAARRGGBB. It resolves from the environment,
/// so it can be used wherever SwiftUI takes a shape style.
public struct ThemeColor: ShapeStyle, Hashable, Sendable {
  public let dark: UInt32
  public let light: UInt32

  public init(dark: UInt32, light: UInt32) {
    self.dark = dark
    self.light = light
  }

  public func resolve(in environment: EnvironmentValues) -> Color {
    color(in: environment.colorScheme)
  }

  public func color(in scheme: ColorScheme) -> Color {
    Color(argb: scheme == .dark ? dark : light)
  }
}

public struct ThemeGradient: ShapeStyle, Hashable, Sendable {
  /// CSS degrees: 180 runs from top to bottom.
  public let angle: Double
  public let isRadial: Bool
  public let dark: [UInt32]
  public let light: [UInt32]

  public init(angle: Double, isRadial: Bool, dark: [UInt32], light: [UInt32]) {
    self.angle = angle
    self.isRadial = isRadial
    self.dark = dark
    self.light = light
  }

  public func colors(in scheme: ColorScheme) -> [Color] {
    (scheme == .dark ? dark : light).map(Color.init(argb:))
  }

  public func resolve(in environment: EnvironmentValues) -> AnyShapeStyle {
    let gradient = Gradient(colors: colors(in: environment.colorScheme))
    if isRadial {
      return AnyShapeStyle(
        RadialGradient(gradient: gradient, center: .center, startRadius: 0, endRadius: 120)
      )
    }
    let radians = angle * .pi / 180
    let (x, y) = (sin(radians) / 2, -cos(radians) / 2)
    return AnyShapeStyle(
      LinearGradient(
        gradient: gradient,
        startPoint: UnitPoint(x: 0.5 - x, y: 0.5 - y),
        endPoint: UnitPoint(x: 0.5 + x, y: 0.5 + y)
      )
    )
  }
}

extension Color {
  init(argb: UInt32) {
    self.init(
      .sRGB,
      red: Double((argb >> 16) & 0xFF) / 255,
      green: Double((argb >> 8) & 0xFF) / 255,
      blue: Double(argb & 0xFF) / 255,
      opacity: Double(argb >> 24) / 255
    )
  }
}

public struct TypeStyle: Hashable, Sendable {
  public let size: CGFloat
  public let weight: Int
  /// A share of the size, as in CSS em.
  public let tracking: CGFloat

  public init(size: CGFloat, weight: Int, tracking: CGFloat) {
    self.size = size
    self.weight = weight
    self.tracking = tracking
  }

  public func with(size: CGFloat? = nil, weight: Int? = nil) -> TypeStyle {
    TypeStyle(size: size ?? self.size, weight: weight ?? self.weight, tracking: tracking)
  }

  /// Sora, scaled with the system text size. Glyphs that Sora lacks come from
  /// the system font through the normal fallback.
  public var font: Font {
    SoraFont.register()
    return .custom(SoraFont.name(weight: weight), size: size, relativeTo: relativeStyle)
  }

  private var relativeStyle: Font.TextStyle {
    switch size {
    case 40...: .largeTitle
    case 26..<40: .title
    case 17..<26: .title3
    case 14..<17: .body
    default: .caption
    }
  }
}

public enum SoraFont {
  static func name(weight: Int) -> String {
    switch weight {
    case ..<450: "Sora-Regular"
    case ..<550: "Sora-Medium"
    case ..<650: "Sora-SemiBold"
    case ..<750: "Sora-Bold"
    default: "Sora-ExtraBold"
    }
  }

  private static let registered: Bool = {
    let directory = Bundle.module.url(forResource: "Fonts", withExtension: nil)
    let files = directory.flatMap {
      try? FileManager.default.contentsOfDirectory(at: $0, includingPropertiesForKeys: nil)
    }
    for file in files ?? [] where file.pathExtension == "ttf" {
      CTFontManagerRegisterFontsForURL(file as CFURL, .process, nil)
    }
    return true
  }()

  public static func register() { _ = registered }
}

extension View {
  public func type(_ style: TypeStyle) -> some View {
    font(style.font).tracking(style.size * style.tracking)
  }

  public func type(_ style: TypeStyle, _ color: ThemeColor) -> some View {
    type(style).foregroundStyle(color)
  }
}

extension EnvironmentValues {
  /// Draws artwork at rest: for snapshots, and wherever motion is unwelcome.
  @Entry public var stillArtwork = false
  /// Set by screens that are narrower than a sidebar layout.
  @Entry public var isCompact = false
}
