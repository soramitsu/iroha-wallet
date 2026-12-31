import Foundation

public struct HTTPReply: Sendable {
  public let status: Int
  public let contentType: String
  public let body: Data

  public init(status: Int, contentType: String = "application/json", body: Data) {
    self.status = status
    self.contentType = contentType
    self.body = body
  }
}

public protocol EndpointTransport: Sendable {
  /// Sends one request, follows no redirect and stops at `maximumBytes`.
  func send(_ request: URLRequest, maximumBytes: Int) async throws -> HTTPReply
}

extension EndpointTransport {
  func get(_ url: URL, maximumBytes: Int, timeout: TimeInterval) async throws -> HTTPReply {
    var request = URLRequest(url: url, timeoutInterval: timeout)
    request.setValue("application/json", forHTTPHeaderField: "Accept")
    return try await send(request, maximumBytes: maximumBytes)
  }
}

/// Checks which network a server really belongs to, as the desktop wallet does:
/// its account capabilities and its first block must name the same NetworkId.
public struct EndpointInspector: Sendable {
  private let transport: any EndpointTransport

  public init(transport: any EndpointTransport = URLSessionTransport()) {
    self.transport = transport
  }

  public func inspect(
    _ connection: WalletConnection, expected: NetworkIdentity?, readsOperations: Bool = true
  ) async -> EndpointReport {
    async let capabilities = read("v1/accounts/capabilities", of: connection, limit: 4096)
    async let genesis = read("v1/explorer/blocks/1", of: connection, limit: 1 << 20)
    // The document is several megabytes on TAIRA.
    async let document =
      readsOperations
      ? read("openapi.json", of: connection, limit: 32 << 20, timeout: 45) : .failed(.offline)

    let answers = await [capabilities, genesis, document]
    return EndpointReport(
      connection: connection, contact: Self.contact(answers),
      expected: expected, observed: answers[0].json.flatMap(Self.identity),
      genesisNetworkID: answers[1].json.flatMap(Self.genesisHash),
      operations: answers[2].json.flatMap(Self.operations)
    )
  }

  // MARK: Reading

  private enum Probe: @unchecked Sendable {
    case failed(WalletError)
    case refused
    case answered(Any)

    var failure: WalletError? { if case .failed(let error) = self { error } else { nil } }
    var json: Any? { if case .answered(let value) = self { value } else { nil } }
  }

  private static func contact(_ answers: [Probe]) -> EndpointReport.Contact {
    if answers.contains(where: { $0.failure == nil }) { return .answered }
    return answers.contains { $0.failure == .notSecured } ? .notSecured : .silent
  }

  private func read(
    _ path: String, of connection: WalletConnection, limit: Int, timeout: TimeInterval = 15
  ) async -> Probe {
    let url = connection.server.appending(path: path)
    let reply: HTTPReply
    do {
      reply = try await transport.get(url, maximumBytes: limit, timeout: timeout)
    } catch {
      return .failed(WalletError(error))
    }
    guard reply.status == 200, reply.contentType.lowercased().contains("json"),
      let value = try? JSONSerialization.jsonObject(with: reply.body)
    else { return .refused }
    return .answered(value)
  }

  private static func identity(_ value: Any) -> NetworkIdentity? {
    guard let record = value as? [String: Any], record["schema_version"] as? Int == 1,
      let networkID = record["network_id"] as? String, HashLiteral.hex(networkID) != nil,
      let number = record["network_prefix"] as? Int, let prefix = UInt16(exactly: number),
      let algorithms = record["allowed_signing"] as? [String], !algorithms.isEmpty,
      Set(algorithms).count == algorithms.count
    else { return nil }
    return NetworkIdentity(networkID: networkID, prefix: prefix)
  }

  private static func genesisHash(_ value: Any) -> String? {
    guard let record = value as? [String: Any], record["height"] as? Int == 1,
      record["prev_block_hash"] is NSNull, let hash = record["hash"] as? String,
      HashLiteral.hex(hash) != nil
    else { return nil }
    return hash
  }

  private static func operations(_ value: Any) -> Set<String>? {
    guard let paths = (value as? [String: Any])?["paths"] as? [String: Any] else { return nil }
    var result = Set<String>()
    for (path, item) in paths {
      guard let item = item as? [String: Any] else { continue }
      for method in ["get", "post", "put", "patch", "delete"] where item[method] is [String: Any] {
        result.insert(OperationGroup.normalize("\(method.uppercased()) \(path)"))
      }
    }
    return result
  }
}

/// Requests with no cookies, cache or redirects.
public final class URLSessionTransport: EndpointTransport {
  private let session: URLSession

  public init(configuration: URLSessionConfiguration = .ephemeral) {
    configuration.httpShouldSetCookies = false
    configuration.urlCache = nil
    configuration.waitsForConnectivity = false
    session = URLSession(configuration: configuration)
  }

  public func send(_ request: URLRequest, maximumBytes: Int) async throws -> HTTPReply {
    let task = session.dataTask(with: request)
    let load = BoundedLoad(maximumBytes: maximumBytes)
    task.delegate = load
    return try await withTaskCancellationHandler {
      try await withCheckedThrowingContinuation { continuation in
        load.continuation = continuation
        task.resume()
      }
    } onCancel: {
      task.cancel()
    }
  }
}

/// Collects one answer and stops it at a size. The session calls its delegates
/// one at a time, and only after `resume()`, so the state here needs no lock.
private final class BoundedLoad: NSObject, URLSessionDataDelegate, @unchecked Sendable {
  var continuation: CheckedContinuation<HTTPReply, any Error>?
  private let maximumBytes: Int
  private var body = Data()
  private var isTooLarge = false

  init(maximumBytes: Int) { self.maximumBytes = maximumBytes }

  func urlSession(
    _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
  ) { completionHandler(nil) }

  func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
    body.append(data)
    if body.count > maximumBytes {
      isTooLarge = true
      dataTask.cancel()
    }
  }

  func urlSession(
    _ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?
  ) {
    defer { continuation = nil }
    if isTooLarge {
      continuation?.resume(throwing: WalletError.unreadableAnswer)
    } else if let error {
      continuation?.resume(throwing: error)
    } else if let response = task.response as? HTTPURLResponse {
      continuation?.resume(
        returning: HTTPReply(
          status: response.statusCode,
          contentType: response.value(forHTTPHeaderField: "Content-Type") ?? "", body: body
        )
      )
    } else {
      continuation?.resume(throwing: WalletError.unreadableAnswer)
    }
  }
}
