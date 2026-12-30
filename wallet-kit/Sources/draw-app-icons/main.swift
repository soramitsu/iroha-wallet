import ImageIO
import SwiftUI
import UniformTypeIdentifiers
import WalletDesign

/// The logo's flower on the dawn, over the waves.
struct AppIcon: View {
  let side: CGFloat
  /// A Mac icon keeps a margin and rounds its own corners; iOS does that itself.
  let isMac: Bool

  var body: some View {
    let art = side * (isMac ? 0.805 : 1)
    Canvas { context, size in
      let unit = size.width / 100
      func circle(_ x: CGFloat, _ y: CGFloat, _ radius: CGFloat) -> Path {
        Path(ellipseIn: CGRect(
          x: (x - radius) * unit, y: (y - radius) * unit, width: radius * 2 * unit,
          height: radius * 2 * unit
        ))
      }
      context.fill(
        Path(CGRect(origin: .zero, size: size)),
        with: .linearGradient(
          Gradient(colors: WalletGradient.stage.colors(in: .light)), startPoint: .zero,
          endPoint: CGPoint(x: 0, y: size.height)
        )
      )
      let fill = GraphicsContext.Shading.color(WalletColor.waveFill.color(in: .light))
      let line = GraphicsContext.Shading.color(WalletColor.waveLine.color(in: .light))
      for row in 0..<3 {
        for column in -1...5 {
          let x = CGFloat(column) * 25 + (row.isMultiple(of: 2) ? 0 : 12.5)
          let y = 88 + CGFloat(row) * 7
          context.fill(circle(x, y, 13), with: fill)
          for ring in [13.0, 9.2, 5.4] {
            context.stroke(circle(x, y, ring), with: line, lineWidth: 0.7 * unit)
          }
        }
      }
      var flower = context
      let width = size.width * 0.62
      flower.translateBy(x: (size.width - width) / 2, y: size.height * 0.11)
      BrandMark.draw(in: flower, size: CGSize(width: width, height: width * 0.96))
    }
    .frame(width: art, height: art)
    .clipShape(RoundedRectangle(cornerRadius: isMac ? art * 0.225 : 0, style: .continuous))
    .frame(width: side, height: side)
  }
}

@MainActor func write(_ side: CGFloat, isMac: Bool, to path: String) throws {
  let renderer = ImageRenderer(content: AppIcon(side: side, isMac: isMac))
  // The App Store refuses an iOS icon with transparency.
  renderer.isOpaque = !isMac
  let url = URL(fileURLWithPath: path)
  guard let image = renderer.cgImage,
    let destination = CGImageDestinationCreateWithURL(
      url as CFURL, UTType.png.identifier as CFString, 1, nil
    )
  else { throw CocoaError(.fileWriteUnknown) }
  CGImageDestinationAddImage(destination, image, nil)
  guard CGImageDestinationFinalize(destination) else { throw CocoaError(.fileWriteUnknown) }
}

let root = URL(fileURLWithPath: #filePath)
  .deletingLastPathComponent().appending(path: "../../..").standardizedFileURL.path()
try write(1024, isMac: false, to: "\(root)/ios/App/Assets.xcassets/AppIcon.appiconset/icon.png")
for side in [16, 32, 64, 128, 256, 512, 1024] {
  try write(
    CGFloat(side), isMac: true,
    to: "\(root)/macos/App/Assets.xcassets/AppIcon.appiconset/icon-\(side).png"
  )
}
