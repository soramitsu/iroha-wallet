import Foundation
import WalletCore

/// The server drafts a subscription's instructions. The wallet works out what they
/// must be and refuses the draft for any difference.
extension ActionPlanner {
  /// The live rows, exactly as the server wrote them.
  private struct Live {
    let plan: JSONValue?
    let state: JSONValue?
  }

  /// Seconds that the server's clock may differ from this device's.
  private static let clockSkew: UInt64 = 30_000

  func subscriptionPlan(_ action: WalletAction) async throws -> ActionPlan {
    switch action {
    case .subscribe(let plan): try await subscribe(to: plan, action)
    case .changeSubscription(let subscription, let change):
      try await update(subscription, change, action)
    default: throw WalletError.notInThisApp
    }
  }

  private func subscribe(to shown: SubscriptionPlan, _ action: WalletAction) async throws
    -> ActionPlan
  {
    let plan = try require(await reader.plan(shown.id))
    let terms = try SubscriptionTerms(plan)
    let id = subscriptionID(for: shown.id)
    let answer = try await draft(
      [], ["authority": owner, "subscription_id": .string(id), "plan_id": .string(shown.id)]
    )
    let charge = try require(answer.content["first_charge_ms"]?.number)
    try require(terms.allows(charge, askedBetween: answer.window))
    let period = try terms.period(at: charge)
    let digest = Self.digest(id)
    let billing = JSONValue.string("sub_bill_\(digest)")
    let usage = terms.chargesByUse ? JSONValue.string("sub_usage_\(digest)") : .null
    let sharesUsage = terms.chargesByUse && terms.provider != accountID
    let state: JSONValue = [
      "plan_id": .string(shown.id), "provider": .string(terms.provider), "subscriber": owner,
      "status": ["status": "active", "value": .null],
      "current_period_start_ms": .number(period.start),
      "current_period_end_ms": .number(period.end), "next_charge_ms": .number(charge),
      "cancel_at_period_end": .bool(false), "cancel_at_ms": .null, "failure_count": 0,
      "usage_accumulated": [:], "billing_trigger_id": billing,
    ]
    try require(
      answer.content == [
        "version": 1, "authority": owner, "action": "create", "subscription_id": .string(id),
        "plan_id": .string(shown.id), "billing_trigger_id": billing, "usage_trigger_id": usage,
        "first_charge_ms": .number(charge), "provider_usage_grant_included": .bool(sharesUsage),
        "resulting_subscription": state,
      ]
    )

    var steps = Steps(answer.instructions)
    try steps.next(
      "iroha.register",
      [
        "Register": [
          "Nft": [
            "id": .string(id),
            "content": ["subscription": state, "subscription_live_0": .bool(true)],
          ]
        ]
      ]
    )
    try billingTrigger(&steps, billing, of: id, at: .number(charge))
    if usage != .null {
      try trigger(
        &steps, usage,
        [
          "version": 1, "kind": "usage", "authority": owner, "subscription_id": .string(id),
          "trigger_id": usage,
        ]
      )
    }
    if sharesUsage {
      try steps.next(
        "iroha.grant",
        [
          "Grant": [
            "Permission": [
              "object": ["name": "CanExecuteTrigger", "payload": ["trigger": usage]],
              "destination": .string(terms.provider),
            ]
          ]
        ]
      )
    }
    try steps.end()
    guard try await reader.plan(shown.id) == plan else { throw WalletError.contextChanged }
    return ActionPlan(
      action: action, instructions: answer.instructions.map(\.value), createdID: id
    )
  }

  // MARK: Changes

