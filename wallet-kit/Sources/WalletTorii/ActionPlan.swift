import Foundation
import WalletCore

/// The exact instructions that one action signs, and what the ledger decided for it.
public struct ActionPlan: Equatable, Sendable {
  /// The action as it will happen, such as with the exact reward.
  public var action: WalletAction
  public var instructions: [JSONValue]
  /// Belongs to the transaction, beside its instructions.
  public var metadata: [String: JSONValue] = [:]
  /// The code of what this creates, so that others can find it.
  public var createdID: String?
  /// The ledger refuses the plan after this block.
  public var lastBlock: UInt64?
}

/// Turns an action into instructions. It asks the ledger again what this account may
/// do now, because another device can act after a page is shown.
public struct ActionPlanner: Sendable {
  /// Signs with the wallet's key, for the few plans that need more than a transaction.
  public typealias Signer = @Sendable (Data) throws -> (publicKey: String, signature: Data)

  let reader: ToriiReader
  let codec: any InstructionCodec
  let accountID: String
  let network: NetworkIdentity
  let signer: Signer
  let random: @Sendable (Int) -> Data
  let now: @Sendable () -> Date

  public init(
    reader: ToriiReader, codec: any InstructionCodec, accountID: String, network: NetworkIdentity,
    signer: @escaping Signer, random: @escaping @Sendable (Int) -> Data = Data.random,
    now: @escaping @Sendable () -> Date = { .now }
  ) {
    self.reader = reader
    self.codec = codec
    self.accountID = accountID
    self.network = network
    self.signer = signer
    self.random = random
    self.now = now
  }

  public func plan(_ action: WalletAction) async throws -> ActionPlan {
    switch action {
    case .transfer(let transfer): plan(transfer)
    case .stake, .claimRewards, .finalizeUnbond: try await stakingPlan(action)
    case .subscribe, .changeSubscription: try await subscriptionPlan(action)
    case .joinLease(let query, let baseFee): try await leasePlan(query, baseFee)
    case .createCall, .joinCall, .endCall: try kaigiPlan(action)
    default: try civicPlan(action)
    }
  }

  /// Throws unless the ledger still offers this action, with the values shown.
  public func checkOffer(_ action: WalletAction) async throws {
    guard try await isOffered(action) else { throw WalletError.contextChanged }
  }

  private func plan(_ transfer: WalletAction.Transfer) -> ActionPlan {
    ActionPlan(
      action: .transfer(transfer),
      instructions: [
        [
          "Transfer": [
            "Asset": [
              "source": .string("\(transfer.assetID)#\(accountID)"),
              "object": .string(transfer.amount.literal),
              "destination": .string(transfer.recipient),
            ]
          ]
        ]
      ],
      metadata: transfer.memo.map { ["memo": .string($0)] } ?? [:]
    )
  }
}
