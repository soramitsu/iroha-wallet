import Foundation
import WalletCore

extension InstructionCodec {
  /// Reads a transaction that another app made. It is refused unless every instruction
  /// is understood and it is for this account on this network only.
  public func review(_ bytes: Data, accountID: String, network: NetworkIdentity) throws
    -> UnsignedTransaction
  {
    let transaction = try decodePayload(bytes, prefix: network.prefix)
    guard transaction.bytes == bytes, !transaction.instructions.isEmpty,
      transaction.payload["authority"] == .string(accountID),
      transaction.payload["domain"] == ["kind": "network", "value": .string(network.networkID)]
    else { throw ConnectRefusal.unreadableTransaction }
    return transaction
  }
}

extension UnsignedTransaction {
  /// Everything in it, for the person to read. The instructions are listed apart.
  public var request: ConnectRequest.Transaction {
    var fields = payload.object ?? [:]
    fields["instructions"] = nil
    return .init(
      hash: signingHash.hexText, size: bytes.count, payload: .object(fields),
      instructions: instructions
    )
  }
}
