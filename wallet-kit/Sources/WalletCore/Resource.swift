import Foundation
import Observation

extension WalletError {
  public init(_ error: any Error) {
    switch error {
    case let error as WalletError: self = error
    case let error as URLError: self = error.isRefusedHandshake ? .notSecured : .offline
    default: self = .unreadableAnswer
    }
  }
}

extension URLError {
  /// No agreement on the encryption, or a certificate that does not prove the server.
  /// A connection that breaks later is an ordinary loss of connection.
  var isRefusedHandshake: Bool {
    switch code {
    case .secureConnectionFailed, .serverCertificateUntrusted, .serverCertificateHasBadDate,
      .serverCertificateNotYetValid, .serverCertificateHasUnknownRoot:
      true
    default: false
    }
  }
}

/// One value that a screen reads. A newer read always wins over an older one,
/// and the last good value stays in view while the next one loads.
@MainActor @Observable
public final class Resource<Value: Sendable> {
  public private(set) var value: Value?
  public private(set) var error: WalletError?
  public private(set) var isLoading = false
  @ObservationIgnored private var generation = 0

  public init() {}

  public func load(_ read: () async throws -> Value) async {
    generation += 1
    let current = generation
    isLoading = true
    let result: Result<Value, WalletError>
    do { result = .success(try await read()) } catch { result = .failure(WalletError(error)) }
    guard current == generation else { return }
    isLoading = false
    switch result {
    case .success(let value):
      self.value = value
      error = nil
    case .failure(let error):
      self.error = Task.isCancelled ? self.error : error
    }
  }

  public func reset() {
    generation += 1
    value = nil
    error = nil
    isLoading = false
  }

  func update(_ change: (inout Value) -> Void) {
    if var value {
      change(&value)
      self.value = value
    }
  }
}
