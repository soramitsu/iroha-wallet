import Foundation
import WalletCore

/// Asks one Torii server. A request follows no redirect, and an answer stops at a
/// fixed size.
public struct ToriiReader: Sendable {
  /// The headers that prove who asks, for one exact request.
  public typealias Signer = @Sendable (URLRequest) throws -> [String: String]

  public static let maximumBytes = 4 << 20
  /// More pages than any wallet has. It only stops an endless answer.
  static let maximumPages = 200

  private let server: URL
  private let transport: any EndpointTransport
  private let signer: Signer?

  public init(
    server: URL, transport: any EndpointTransport = URLSessionTransport(), signer: Signer? = nil
  ) {
    self.server = server
    self.transport = transport
    self.signer = signer
  }

  /// `path` holds plain text segments. Account IDs and call names are escaped here.
  func url(_ path: [String], _ query: [(String, String?)]) throws -> URL {
    guard var parts = URLComponents(url: server, resolvingAgainstBaseURL: false) else {
      throw WalletError.unreadableAnswer
    }
    parts.percentEncodedPath = "/" + path.map(Self.escaped).joined(separator: "/")
    let pairs = query.compactMap { name, value in
      value.map { "\(Self.escaped(name))=\(Self.escaped($0))" }
    }
    parts.percentEncodedQuery = pairs.isEmpty ? nil : pairs.joined(separator: "&")
    guard let url = parts.url else { throw WalletError.unreadableAnswer }
    return url
  }

  private static let unreserved = CharacterSet(
    charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
  )

  private static func escaped(_ text: String) -> String {
    text.addingPercentEncoding(withAllowedCharacters: unreserved) ?? text
  }

  func read<Answer: Decodable>(
    _ path: [String], query: [(String, String?)] = [], isSigned: Bool = false,
    as type: Answer.Type = Answer.self
  ) async throws -> Answer {
    try Self.json(await get(path, query: query, isSigned: isSigned))
  }

  func get(
    _ path: [String], query: [(String, String?)] = [], isSigned: Bool = false,
    accepting contentType: String = "application/json", maximumBytes: Int = maximumBytes
  ) async throws -> HTTPReply {
    var request = URLRequest(url: try url(path, query), timeoutInterval: 20)
    request.setValue(contentType, forHTTPHeaderField: "Accept")
    return try await send(request, isSigned: isSigned, maximumBytes: maximumBytes)
  }

  /// Asks the server to work something out. It writes nothing to the ledger.
  func ask(
    _ path: [String], _ body: Data, as contentType: String, maximumBytes: Int = maximumBytes
  ) async throws -> HTTPReply {
    var request = URLRequest(url: try url(path, []), timeoutInterval: 20)
    request.httpMethod = "POST"
    request.httpBody = body
    request.setValue(contentType, forHTTPHeaderField: "Content-Type")
    request.setValue(contentType, forHTTPHeaderField: "Accept")
    return try await send(request, isSigned: true, maximumBytes: maximumBytes)
  }

  private func send(
    _ request: URLRequest, isSigned: Bool, maximumBytes: Int = maximumBytes
  ) async throws -> HTTPReply {
    var request = request
    if isSigned {
      guard let signer else { throw WalletError.writesBlocked(.unverified) }
      for (name, value) in try signer(request) { request.setValue(value, forHTTPHeaderField: name) }
    }
    let reply: HTTPReply
    do {
      reply = try await transport.send(request, maximumBytes: maximumBytes)
    } catch let error as URLError {
      if error.code == .cancelled { throw CancellationError() }
      throw WalletError.offline
    }
    guard reply.status == 200 else {
      throw WalletError.refusal(status: reply.status, code: Self.refusalCode(reply))
    }
    return reply
  }

  static func json<Answer: Decodable>(_ reply: HTTPReply) throws -> Answer {
    try decode(reply, decoder)
  }

  /// Every field as it is written, for a comparison.
  static func exact(_ reply: HTTPReply) throws -> JSONValue { try decode(reply, JSONDecoder()) }

  private static func decode<Answer: Decodable>(_ reply: HTTPReply, _ decoder: JSONDecoder) throws
    -> Answer
  {
    guard reply.contentType.lowercased().contains("json"),
      let answer = try? decoder.decode(Answer.self, from: reply.body)
    else { throw WalletError.unreadableAnswer }
    return answer
  }

  private static let decoder: JSONDecoder = {
    let decoder = JSONDecoder()
    decoder.keyDecodingStrategy = .convertFromSnakeCase
    return decoder
  }()

  /// Torii puts a stable code beside its message. Only the code decides anything.
  private static func refusalCode(_ reply: HTTPReply) -> String? {
    struct Refusal: Decodable { let code: String }
    return try? decoder.decode(Refusal.self, from: reply.body).code
  }

  /// Follows the cursor to the end, and refuses an answer that goes in circles.
  func readAll<Item>(
    _ load: (String?) async throws -> (items: [Item], next: String?)
  ) async throws -> [Item] {
    var items: [Item] = []
    var cursors = Set<String>()
    var cursor: String?
    for _ in 0..<Self.maximumPages {
      try Task.checkCancellation()
      let page = try await load(cursor)
      items += page.items
      guard let next = page.next else { return items }
      guard cursors.insert(next).inserted else { throw WalletError.unreadableAnswer }
      cursor = next
    }
    throw WalletError.unreadableAnswer
  }
}

// MARK: Wire values

/// An unsigned number that civic answers write as decimal text.
struct NumberText: Decodable {
  let value: UInt64

  init(from decoder: any Decoder) throws {
    let container = try decoder.singleValueContainer()
    let text = try container.decode(String.self)
    guard let value = UInt64(text), String(value) == text else {
      throw DecodingError.dataCorruptedError(in: container, debugDescription: "Not a plain number")
    }
    self.value = value
  }
}

/// One variant of a ledger enum, such as `{"type": "Active"}`, whatever its tag is called.
struct Tagged<Tag: TagName>: Decodable {
  let name: String

  init(from decoder: any Decoder) throws {
    let container = try decoder.container(keyedBy: AnyKey.self)
    name = try container.decode(String.self, forKey: AnyKey(stringValue: Tag.key))
  }
}

protocol TagName { static var key: String { get } }
enum TypeTag: TagName { static let key = "type" }
enum StatusTag: TagName { static let key = "status" }
enum NetworkTag: TagName { static let key = "network" }

struct AnyKey: CodingKey {
  let stringValue: String
  var intValue: Int? { nil }
  init(stringValue: String) { self.stringValue = stringValue }
  init?(intValue: Int) { nil }
}

func require<Value>(_ value: Value?) throws -> Value {
  guard let value else { throw WalletError.unreadableAnswer }
  return value
}

func require(_ condition: Bool) throws {
  if !condition { throw WalletError.unreadableAnswer }
}
