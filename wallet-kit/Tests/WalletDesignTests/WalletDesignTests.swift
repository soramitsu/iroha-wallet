import Foundation
import SwiftUI
import Testing

@testable import WalletDesign

struct KamonTests {
  private struct Vector: Decodable {
    let id, tone, shape, center, frame: String
    let petals: Int
  }

  @Test func matchesTheCrestsOfTheOtherApps() throws {
    let url = try #require(Bundle.module.url(forResource: "kamon-vectors", withExtension: "json"))
    let vectors = try JSONDecoder().decode([Vector].self, from: Data(contentsOf: url))
    #expect(vectors.count > 5)
    for vector in vectors {
      let kamon = Kamon(id: vector.id)
      #expect(kamon.tone.rawValue == vector.tone, "\(vector.id)")
      #expect(kamon.petals == vector.petals, "\(vector.id)")
      #expect(kamon.shape.rawValue == vector.shape, "\(vector.id)")
      #expect(kamon.center.rawValue == vector.center, "\(vector.id)")
      #expect(kamon.frame.rawValue == vector.frame, "\(vector.id)")
    }
  }

  /// A star behind an amount reads as a decimal point.
  @Test func starsStayClearOfTheAmount() throws {
    #expect(DawnArtwork.clearSky(for: CGSize(width: 361, height: 330)) == nil)
    let clear = try #require(DawnArtwork.clearSky(for: CGSize(width: 1000, height: 340)))
    let stars = DawnStageGeometry.stars.filter { clear.contains($0.center.x) }
    #expect(!stars.isEmpty)
    #expect(stars.count < DawnStageGeometry.stars.count)
  }

  @Test func everyPetalAndIconCanBeDrawn() {
    for shape in Kamon.Shape.allCases {
      for petals in Kamon.petalCounts {
        let path = VectorPath.path(KamonPetalPaths.path(shape: shape.rawValue, petals: petals))
        #expect(!path.isEmpty, "\(shape) \(petals)")
      }
    }
    for icon in WalletIcon.allCases {
      let bounds = IconShape(icon: icon).path(in: CGRect(x: 0, y: 0, width: 24, height: 24))
        .boundingRect
      #expect(!bounds.isEmpty, "\(icon)")
      #expect(CGRect(x: 0, y: 0, width: 24, height: 24).contains(bounds), "\(icon)")
    }
  }
}

struct ContrastTests {
  private func luminance(_ color: UInt32) -> Double {
    let parts = [16, 8, 0].map { shift -> Double in
      let value = Double((color >> UInt32(shift)) & 0xFF) / 255
      return value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * parts[0] + 0.7152 * parts[1] + 0.0722 * parts[2]
  }

  private func contrast(_ first: UInt32, _ second: UInt32) -> Double {
    let (high, low) = (
      max(luminance(first), luminance(second)), min(luminance(first), luminance(second))
    )
    return (high + 0.05) / (low + 0.05)
  }

  /// Soft fills are translucent in the dark theme, so they mix with the panel.
  private func over(_ color: UInt32, _ base: UInt32) -> UInt32 {
    let alpha = Double(color >> 24) / 255
    return [16, 8, 0].reduce(0xFF00_0000) { result, shift in
      let mixed = Double((color >> UInt32(shift)) & 0xFF) * alpha
        + Double((base >> UInt32(shift)) & 0xFF) * (1 - alpha)
      return result | UInt32(mixed.rounded()) << UInt32(shift)
    }
  }

  @Test func textReadsOnEverySurface() {
    let surfaces = [
      WalletColor.background, WalletColor.surface, WalletColor.surfaceRaised,
      WalletColor.surfaceSoft, WalletColor.surfaceInset,
    ]
    let texts = [WalletColor.text, WalletColor.textStrong, WalletColor.textMuted]
    for text in texts {
      for surface in surfaces {
        #expect(contrast(text.light, surface.light) >= 4.5)
        #expect(contrast(text.dark, surface.dark) >= 4.5)
      }
    }
  }

  @Test func statusTextReadsOnItsSoftFill() {
    for tone in [Tone.neutral, .accent, .success, .warning, .danger] {
      let panel = WalletColor.surfaceRaised
      #expect(contrast(tone.color.light, over(tone.soft.light, panel.light)) >= 4.5, "\(tone) light")
      #expect(contrast(tone.color.dark, over(tone.soft.dark, panel.dark)) >= 4.5, "\(tone) dark")
    }
  }

  @Test func whiteReadsOnThePrimaryButton() {
    for color in WalletGradient.accent.light + WalletGradient.accent.dark {
      #expect(contrast(0xFFFF_FFFF, color) >= 4.5, "\(String(color, radix: 16))")
    }
  }

  @Test func crestMarksStandOutOnTheirField() {
    for tone in KamonTone.allCases {
      #expect(contrast(tone.mark.light, tone.field.light) >= 3, "\(tone) light")
      #expect(contrast(tone.mark.dark, tone.field.dark) >= 3, "\(tone) dark")
    }
  }
}

@MainActor
struct CopyTests {
  @Test func everyLanguageHasItsTable() {
    for language in WalletLanguage.all where language != .english {
      #expect(!Localizer.load(language).isEmpty, "\(language.id)")
    }
  }

  @Test func fillsValuesOnceAndInAnyOrder() {
    let localizer = Localizer()
    #expect(localizer.text("{a} of {b}", ["a": "{b}", "b": 2]) == "{b} of 2")
    #expect(localizer.text("{unknown} stays", ["a": 1]) == "{unknown} stays")
  }

  @Test func translatesToJapanese() {
    let localizer = Localizer(language: .preferred(["ja"]))
    #expect(localizer.language.id == "ja-JP")
    #expect(localizer.text("Send", [:]) != "Send")
  }

  @Test func picksTheClosestLanguage() {
    #expect(WalletLanguage.preferred(["zh-Hant-HK"]).id == "zh-TW")
    #expect(WalletLanguage.preferred(["nn-NO", "en"]).id == "nb-NO")
    #expect(WalletLanguage.preferred(["tlh", "fr-CA"]).id == "fr-FR")
    #expect(WalletLanguage.preferred(["tlh"]).id == "en-US")
    #expect(WalletLanguage.preferred(["ar-EG"]).isRightToLeft)
  }

  @Test func soraIsBundled() {
    SoraFont.register()
    for weight in [400, 500, 600, 700, 800] {
      let font = CTFontCreateWithName(SoraFont.name(weight: weight) as CFString, 15, nil)
      #expect(CTFontCopyPostScriptName(font) as String == SoraFont.name(weight: weight))
    }
  }
}