  private func update(
    _ shown: Subscription, _ change: WalletAction.SubscriptionChange, _ action: WalletAction
  ) async throws -> ActionPlan {
    let live = try await live(shown)
    let state = try require(live.state)
    let trigger = try require(state["billing_trigger_id"])
    var body: [String: JSONValue] = ["authority": owner]
    let mode: JSONValue =
      change == .cancelAfterPeriod ? ["mode": "period_end", "value": .null] : .null
    if mode != .null { body["cancel_mode"] = mode }
    let answer = try await draft([shown.id, change.route], .object(body))

    let details = try require(answer.content["details"])
    let charge = try require(details["effective_charge_ms"])
    let operation = try require(details["billing_trigger_operation"]?.string)
    try require(change.triggerOperations.contains(operation))
    let result = try self.state(after: change, state, live.plan, charge, askedBetween: answer.window)
    try require(
      answer.content == [
        "version": 1, "authority": owner, "action": .string(change.name),
        "subscription_id": .string(shown.id),
        "details": [
          "billing_trigger_id": trigger, "billing_trigger_operation": .string(operation),
          "effective_charge_ms": charge, "cancel_mode": mode, "resulting_subscription": result,
        ],
      ]
    )

    var steps = Steps(answer.instructions)
    try guarded(&steps, change, of: shown.id, trigger, result)
    let binding: [String: JSONValue] = [
      "object": trigger, "key": .string("subscription_binding_\(Self.digest(shown.id))"),
    ]
    if operation == "unregister" || operation == "replace" {
      try steps.next(
        "iroha.remove_key_value", ["RemoveKeyValue": ["Trigger": .object(binding)]]
      )
      try steps.next("iroha.unregister", ["Unregister": ["Trigger": trigger]])
    } else if change == .keep || change == .cancelAfterPeriod {
      try steps.next(
        "iroha.remove_key_value", ["RemoveKeyValue": ["Trigger": .object(binding)]]
      )
      try steps.next(
        "iroha.set_key_value",
        ["SetKeyValue": ["Trigger": .object(binding.merging(["value": .bool(true)]) { $1 })]]
      )
    }
    if operation == "register" || operation == "replace" {
      // A charge "now" has no date of its own. It runs with the next block.
      try billingTrigger(&steps, trigger, of: shown.id, at: change == .chargeNow ? .null : charge)
    }
    try steps.end()
    let after = try await self.live(shown)
    guard after.state == state, after.plan == live.plan else { throw WalletError.contextChanged }
    return ActionPlan(action: action, instructions: answer.instructions.map(\.value))
  }

  func isUnchanged(_ shown: Subscription) async throws -> Bool {
    try await reader.subscription(shown.id).shown == shown
  }

  private func live(_ shown: Subscription) async throws -> Live {
    let row = try await reader.subscription(shown.id)
    guard row.shown == shown, row.state["subscriber"] == owner else {
      throw WalletError.contextChanged
    }
    if let plan = row.plan { try require(plan["provider"] == row.state["provider"]) }
    return Live(plan: row.plan, state: row.state)
  }

  private func state(
    after change: WalletAction.SubscriptionChange, _ state: JSONValue, _ plan: JSONValue?,
    _ charge: JSONValue, askedBetween window: ClosedRange<UInt64>
  ) throws -> JSONValue {
    var fields = try require(state.object)
    switch change {
    case .pause:
      try require(charge == .null)
      fields["status"] = ["status": "paused", "value": .null]
    case .cancelAfterPeriod:
      try require(charge == .null)
      fields["cancel_at_period_end"] = .bool(true)
      fields["cancel_at_ms"] = fields["current_period_end_ms"]
    case .keep:
      try require(charge == .null)
      fields["cancel_at_period_end"] = .bool(false)
      fields["cancel_at_ms"] = .null
    case .chargeNow:
      try require(charge.number.map(window.contains) == true)
      fields["next_charge_ms"] = charge
    case .resume:
      let terms = try SubscriptionTerms(require(plan))
      let time = try require(charge.number)
      try require(terms.allows(time, askedBetween: window))
      let period = try terms.period(at: time)
      fields["status"] = ["status": "active", "value": .null]
      fields["failure_count"] = 0
      fields["next_charge_ms"] = charge
      fields["current_period_start_ms"] = .number(period.start)
      fields["current_period_end_ms"] = .number(period.end)
    }
    return .object(fields)
  }

  /// Every change spends one revision key and runs a one-time guard, which compares the
  /// whole subscription before it writes the new one.
  private func guarded(
    _ steps: inout Steps, _ change: WalletAction.SubscriptionChange, of id: String,
    _ trigger: JSONValue, _ result: JSONValue
  ) throws {
    let guardTrigger = try steps.any("iroha.register")["Register"]?["Trigger"]
    let guardID = try require(guardTrigger?["id"])
    try require(guardID != trigger && guardTrigger?.object?.count == 2)

    let spent = try steps.any("iroha.remove_key_value")
    let key = try require(spent["RemoveKeyValue"]?["Nft"]?["key"]?.string)
    let parts = key.split(separator: "_", omittingEmptySubsequences: false)
    try require(parts.count == 3 && parts[0] == "subscription")
    let revision = try require(UInt64(parts[2]))
    try require(String(revision) == parts[2] && revision < .max)
    let isPaused = change == .resume
    try require(parts[1] == (isPaused ? "pause" : "live"))
    try require(spent == ["RemoveKeyValue": ["Nft": ["object": .string(id), "key": .string(key)]]])

    let program = try inspect(guardTrigger?["action"])
    let actions = try require(program["actions"])
    try require(actions.array?.contains(.string(change.name)) == true)
    try require(
      program == [
        "version": 1, "kind": "owner", "authority": owner, "trigger_id": guardID,
        "subscription_id": .string(id), "paused": .bool(isPaused), "actions": actions,
        "resulting_subscription": result,
      ]
    )
    try steps.next(
      "iroha.execute_trigger", ["ExecuteTrigger": ["trigger": guardID, "args": [:]]]
    )
    let next = "subscription_\(change == .pause ? "pause" : "live")_\(revision + 1)"
    try steps.next(
      "iroha.set_key_value",
      [
        "SetKeyValue": [
          "Nft": ["object": .string(id), "key": .string(next), "value": .bool(true)]
        ]
      ]
    )
  }

