import Foundation
import IrohaSwift
import WalletCore
import WalletTorii

/// Builds, quotes, signs and sends one transaction. The order of these steps
/// and what may happen between them is decided by `ReviewBoundary`.
struct LiveDriver: ReviewDriver {
  let access: LiveAccess
  let inspector: EndpointInspector
  let codec: any InstructionCodec

  func verify(_ action: WalletAction, _ context: WalletContext) async throws {
    let report = await inspector.inspect(context.connection, expected: context.identity)
    guard report.access == .readWrite else { throw WalletError.writesBlocked(report.status) }
    guard report.supports(action.kind.operations) else { throw WalletError.notOffered }
    // Another device may have acted since the page was read.
    try await planner(context).checkOffer(action)
  }

  func draft(_ action: WalletAction, _ context: WalletContext, at date: Date) async throws
    -> TransactionDraft
  {
    try await builder(context).draft(planner(context).plan(action), at: date)
  }

  func quote(_ draft: TransactionDraft, _ context: WalletContext) async throws -> FeeQuote {
    let payload = try JSONDecoder().decode(
      [String: ToriiJSONValue].self, from: JSONEncoder().encode(draft.unsigned.payload)
    )
    let publicKey = context.wallet.publicKey
    let quote = try await access.calling(context) { client, auth in
      try await client.quoteAndApplyFees(
        unsignedPayload: payload,
        authorityWitness: .single(algorithm: .ed25519, publicKey: publicKey), canonicalAuth: auth
      ).quote
    }
    guard case .authority = quote.intent else { throw WalletError.unreadableAnswer }
    return FeeQuote(
      terms: try quote.intent.canonicalJSONData(),
      fees: try quote.components.map { component in
        guard let maximum = TokenAmount(canonical: component.maxAmount) else {
          throw WalletError.unreadableAnswer
        }
        return ActionReview.Fee(
          kind: component.kind == .nexus ? .network : .execution,
          maximum: AssetAmount(component.assetDefinitionId, maximum)
        )
      },
      nextBlock: quote.observation.nextBlockHeight
    )
  }

  func sign(_ draft: TransactionDraft, _ quote: FeeQuote, _ context: WalletContext) throws
    -> (signed: SignedTransactionEnvelope, hash: String)
  {
    let fee = try JSONDecoder().decode(JSONValue.self, from: quote.terms)
    let transaction = try builder(context).finished(draft, fee: fee)
    // Iroha's codec and its SDK must agree on what is signed.
    guard
      transaction.signingHash == InstructionTransactionV1.signingMessage(payload: transaction.bytes)
    else { throw WalletError.contextChanged }
    let signature = try access.sign(transaction.signingHash, context)
    let signed = try InstructionTransactionV1.envelope(
      payload: transaction.bytes, signature: signature, ed25519PublicKey: context.wallet.publicKey
    )
    return (signed, signed.hashHex)
  }

  func submit(_ signed: SignedTransactionEnvelope, _ context: WalletContext) async throws {
    _ = try await access.calling(context) { client, _ in
      try await client.submitTransaction(data: signed.norito)
    }
  }

  func outcome(of hash: String, _ context: WalletContext) async throws -> ActionOutcome {
    try await access.reader(context).outcome(of: hash)
  }

  private func planner(_ context: WalletContext) throws -> ActionPlanner {
    let publicKey = "ed0120" + context.wallet.publicKey.hexText.uppercased()
    return ActionPlanner(
      reader: try access.reader(context), codec: codec, accountID: context.accountID,
      network: try access.identity(context),
      signer: { (publicKey, try access.sign($0, context)) }
    )
  }

  private func builder(_ context: WalletContext) throws -> TransactionBuilder {
    TransactionBuilder(
      codec: codec, accountID: context.accountID, network: try access.identity(context)
    )
  }
}
