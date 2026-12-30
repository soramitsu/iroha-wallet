import Foundation

public enum KaigiProblem: Error, Equatable, Sendable {
  case invalidInvite
  /// The call is over, or its 24 hours are.
  case ended
  /// What the other side wrote does not open or does not fit this call.
  case unreadable
  case media(String)
}

/// The link to one call. Its secret opens the host's sealed offer, so it travels only
/// from person to person and never to a server.
public struct KaigiInvite: Hashable, Sendable {
  static let secretLength = 24
  static let domain = "kaigi.universal"

  public let callID: String
  let secret: Data

  init(callID: String, secret: Data) throws {
    guard Self.isCallID(callID), secret.count == Self.secretLength else {
      throw KaigiProblem.invalidInvite
    }
    self.callID = callID
    self.secret = secret
  }

  private init() {
    callID = "\(Self.domain):kaigi-\(Data.random(8).hexText)"
    secret = .random(Self.secretLength)
  }

  /// A call that does not exist yet.
  static func new() -> KaigiInvite { KaigiInvite() }

  /// `iroha://kaigi/join?call=…&secret=…`, or the same call as a page of the web app.
  public init(_ text: String) throws {
    let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
    guard let parts = URLComponents(string: text), parts.user == nil, parts.password == nil else {
      throw KaigiProblem.invalidInvite
    }
    let isLink = parts.scheme == "iroha" && parts.host == "kaigi" && parts.path == "/join"
      && parts.fragment == nil && parts.port == nil
    let query: [URLQueryItem]?
    if isLink {
      query = parts.queryItems
    } else if ["http", "https", "iroha-app", nil].contains(parts.scheme), parts.query == nil,
      let page = parts.percentEncodedFragment, page.hasPrefix("/kaigi?")
    {
      query = URLComponents(string: page)?.queryItems
    } else {
      query = nil
    }
    guard let query, query.count == 2,
      let call = query.first(where: { $0.name == "call" })?.value,
      let secret = query.first(where: { $0.name == "secret" })?.value,
      let bytes = Data(base64URL: secret)
    else { throw KaigiProblem.invalidInvite }
    try self.init(callID: call, secret: bytes)
  }

  public var link: String {
    var parts = URLComponents()
    parts.scheme = "iroha"
    parts.host = "kaigi"
    parts.path = "/join"
    parts.queryItems = [
      URLQueryItem(name: "call", value: callID),
      URLQueryItem(name: "secret", value: secret.base64URL),
    ]
    return parts.string ?? ""
  }

  /// What people can compare to know that they are in the same call.
  public var code: String { Self.code(of: callID) }

  static func code(of callID: String) -> String {
    let name = String(callID.split(separator: ":").last ?? "")
    let code = name.hasPrefix("kaigi-") ? String(name.dropFirst(6)) : name
    return code.isEmpty ? name : code
  }

  /// `domain.dataspace:name`, written exactly as the ledger does.
  static func isCallID(_ text: String) -> Bool {
    let label = /[a-z0-9]([a-z0-9-]*[a-z0-9])?/
    let parts = text.split(separator: ":", omittingEmptySubsequences: false)
    guard parts.count == 2, !parts[1].isEmpty,
      text.precomposedStringWithCanonicalMapping.unicodeScalars.elementsEqual(text.unicodeScalars)
    else { return false }
    let labels = parts[0].split(separator: ".", omittingEmptySubsequences: false)
    return labels.count == 2 && labels.allSatisfy { $0.wholeMatch(of: label) != nil }
      && !parts[1].contains { $0.isWhitespace || "@#$".contains($0) }
  }
}

extension Data {
  /// Without padding, as Kaigi writes every binary field.
  var base64URL: String {
    base64EncodedString().replacing("+", with: "-").replacing("/", with: "_").replacing("=", with: "")
  }

  init?(base64URL text: String) {
    let base64 = text.replacing("-", with: "+").replacing("_", with: "/")
    let padding = String(repeating: "=", count: (4 - base64.count % 4) % 4)
    guard let data = Data(base64Encoded: base64 + padding), data.base64URL == text else {
      return nil
    }
    self = data
  }
}
