import Foundation
import Observation

public struct WalletLanguage: Hashable, Identifiable, Sendable {
  public let id: String
  public let name: String
  public var isRightToLeft: Bool { ["ar-SA", "fa-IR", "he-IL", "ur-PK"].contains(id) }
  public var locale: Locale { Locale(identifier: id) }

  /// The languages of the desktop wallet that Apple's fonts can show.
  public static let all: [WalletLanguage] = [
    ("en-US", "English"), ("ar-SA", "العربية"), ("az-AZ", "Azərbaycanca"), ("ca-ES", "Català"),
    ("cs-CZ", "Čeština"), ("de-DE", "Deutsch"), ("es-ES", "Español"), ("fa-IR", "فارسی"),
    ("fi-FI", "Suomi"), ("fr-FR", "Français"), ("he-IL", "עברית"), ("hi-IN", "हिन्दी"),
    ("hu-HU", "Magyar"), ("id-ID", "Bahasa Indonesia"), ("it-IT", "Italiano"),
    ("ja-JP", "日本語"), ("ko-KR", "한국어"), ("ms-MY", "Bahasa Melayu"), ("nb-NO", "Norsk bokmål"),
    ("nl-NL", "Nederlands"), ("pl-PL", "Polski"), ("pt-PT", "Português"), ("ru-RU", "Русский"),
    ("sr-RS", "Српски"), ("sl-SI", "Slovenščina"), ("tr-TR", "Türkçe"), ("uk-UA", "Українська"),
    ("ur-PK", "اردو"), ("vi-VN", "Tiếng Việt"), ("zh-CN", "简体中文"), ("zh-TW", "繁體中文"),
  ].map { WalletLanguage(id: $0.0, name: $0.1) }

  public static let english = all[0]

  /// The best match for the device's own order of languages.
  public static func preferred(_ identifiers: [String] = Locale.preferredLanguages)
    -> WalletLanguage
  {
    for identifier in identifiers {
      if let exact = all.first(where: { $0.id == identifier }) { return exact }
      let lower = identifier.lowercased()
      if lower.hasPrefix("zh-hant") || lower.hasPrefix("zh-tw") || lower.hasPrefix("zh-hk") {
        return all.last!
      }
      let code = lower.prefix { $0 != "-" }
      let alias = ["nn": "nb", "no": "nb", "iw": "he", "in": "id"][String(code)] ?? String(code)
      if let match = all.first(where: { $0.id.hasPrefix("\(alias)-") }) { return match }
    }
    return english
  }
}

/// The chosen language. Views that call `t` follow a change at once.
@MainActor @Observable
public final class Localizer {
  public static let shared = Localizer()

  public private(set) var language: WalletLanguage
  private var table: [String: String]

  init(language: WalletLanguage = .english) {
    self.language = language
    table = Self.load(language)
  }

  public func select(_ language: WalletLanguage) {
    guard language != self.language else { return }
    table = Self.load(language)
    self.language = language
  }

  func text(_ key: String, _ values: [String: any CustomStringConvertible]) -> String {
    let template = table[key] ?? key
    guard !values.isEmpty else { return template }
    // Read once from left to right, so a value is never searched for tokens.
    var result = ""
    var rest = Substring(template)
    while let open = rest.firstIndex(of: "{") {
      result += rest[..<open]
      let tail = rest[rest.index(after: open)...]
      guard let close = tail.firstIndex(of: "}"), let value = values[String(tail[..<close])] else {
        result += "{"
        rest = tail
        continue
      }
      result += value.description
      rest = tail[tail.index(after: close)...]
    }
    return result + rest
  }

  static func load(_ language: WalletLanguage) -> [String: String] {
    guard
      let folder = Bundle.module.url(forResource: "Copy", withExtension: nil),
      let data = try? Data(contentsOf: folder.appendingPathComponent("\(language.id).json")),
      let table = try? JSONDecoder().decode([String: String].self, from: data)
    else { return [:] }
    return table
  }
}

/// The translation of an English phrase. design/generate.mjs collects the plain
/// string literals passed here, so give a variable only when each of its values
/// is also passed as a literal somewhere.
@MainActor
public func t(_ key: String, _ values: [String: any CustomStringConvertible] = [:]) -> String {
  Localizer.shared.text(key, values)
}
