import CryptoKit
import Foundation
import IrohaSwift
import WalletCore
import WalletTorii

/// Gives each request the key and the NetworkId it is signed with. The key is
/// read from the vault for that one use and is kept nowhere else.
struct LiveAccess: Sendable {
  let transport: URLSessionTransport
  private let vault: any WalletVault
  private let session: URLSession

  init(vault: any WalletVault, configuration: URLSessionConfiguration) {
    configuration.httpShouldSetCookies = false
    configuration.urlCache = nil
    self.vault = vault
    session = URLSession(configuration: configuration)
    transport = URLSessionTransport(configuration: configuration)
  }

  /// Without a proven identity there is nothing that a signature may bind to.
  func identity(_ context: WalletContext) throws -> NetworkIdentity {
    guard let identity = context.identity else { throw WalletError.writesBlocked(.unverified) }
    return identity
  }

  func networkID(_ context: WalletContext) throws -> NetworkId {
    guard let networkID = try? NetworkId(literal: identity(context).networkID) else {
      throw WalletError.writesBlocked(.unverified)
    }
    return networkID
  }

  private func key(_ context: WalletContext) throws -> Data {
    try vault.signingKey(of: context.wallet.id)
  }

  /// Signs one hash or one set of terms that the person agreed to.
  func sign(_ message: Data, _ context: WalletContext) throws -> Data {
    try Curve25519.Signing.PrivateKey(rawRepresentation: key(context)).signature(for: message)
  }

  /// The public half of the wallet's own key for messages.
  func messageKey(_ context: WalletContext) throws -> Data {
    try OffchainSigning.key(from: key(context)).publicKey.rawRepresentation
  }

  /// Signs a message that the person agreed to. The account's own key never does this.
  func signMessage(_ message: Data, _ context: WalletContext) throws -> Data {
    try OffchainSigning.key(from: key(context)).signature(for: message)
  }

  func reader(_ context: WalletContext) throws -> ToriiReader {
    let networkID = try networkID(context)
    return ToriiReader(server: context.connection.server, transport: transport) { request in
      guard let method = request.httpMethod, let url = request.url else {
        throw WalletError.unreadableAnswer
      }
      return try ToriiCanonicalRequest.buildHeaders(
        method: method, url: url, body: request.httpBody, accountId: context.accountID,
        privateKey: key(context), networkId: networkID
      )
    }
  }

  /// Runs one call of the SDK's own client and says its errors the wallet's way.
  func calling<Answer>(
    _ context: WalletContext,
    _ call: (ToriiClient, ToriiCanonicalRequestAuth) async throws -> Answer
  ) async throws -> Answer {
    let auth = try ToriiCanonicalRequestAuth(accountId: context.accountID, privateKey: key(context))
    let client = try ToriiClient(
      baseURL: context.connection.server, session: session,
      localSigningContext: ToriiLocalSigningContext(networkId: networkID(context)),
      canonicalRequestAuth: auth
    )
    do {
      return try await call(client, auth)
    } catch {
      throw Self.walletError(error)
    }
  }

  static func walletError(_ error: any Error) -> any Error {
    switch error {
    case is WalletError, is CancellationError: error
    case let error as URLError where error.code == .cancelled: CancellationError()
    case is URLError: WalletError.offline
    case FeeQuoteValidationError.insufficientCapacity: WalletError.insufficientFunds
    case ToriiClientError.transport(let cause): walletError(cause)
    case ToriiClientError.api(let refusal):
      WalletError.refusal(status: refusal.status, code: refusal.code)
    default: WalletError.unreadableAnswer
    }
  }
}
