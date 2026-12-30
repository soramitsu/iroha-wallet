import Foundation
import WalletCore

@testable import WalletTorii

let network = NetworkIdentity(
  networkID: HashLiteral.literal(hex: String(repeating: "ab", count: 32))!, prefix: 369
)

extension JSONValue {
  /// Always the same bytes for the same content.
  var bytes: Data {
    let encoder = JSONEncoder()
    encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
    return (try? encoder.encode(self)) ?? Data()
  }

  /// The same with one value changed, for a server or a codec that lies.
  func with(_ path: String..., as value: JSONValue?) -> JSONValue { with(path[...], as: value) }

  private func with(_ path: ArraySlice<String>, as value: JSONValue?) -> JSONValue {
    guard let name = path.first else { return value ?? .null }
    var fields = object ?? [:]
    fields[name] =
      path.count == 1 ? value : (fields[name] ?? [:]).with(path.dropFirst(), as: value)
    return .object(fields)
  }
}

/// Keeps the JSON as it is where the real codec writes Norito.
struct PlainCodec: InstructionCodec {
  /// Changes an answer before the wallet reads it.
  var alter: @Sendable (_ operation: String, _ answer: JSONValue) -> JSONValue = { $1 }

  func answer(_ request: Data) throws -> Data {
    let request = try JSONDecoder().decode(JSONValue.self, from: request)
    let operation = try require(request["op"]?.string)
    try require((request["network_prefix"] == 369) == (operation != "soracloud_join_provenance"))
    return alter(operation, try answer(operation, request)).bytes
  }

  private func answer(_ operation: String, _ request: JSONValue) throws -> JSONValue {
    func hex(_ name: String) throws -> JSONValue {
      .string(try require(request[name]).bytes.hexText)
    }
    func json(_ name: String) throws -> JSONValue {
      let bytes = try require(request[name]?.string.flatMap(Data.init(hexText:)))
      return try JSONDecoder().decode(JSONValue.self, from: bytes)
    }
    switch operation {
    case "decode_instruction": return ["instruction": try json("frame_hex")]
    case "encode_payload":
      let payload = try require(request["payload"])
        .with("instructions", as: request["instructions"])
      return transaction(payload)
    case "decode_payload": return transaction(try json("payload_hex"))
    case "staking_request": return ["frame_hex": try hex("request")]
    case "staking_preparation": return ["preparation": try json("frame_hex")]
    case "soracloud_join_provenance": return ["payload_hex": try hex("payload")]
    case "inspect_subscription_trigger": return ["trigger": try json("action")]
    default: return ["error": "unknown operation"]
    }
  }

  private func transaction(_ payload: JSONValue) -> JSONValue {
    let bytes = payload.bytes
    return [
      "payload": payload, "instructions": payload["instructions"] ?? [],
      "payload_hex": .string(bytes.hexText),
      "signing_hash_hex": .string(Blake2b.marked(bytes).hexText),
    ]
  }
}

extension FakeServer {
  func planner(
    _ codec: PlainCodec = PlainCodec(), as accountID: String = account, at time: UInt64 = 0
  ) -> ActionPlanner {
    ActionPlanner(
      reader: reader, codec: codec, accountID: accountID, network: network,
      signer: { ("ed0120AA", $0.prefix(2)) }, random: { Data(repeating: 7, count: $0) },
      now: { Date(milliseconds: time) }
    )
  }
}
