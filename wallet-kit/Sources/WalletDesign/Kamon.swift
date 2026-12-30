import SwiftUI

/// The crest drawn beside each asset and account, ported from design/kamon.mjs.
///
/// A crest helps people recognise an ID they have seen before. There are only a
/// few hundred, so it never stands in for the ID and is never shown without it.
public struct Kamon: Hashable, Sendable {
  public enum Shape: String, CaseIterable, Sendable { case round, sakura, diamond, leaf }
  public enum Center: String, CaseIterable, Sendable { case dot, ring, open }
  public enum Frame: String, CaseIterable, Sendable { case thin, thick, none }

  public static let petalCounts = [3, 5, 6, 8]
  public static let xorAssetDefinitionID = "6TEAJqbb8oEPmLncoNiMRbLEK6tw"

  public let tone: KamonTone
  public let petals: Int
  public let shape: Shape
  public let center: Center
  public let frame: Frame

  public init(id: String) {
    if id == Self.xorAssetDefinitionID {
      (tone, petals, shape, center, frame) = (.shu, 5, .sakura, .ring, .thin)
      return
    }
    var state = Self.fnv1a32(id)
    if state == 0 { state = 0x9E37_79B9 }
    func pick<Choice>(_ choices: [Choice]) -> Choice {
      state ^= state << 13
      state ^= state >> 17
      state ^= state << 5
      return choices[Int(state % UInt32(choices.count))]
    }
    tone = pick(KamonTone.allCases)
    petals = pick(Self.petalCounts)
    shape = pick(Shape.allCases)
    center = pick(Center.allCases)
    frame = pick(Frame.allCases)
  }

  static func fnv1a32(_ text: String) -> UInt32 {
    text.utf8.reduce(0x811C_9DC5) { ($0 ^ UInt32($1)) &* 0x0100_0193 }
  }
}

public struct KamonCrest: View {
  public enum Size: CGFloat, Sendable { case small = 26, regular = 40, large = 56 }

  private let kamon: Kamon
  private let size: CGFloat
  @Environment(\.colorScheme) private var scheme

  public init(id: String, size: Size = .regular) {
    kamon = Kamon(id: id)
    self.size = size.rawValue
  }

  public var body: some View {
    Canvas { context, bounds in
      Self.draw(kamon, scheme: scheme, in: &context, size: bounds)
    }
    .frame(width: size, height: size)
    .accessibilityHidden(true)
  }

  static func draw(
    _ kamon: Kamon, scheme: ColorScheme, in context: inout GraphicsContext, size: CGSize
  ) {
    let mark = GraphicsContext.Shading.color(kamon.tone.mark.color(in: scheme))
    context.translateBy(x: size.width / 2, y: size.height / 2)
    context.scaleBy(x: size.width / 64, y: size.height / 64)
    context.fill(circle(32), with: .color(kamon.tone.field.color(in: scheme)))
    if kamon.frame != .none {
      context.stroke(circle(28.5), with: mark, lineWidth: kamon.frame == .thin ? 1.4 : 3)
    }
    let petal = VectorPath.path(
      KamonPetalPaths.path(shape: kamon.shape.rawValue, petals: kamon.petals)
    )
    let scale = kamon.frame == .none ? 1.08 : 0.94
    for index in 0..<kamon.petals {
      let turn = CGAffineTransform(rotationAngle: 2 * .pi * CGFloat(index) / CGFloat(kamon.petals))
        .scaledBy(x: scale, y: scale)
      context.fill(petal.applying(turn), with: mark)
    }
    switch kamon.center {
    case .dot: context.fill(circle(3.6), with: mark)
    case .ring: context.stroke(circle(3), with: mark, lineWidth: 1.6)
    case .open: break
    }
  }

  private static func circle(_ radius: CGFloat) -> Path {
    Path(ellipseIn: CGRect(x: -radius, y: -radius, width: radius * 2, height: radius * 2))
  }
}
