import SwiftUI

/// Reads the generated paths, which use only absolute M, L, C and Z.
public enum VectorPath {
  public static func path(_ text: String) -> Path {
    var path = Path()
    var numbers: [CGFloat] = []
    var command: Character = "M"

    func flush() {
      switch command {
      case "M" where numbers.count == 2:
        path.move(to: CGPoint(x: numbers[0], y: numbers[1]))
      case "L":
        for index in stride(from: 0, to: numbers.count - 1, by: 2) {
          path.addLine(to: CGPoint(x: numbers[index], y: numbers[index + 1]))
        }
      case "C":
        for index in stride(from: 0, to: numbers.count - 5, by: 6) {
          path.addCurve(
            to: CGPoint(x: numbers[index + 4], y: numbers[index + 5]),
            control1: CGPoint(x: numbers[index], y: numbers[index + 1]),
            control2: CGPoint(x: numbers[index + 2], y: numbers[index + 3])
          )
        }
      default: break
      }
      numbers.removeAll(keepingCapacity: true)
    }

    var token = ""
    func endNumber() {
      if let value = Double(token) { numbers.append(CGFloat(value)) }
      token = ""
    }
    for character in text {
      switch character {
      case "M", "L", "C", "Z":
        endNumber()
        flush()
        command = character
        if character == "Z" { path.closeSubpath() }
      case " ", ",":
        endNumber()
      case "-" where !token.isEmpty && token.last != "e":
        endNumber()
        token = "-"
      default:
        token.append(character)
      }
    }
    endNumber()
    flush()
    return path
  }
}

/// A line icon on its 24 × 24 field, in the current foreground style.
public struct IconView: View {
  private let icon: WalletIcon
  private let size: CGFloat
  private let mirrors: Bool
  @Environment(\.layoutDirection) private var direction

  public init(_ icon: WalletIcon, size: CGFloat = 20) {
    self.icon = icon
    self.size = size
    mirrors = [.send, .receive, .chevron].contains(icon)
  }

  public var body: some View {
    IconShape(icon: icon)
      .stroke(style: StrokeStyle(lineWidth: 1.8 * size / 24, lineCap: .round, lineJoin: .round))
      .frame(width: size, height: size)
      .scaleEffect(x: mirrors && direction == .rightToLeft ? -1 : 1)
      .accessibilityHidden(true)
  }
}

struct IconShape: Shape {
  let icon: WalletIcon

  func path(in rect: CGRect) -> Path {
    var path = Path()
    for text in icon.paths { path.addPath(VectorPath.path(text)) }
    let scale = min(rect.width, rect.height) / 24
    return path.applying(
      CGAffineTransform(translationX: rect.minX, y: rect.minY).scaledBy(x: scale, y: scale)
    )
  }
}