  // MARK: Steps

  /// Reads the drafted instructions in order.
  private struct Steps {
    private var rest: ArraySlice<(wireID: String, value: JSONValue)>

    init(_ instructions: [(wireID: String, value: JSONValue)]) { rest = instructions[...] }

    mutating func any(_ wireID: String) throws -> JSONValue {
      let step = try require(rest.popFirst())
      try require(step.wireID == wireID)
      return step.value
    }

    mutating func next(_ wireID: String, _ expected: JSONValue) throws {
      try require(try any(wireID) == expected)
    }

    func end() throws { try require(rest.isEmpty) }
  }

  private struct Answer {
    /// Everything but the instructions.
    let content: JSONValue
    let instructions: [(wireID: String, value: JSONValue)]
    /// When the server can have worked out a time of its own, in milliseconds.
    let window: ClosedRange<UInt64>
  }

  private func draft(_ path: [String], _ body: JSONValue) async throws -> Answer {
    let started = now().milliseconds
    let reply = try await reader.ask(
      ["v1", "subscriptions"] + path, JSONEncoder().encode(body), as: "application/json"
    )
    let ended = max(started, now().milliseconds)
    var content = try require((try ToriiReader.exact(reply)).object)
    let frames = try require(content.removeValue(forKey: "tx_instructions")?.array)
    return Answer(
      content: .object(content),
      instructions: try frames.map { frame in
        let wireID = try require(frame["wire_id"]?.string)
        let bytes = try require(frame["payload_hex"]?.string.flatMap(Data.init(hexText:)))
        try require(frame.object?.count == 2)
        let value = try codec.decode(
          InstructionFrame(wireID: wireID, bytes: bytes), prefix: network.prefix
        )
        return (wireID, value)
      },
      window: started - min(started, Self.clockSkew)...ended + Self.clockSkew
    )
  }

  private func billingTrigger(
    _ steps: inout Steps, _ trigger: JSONValue, of id: String, at charge: JSONValue
  ) throws {
    try self.trigger(
      &steps, trigger,
      [
        "version": 1, "kind": "billing", "authority": owner, "subscription_id": .string(id),
        "charge_at_ms": charge,
      ]
    )
  }

  private func trigger(_ steps: inout Steps, _ id: JSONValue, _ program: JSONValue) throws {
    let trigger = try steps.any("iroha.register")["Register"]?["Trigger"]
    try require(trigger?["id"] == id && trigger?.object?.count == 2)
    try require(try inspect(trigger?["action"]) == program)
  }

  private func inspect(_ action: JSONValue?) throws -> JSONValue {
    try codec.inspectTrigger(require(action?.string), prefix: network.prefix)
  }

  private func subscriptionID(for planID: String) -> String {
    let words = "\(accountID)-\(planID)".lowercased()
      .split { !$0.isASCII || !($0.isLetter || $0.isNumber || $0 == "_") }
    let seed = words.joined(separator: "_").prefix(28)
    return "sub_\(seed)_\(random(8).hexText)$subscriptions.universal"
  }

  /// The ledger names a subscription's triggers and keys after this.
  static func digest(_ id: String) -> String { Blake2b.marked(Data(id.utf8)).hexText }
}

extension WalletAction.SubscriptionChange {
  fileprivate var name: String {
    switch self {
    case .pause: "pause"
    case .resume: "resume"
    case .cancelAfterPeriod: "cancel"
    case .keep: "keep"
    case .chargeNow: "charge_now"
    }
  }

  fileprivate var route: String { self == .chargeNow ? "charge-now" : name }

  fileprivate var triggerOperations: Set<String> {
    switch self {
    case .pause: ["none", "unregister"]
    case .resume, .chargeNow: ["register", "replace"]
    case .cancelAfterPeriod, .keep: ["none"]
    }
  }
}
