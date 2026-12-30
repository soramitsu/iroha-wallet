import Foundation
import WalletCore

/// Calls are public rooms, so a guest signs the join with nothing but the invite.
extension ActionPlanner {
  func kaigiPlan(_ action: WalletAction) throws -> ActionPlan {
    switch action {
    case .createCall(let room):
      let call: JSONValue = [
        "id": try callID(room.callID), "host": owner, "title": JSONValue(room.title),
        "description": .null, "max_participants": .null, "gas_rate_per_minute": 0,
        "metadata": room.metadata, "scheduled_start_ms": .number(room.startsAt),
        "billing_account": .null, "privacy_mode": ["mode": "Transparent", "state": .null],
        "room_policy": ["policy": "Public", "state": .null], "relay_manifest": .null,
      ]
      return plan(action, "CreateKaigi", ["call": call])
    case .joinCall(let answer):
      return plan(
        action, "JoinKaigi",
        ["call_id": try callID(answer.meeting.invite.callID), "participant": owner],
        metadata: ["kaigi_signal": answer.signal]
      )
    case .endCall(let id):
      let time = now().milliseconds
      return plan(
        action, "EndKaigi", ["call_id": try callID(id), "ended_at_ms": .number(time)]
      )
    default: throw WalletError.notInThisApp
    }
  }

  private func plan(
    _ action: WalletAction, _ name: String, _ fields: [String: JSONValue],
    metadata: [String: JSONValue] = [:]
  ) -> ActionPlan {
    // Only private calls carry these, and the ledger offers none yet.
    let proofs: [String: JSONValue] = [
      "commitment": .null, "nullifier": .null, "roster_root": .null, "proof": .null,
    ]
    return ActionPlan(
      action: action,
      instructions: [["Kaigi": [name: .object(fields.merging(proofs) { own, _ in own })]]],
      metadata: metadata
    )
  }

  private func callID(_ text: String) throws -> JSONValue {
    let parts = text.split(separator: ":").map(String.init)
    try require(parts.count == 2)
    return ["domain_id": .string(parts[0]), "call_name": .string(parts[1])]
  }

  func isJoinable(_ meeting: KaigiMeeting) async throws -> Bool {
    let call = try await reader.kaigiCall(meeting.invite.callID)
    return call.status == .active && call.expiresAt > now() && call.hostID == meeting.hostID
  }

  func isOwnCall(_ id: String) async throws -> Bool {
    let call = try await reader.kaigiCall(id)
    return call.status == .active && call.hostID == accountID
  }
}
