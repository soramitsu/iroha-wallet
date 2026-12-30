import Foundation
import WalletCore

/// A transaction that holds one plan. Its fee is still nothing.
public struct TransactionDraft: ActionDraft {
  public let plan: ActionPlan
  public let unsigned: UnsignedTransaction

  public var action: WalletAction { plan.action }
  public var createdID: String? { plan.createdID }
  public var lastBlock: UInt64? { plan.lastBlock }
}

/// Builds the bytes that the wallet's key signs, and proves that they hold the plan.
public struct TransactionBuilder: Sendable {
  /// Long enough to outlast a review, short enough to end soon after it.
  static let lifetime: UInt64 = 300_000

  private let codec: any InstructionCodec
  private let accountID: String
  private let network: NetworkIdentity

  public init(codec: any InstructionCodec, accountID: String, network: NetworkIdentity) {
    self.codec = codec
    self.accountID = accountID
    self.network = network
  }

  public func draft(_ plan: ActionPlan, at date: Date) throws -> TransactionDraft {
    let content: JSONValue = [
      "domain": ["kind": "network", "value": .string(network.networkID)],
      "authority": .string(accountID),
      "creation_time_ms": .number(date.milliseconds),
      "time_to_live_ms": .number(Self.lifetime), "nonce": .null,
      "fee_payment": [
        "payer": "authority", "value": ["charge_limits": [], "gas_limit": .null],
      ],
      "metadata": .object(plan.metadata), "attachments": .null,
    ]
    return TransactionDraft(plan: plan, unsigned: try build(content, plan))
  }

  /// The same transaction with the fee that the person agreed to.
  public func finished(_ draft: TransactionDraft, fee: JSONValue) throws -> UnsignedTransaction {
    var content = try require(draft.unsigned.payload.object)
    content["instructions"] = nil
    content["fee_payment"] = fee
    let finished = try build(.object(content), draft.plan)
    // The bytes are read back once more. They are what the signature covers.
    guard try codec.decodePayload(finished.bytes, prefix: network.prefix) == finished else {
      throw WalletError.contextChanged
    }
    return finished
  }

  private func build(_ content: JSONValue, _ plan: ActionPlan) throws -> UnsignedTransaction {
    let built = try codec.encodePayload(content, plan.instructions, prefix: network.prefix)
    var answer = built.payload.object
    guard answer?.removeValue(forKey: "instructions") != nil, answer == content.object,
      built.instructions == plan.instructions
    else { throw WalletError.contextChanged }
    return built
  }
}
