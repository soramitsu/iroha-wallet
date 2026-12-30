import Foundation
import WalletCore
import os

/// Answers every request of a session itself, so that no test reaches a network.
final class FakeTorii: URLProtocol, @unchecked Sendable {
  struct Request: Sendable {
    let method: String
    let path: String
    let headers: [String: String]
    let body: Data
  }

  struct Answer: Sendable {
    var status = 200
    var headers: [String: String] = [:]
    var body = Data()

    static func json(_ text: String, status: Int = 200) -> Answer {
      Answer(status: status, headers: ["Content-Type": "application/json"], body: Data(text.utf8))
    }

    /// The public proof of the made-up network, with these operations on its server.
    static func identity(_ path: String, operations: OperationGroup) -> Answer? {
      let genesis = Payer.genesis
      switch path {
      case "/v1/accounts/capabilities":
        return .json(
          #"{"schema_version":1,"network_id":"\#(genesis)","network_prefix":369,"allowed_signing":["ed25519"]}"#
        )
      case "/v1/explorer/blocks/1":
        return .json(#"{"height":1,"prev_block_hash":null,"hash":"\#(genesis)"}"#)
      case "/openapi.json":
        let paths = operations.required.map { operation in
          let parts = operation.replacing("{}", with: "{id}").split(separator: " ")
          return #""\#(parts[1])":{"\#(parts[0].lowercased())":{}}"#
        }
        return .json("{\"paths\":{\(paths.joined(separator: ","))}}")
      default: return nil
      }
    }
  }

  typealias Handler = @Sendable (Request) -> Answer

  /// Each session has its own handler, found by a header that the session adds.
  private static let handlers = OSAllocatedUnfairLock<[String: Handler]>(initialState: [:])
  private static let marker = "X-Test-Session"

  static func configuration(_ handler: @escaping Handler) -> URLSessionConfiguration {
    let id = UUID().uuidString
    handlers.withLock { $0[id] = handler }
    let configuration = URLSessionConfiguration.ephemeral
    configuration.protocolClasses = [FakeTorii.self]
    configuration.httpAdditionalHeaders = [marker: id]
    return configuration
  }

  override static func canInit(with request: URLRequest) -> Bool { true }
  override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }
  override func stopLoading() {}

  override func startLoading() {
    guard let url = request.url, let id = request.value(forHTTPHeaderField: Self.marker),
      let handler = Self.handlers.withLock({ $0[id] })
    else {
      client?.urlProtocol(self, didFailWithError: URLError(.badURL))
      return
    }
    let answer = handler(
      Request(
        method: request.httpMethod ?? "GET", path: url.path(percentEncoded: false),
        headers: request.allHTTPHeaderFields ?? [:], body: body()
      )
    )
    let response = HTTPURLResponse(
      url: url, statusCode: answer.status, httpVersion: "HTTP/1.1", headerFields: answer.headers
    )!
    client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
    client?.urlProtocol(self, didLoad: answer.body)
    client?.urlProtocolDidFinishLoading(self)
  }

  private func body() -> Data {
    guard let stream = request.httpBodyStream else { return request.httpBody ?? Data() }
    stream.open()
    defer { stream.close() }
    var body = Data()
    var buffer = [UInt8](repeating: 0, count: 4096)
    while case let count = stream.read(&buffer, maxLength: buffer.count), count > 0 {
      body.append(contentsOf: buffer[..<count])
    }
    return body
  }
}
