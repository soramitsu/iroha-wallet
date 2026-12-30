import Foundation
import WalletCore

/// One instruction as a transaction carries it.
public struct InstructionFrame: Hashable, Sendable {
  public let wireID: String
  public let bytes: Data

  public init(wireID: String, bytes: Data) {
    self.wireID = wireID
    self.bytes = bytes
  }
}

/// A transaction before anyone signs it.
public struct UnsignedTransaction: Hashable, Sendable {
  /// Every field as the ledger names it. Its instructions are not readable here.
  public let payload: JSONValue
  public let instructions: [JSONValue]
  public let bytes: Data
  /// The one thing that the wallet's key signs.
  public let signingHash: Data

  /// The hash is worked out here again, so no codec can have another content signed.
  public init(payload: JSONValue, instructions: [JSONValue], bytes: Data, signingHash: Data) throws {
    guard Blake2b.marked(bytes) == signingHash else {
      throw InstructionCodecError(reason: "The signing hash is not the one of the payload")
    }
    self.payload = payload
    self.instructions = instructions
    self.bytes = bytes
    self.signingHash = signingHash
  }
}

/// Turns the ledger's JSON into the bytes a transaction signs, and back. The live
/// one is Iroha's own code; it takes one JSON request and gives one JSON answer.
public protocol InstructionCodec: Sendable {
  func answer(_ request: Data) throws -> Data
}

/// The codec does not know this instruction or these bytes, so nothing is signed.
public struct InstructionCodecError: Error, Equatable {
  public let reason: String
  public init(reason: String) { self.reason = reason }
}

extension InstructionCodec {
  public func encode(_ instruction: JSONValue, prefix: UInt16) throws -> InstructionFrame {
    let answer = try ask("encode_instruction", ["instruction": instruction], prefix)
    return InstructionFrame(
      wireID: try text(answer, "wire_id"), bytes: try bytes(answer, "frame_hex")
    )
  }

  public func decode(_ frame: InstructionFrame, prefix: UInt16) throws -> JSONValue {
    let answer = try ask(
      "decode_instruction",
      ["wire_id": .string(frame.wireID), "frame_hex": .string(frame.bytes.hexText)], prefix
    )
    return try field(answer, "instruction")
  }

  /// `payload` has the ledger's own field names, without the instructions.
  public func encodePayload(_ payload: JSONValue, _ instructions: [JSONValue], prefix: UInt16) throws
    -> UnsignedTransaction
  {
    try transaction(
      ask("encode_payload", ["payload": payload, "instructions": .array(instructions)], prefix)
    )
  }

  /// It fails if any instruction is not understood.
  public func decodePayload(_ bytes: Data, prefix: UInt16) throws -> UnsignedTransaction {
    try transaction(ask("decode_payload", ["payload_hex": .string(bytes.hexText)], prefix))
  }

  public func stakingRequest(_ request: JSONValue, prefix: UInt16) throws -> Data {
    try bytes(ask("staking_request", ["request": request], prefix), "frame_hex")
  }

  public func stakingPreparation(_ frame: Data, prefix: UInt16) throws -> JSONValue {
    try field(
      ask("staking_preparation", ["frame_hex": .string(frame.hexText)], prefix), "preparation"
    )
  }

  /// The exact terms that a new member of a shared lease signs.
  public func leaseTerms(_ payload: JSONValue) throws -> Data {
    try bytes(ask("soracloud_join_provenance", ["payload": payload]), "payload_hex")
  }

  /// What a subscription's trigger does. It fails for any program but the known ones.
  public func inspectTrigger(_ action: String, prefix: UInt16) throws -> JSONValue {
    try field(
      ask("inspect_subscription_trigger", ["action": .string(action)], prefix), "trigger"
    )
  }

  // MARK: Steps

  /// `prefix` says which network's form account IDs have.
  private func ask(_ operation: String, _ fields: [String: JSONValue], _ prefix: UInt16? = nil)
    throws -> JSONValue
  {
    var request = fields
    request["op"] = .string(operation)
    request["network_prefix"] = prefix.map { .number(UInt64($0)) }
    let answer = try JSONDecoder().decode(
      JSONValue.self, from: answer(JSONEncoder().encode(JSONValue.object(request)))
    )
    if let reason = answer["error"] {
      throw InstructionCodecError(reason: reason.string ?? "Unknown")
    }
    return answer
  }

  private func transaction(_ answer: JSONValue) throws -> UnsignedTransaction {
    guard let instructions = answer["instructions"]?.array else {
      throw InstructionCodecError(reason: "No instructions")
    }
    return try UnsignedTransaction(
      payload: try field(answer, "payload"), instructions: instructions,
      bytes: try bytes(answer, "payload_hex"), signingHash: try bytes(answer, "signing_hash_hex")
    )
  }

  private func field(_ answer: JSONValue, _ name: String) throws -> JSONValue {
    guard let value = answer[name] else { throw InstructionCodecError(reason: "No \(name)") }
    return value
  }

  private func text(_ answer: JSONValue, _ name: String) throws -> String {
    guard let text = answer[name]?.string else { throw InstructionCodecError(reason: "No \(name)") }
    return text
  }

  private func bytes(_ answer: JSONValue, _ name: String) throws -> Data {
    guard let bytes = Data(hexText: try text(answer, name)) else {
      throw InstructionCodecError(reason: "\(name) is not hex")
    }
    return bytes
  }
}
