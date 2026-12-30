import Foundation
import WalletCore

/// Joining a shared lease. The wallet signs the terms, the server turns them into one
/// instruction, and the wallet signs that only if it holds those very terms.
extension ActionPlanner {
  private struct Draft: Decodable {
    struct Instruction: Decodable {
      let wireId: String
      let payloadHex: String
    }
    let ok: Bool
    let authority: String
    let signedBy: String
    let txInstructions: [Instruction]
  }

  func leasePlan(_ query: LeaseQuery, _ baseFee: AssetAmount) async throws -> ActionPlan {
    try require(query.isComplete && query.hasNames && !baseFee.amount.isZero)
    let storage = JSONValue.string(query.storage.rawValue.capitalized)
    let tagged: JSONValue = ["type": storage, "value": .null]
    var terms: [String: JSONValue] = [
      "repo_id": .string(query.repository), "revision": .string(query.revision),
      "service_name": .string(query.serviceName),
      "apartment_name": query.apartmentName.isEmpty ? .null : .string(query.apartmentName),
      "storage_class": storage, "lease_term_ms": .number(query.termMilliseconds),
      "lease_asset_definition_id": .string(baseFee.assetID),
      "base_fee": .string(baseFee.amount.literal),
    ]
    let (publicKey, signature) = try signer(codec.leaseTerms(.object(terms)))
    terms["storage_class"] = tagged
    let provenance: JSONValue = [
      "signer": .string(publicKey), "signature": .string(signature.hexText.uppercased()),
    ]
    let body = try JSONEncoder().encode(
      ["payload": .object(terms), "provenance": provenance] as JSONValue
    )
    let draft: Draft = try ToriiReader.json(
      await reader.ask(["v1", "soracloud", "hf", "lease", "join"], body, as: "application/json")
    )
    try require(draft.ok && draft.authority == accountID && draft.signedBy == publicKey)
    try require(draft.txInstructions.count == 1)
    let instruction = try codec.decode(
      InstructionFrame(
        wireID: draft.txInstructions[0].wireId,
        bytes: require(Data(hexText: draft.txInstructions[0].payloadHex))
      ),
      prefix: network.prefix
    )
    terms["resolved_revision"] = terms.removeValue(forKey: "revision")
    terms["provenance"] = provenance
    try require(instruction == ["JoinSoracloudHfSharedLease": .object(terms)])
    return ActionPlan(action: .joinLease(query, baseFee: baseFee), instructions: [instruction])
  }
}
