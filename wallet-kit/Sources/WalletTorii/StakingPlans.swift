import Foundation
import WalletCore

/// Stake moves by a plan that the server prepares from the ledger's present state.
/// The wallet signs the plan only after checking it against what it asked for.
extension ActionPlanner {
  /// A short window in blocks. The server bounds it again by the length of an epoch.
  private static let validBlocks: UInt64 = 10

  func stakingPlan(_ action: WalletAction) async throws -> ActionPlan {
    switch action {
    case .stake(let shown, let lane, let amount):
      try await stake(amount, on: shown, lane, action)
    case .claimRewards(let lane, _):
      try await claimRewards(lane)
    case .finalizeUnbond(let validatorID, let lane, let shown):
      try await withdraw(shown, from: validatorID, lane, action)
    default: throw WalletError.notInThisApp
    }
  }

  private func stake(
    _ amount: TokenAmount, on shown: Validator, _ lane: Int, _ action: WalletAction
  ) async throws -> ActionPlan {
    let now = try await reader.validators(in: lane).first { $0.id == shown.id }
    guard let now, let activation = now.activationHeight, now.accepts(stakeOf: accountID),
      now.peerID == shown.peerID, now.commissionBasisPoints == shown.commissionBasisPoints
    else { throw WalletError.contextChanged }

    let plan = try await prepare(
      lane, "Bond",
      ["validator": .string(now.id), "staker": owner, "amount": .string(amount.literal)]
    )
    try require(
      plan.precondition("Bond") == [
        "peer_id": .string(now.peerID), "activation_height": .number(activation),
      ]
    )
    try require(plan["source_asset"] == ownXOR && plan["amount"] == .string(amount.literal))
    // Someone else's stake is signed with the terms it was offered on.
    let commission = now.id == accountID ? nil : now.commissionBasisPoints
    return result(
      action, plan,
      "BondPublicLaneStake",
      [
        "lane_id": .number(UInt64(lane)), "validator": .string(now.id), "staker": owner,
        "amount": .string(amount.literal),
        "metadata": .object(
          commission.map { ["operator_commission_bps": .number(UInt64($0))] } ?? [:]
        ),
        "monetary_plan": plan.value,
      ]
    )
  }

  private func withdraw(
    _ shown: StakePosition.Unbond, from validatorID: String, _ lane: Int, _ action: WalletAction
  ) async throws -> ActionPlan {
    let now = try await reader.positions(of: accountID, in: lane)
      .first { $0.validatorID == validatorID }?.unbonds.first { $0.id == shown.id }
    guard let now, now == shown else { throw WalletError.contextChanged }
    let request = try require(HashLiteral.literal(hex: now.id))
    let plan = try await prepare(
      lane, "FinalizeUnbond",
      ["validator": .string(validatorID), "staker": owner, "request_id": .string(request)]
    )
    try require(plan.precondition("Unbond") != nil)
    try require(plan["destination_asset"] == ownXOR && plan["amount"] == .string(now.amount.literal))
    guard Date(milliseconds: plan.time) >= now.releasesAt, plan.nextBlock >= now.releasesAtBlock
    else { throw WalletError.notOffered }
    return result(
      action, plan,
      "FinalizePublicLaneUnbond",
      [
        "lane_id": .number(UInt64(lane)), "validator": .string(validatorID), "staker": owner,
        "request_id": .string(request), "monetary_plan": plan.value,
      ]
    )
  }

  /// The ledger pays out the whole claim, so its plan says how much that is.
  private func claimRewards(_ lane: Int) async throws -> ActionPlan {
    let plan = try await prepare(lane, "ClaimRewards", ["recipient": owner])
    let claim = try require(plan["fee_claim"])
    try require(claim["destination_asset"] == ownXOR)
    let amount = try require(claim["amount"]?.string.flatMap(TokenAmount.init(canonical:)))
    try require(!amount.isZero)
    return result(
      .claimRewards(lane: lane, amount: amount), plan,
      "ClaimPublicLaneRewards",
      ["lane_id": .number(UInt64(lane)), "account": owner, "claim_plan": plan.value]
    )
  }

  // MARK: Preparation

  private struct Preparation {
    let value: JSONValue
    let nextBlock: UInt64
    let time: UInt64
    let lastBlock: UInt64

    subscript(_ name: String) -> JSONValue? { value[name] }

    func precondition(_ operation: String) -> JSONValue? {
      let condition = value["precondition"]
      return condition?["operation"] == .string(operation) ? condition?["value"] : nil
    }
  }

  private var ownXOR: JSONValue { .string("\(AssetID.xor)#\(accountID)") }

  private func result(
    _ action: WalletAction, _ plan: Preparation, _ name: String, _ fields: JSONValue
  ) -> ActionPlan {
    ActionPlan(action: action, instructions: [[name: fields]], lastBlock: plan.lastBlock)
  }

  private func prepare(_ lane: Int, _ operation: String, _ intent: JSONValue) async throws
    -> Preparation
  {
    let request: JSONValue = [
      "lane_id": .number(UInt64(lane)), "valid_for_blocks": .number(Self.validBlocks),
      "operation": ["kind": .string(operation), "value": intent],
    ]
    let type = "application/x-norito"
    let reply = try await reader.ask(
      ["v1", "nexus", "staking", "prepare"],
      codec.stakingRequest(request, prefix: network.prefix), as: type, maximumBytes: 256 << 10
    )
    try require(reply.contentType.lowercased().trimmingCharacters(in: .whitespaces) == type)
    let answer = try codec.stakingPreparation(reply.body, prefix: network.prefix)

    let height = try require(answer["observed_height"]?.number)
    let plan = try require(answer["plan"]?["value"])
    let last = height.addingReportingOverflow(Self.validBlocks)
    try require(height > 0 && !last.overflow)
    try require(answer["request"] == request)
    try require(answer["network_id"] == .string(network.networkID))
    try require(answer["xor_asset_definition_id"] == .string(AssetID.xor))
    try require(answer["assumed_execution_height"] == .number(height + 1))
    try require(answer["plan"]?["kind"] == (operation == "ClaimRewards" ? "Claim" : "Monetary"))
    try require(plan["valid_until_height"] == .number(last.partialValue))
    try require(plan["network_scope"] == ["scope": "Network", "value": .string(network.networkID)])
    // Stake is only ever the network's own XOR, in balances of no dataspace.
    let movement = plan["fee_claim"] ?? plan
    for side in ["source_asset", "destination_asset"] {
      let parts = try require(movement[side]?.string).split(separator: "#")
      try require(parts.count == 2 && parts[0] == AssetID.xor)
    }
    return Preparation(
      value: plan, nextBlock: height + 1, time: try require(answer["observed_ledger_time_ms"]?.number),
      lastBlock: last.partialValue
    )
  }
}
