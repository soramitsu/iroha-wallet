import Foundation
import Testing
import WalletCore

@testable import WalletTorii

/// Drafts as the server writes them, in the plain form of the test codec.
struct SubscriptionPlanTests {
  private static let planID = "61CtjvNd9T3THAR65GsMVHr82Bjc"
  private static let start: UInt64 = 1_800_000_000_000
  private static let period: UInt64 = 2_592_000_000
  private static let id: String = {
    let words = "\(account)-\(planID)".lowercased()
      .split { !$0.isASCII || !($0.isLetter || $0.isNumber || $0 == "_") }
    let seed = words.joined(separator: "_").prefix(28)
    return "sub_\(seed)_0707070707070707$subscriptions.universal"
  }()
  private static let digest = ActionPlanner.digest(id)
  private static let billing = "sub_bill_\(digest)"
  private static let usage = "sub_usage_\(digest)"

  private static let fixed: JSONValue = [
    "provider": .string(someone),
    "billing": [
      "cadence": ["kind": "fixed_period", "detail": ["period_ms": .number(period)]],
      "bill_for": ["period": "next_period", "value": .null],
    ],
    "pricing": ["kind": "fixed", "detail": ["amount": "120", "asset_definition": .string(xor)]],
  ]
  private static let metered = fixed.with(
    "pricing",
    as: [
      "kind": "usage",
      "detail": ["unit_price": "0.02", "unit_key": "ms", "asset_definition": .string(xor)],
    ]
  )

  private static func state(from charge: UInt64 = start) -> JSONValue {
    [
      "plan_id": .string(planID), "provider": .string(someone), "subscriber": .string(account),
      "status": ["status": "active", "value": .null], "current_period_start_ms": .number(charge),
      "current_period_end_ms": .number(charge + period), "next_charge_ms": .number(charge),
      "cancel_at_period_end": .bool(false), "cancel_at_ms": .null, "failure_count": 0,
      "usage_accumulated": [:], "billing_trigger_id": .string(billing),
    ]
  }

  private static func step(_ wireID: String, _ value: JSONValue) -> JSONValue {
    ["wire_id": .string(wireID), "payload_hex": .string(value.bytes.hexText)]
  }

  private static func trigger(_ id: String, _ program: [String: JSONValue]) -> JSONValue {
    var program = program
    program["version"] = 1
    program["authority"] = .string(account)
    program["subscription_id"] = .string(Self.id)
    let action = JSONValue.string(JSONValue.object(program).bytes.hexText)
    return step("iroha.register", ["Register": ["Trigger": ["id": .string(id), "action": action]]])
  }

  private static func charging(at time: JSONValue) -> JSONValue {
    trigger(billing, ["kind": "billing", "charge_at_ms": time])
  }

  private static func text(_ value: JSONValue) -> String {
    String(decoding: value.bytes, as: UTF8.self)
  }

  // MARK: A new subscription

  private static func plans(_ plan: JSONValue) -> String {
    guard case .object(var row) = plan else { return "" }
    row["id"] = .string(planID)
    return text(["items": [.object(row)], "next_cursor": .null])
  }

  private static func creation(_ plan: JSONValue, charge: UInt64 = start) -> JSONValue {
    let isMetered = plan == metered
    var steps = [
      step(
        "iroha.register",
        [
          "Register": [
            "Nft": [
              "id": .string(id),
              "content": ["subscription": state(from: charge), "subscription_live_0": .bool(true)],
            ]
          ]
        ]
      ),
      charging(at: .number(charge)),
    ]
    if isMetered {
      steps.append(trigger(usage, ["kind": "usage", "trigger_id": .string(usage)]))
      steps.append(
        step(
          "iroha.grant",
          [
            "Grant": [
              "Permission": [
                "object": ["name": "CanExecuteTrigger", "payload": ["trigger": .string(usage)]],
                "destination": .string(someone),
              ]
            ]
          ]
        )
      )
    }
    return [
      "version": 1, "authority": .string(account), "action": "create",
      "subscription_id": .string(id), "plan_id": .string(planID),
      "billing_trigger_id": .string(billing), "usage_trigger_id": isMetered ? .string(usage) : .null,
      "first_charge_ms": .number(charge), "provider_usage_grant_included": .bool(isMetered),
      "resulting_subscription": state(from: charge), "tx_instructions": .array(steps),
    ]
  }

  private func subscribe(_ plan: JSONValue, _ draft: JSONValue, plansAfter: JSONValue? = nil)
    async throws -> ActionPlan
  {
    let server = FakeServer([
      "/v1/subscriptions/plans?filter=id = \"\(Self.planID)\"&limit=100": [
        Self.plans(plan), Self.plans(plansAfter ?? plan),
      ],
      "/v1/subscriptions": [Self.text(draft)],
    ])
    let shown = SubscriptionPlan(
      id: Self.planID, provider: someone, price: nil, assetID: xor, period: nil
    )
    return try await server.planner(at: Self.start).plan(.subscribe(shown))
  }

  @Test func acceptsTheDraftItExpects() async throws {
    for plan in [Self.fixed, Self.metered] {
      let result = try await subscribe(plan, Self.creation(plan))
      #expect(result.createdID == Self.id)
      #expect(result.instructions.count == (plan == Self.metered ? 4 : 2))
    }
  }

  @Test func refusesADraftThatDoesMore() async {
    let draft = Self.creation(Self.fixed)
    let steps = draft["tx_instructions"]!.array!
    let theft = Self.step("iroha.transfer", ["Transfer": ["Asset": [:]]])
    let changes: [JSONValue] = [
      draft.with("tx_instructions", as: .array(steps + [theft])),
      draft.with("tx_instructions", as: .array(steps.reversed())),
      draft.with("tx_instructions", as: .array([steps[0]])),
      draft.with("tx_instructions", as: .array([steps[0], Self.charging(at: 5)])),
      draft.with("resulting_subscription", "failure_count", as: 1),
      draft.with("provider_usage_grant_included", as: .bool(true)),
      Self.creation(Self.fixed, charge: Self.start + 60_000),
      draft.with("note", as: "hello"),
    ]
    for change in changes {
      await #expect(throws: WalletError.unreadableAnswer) { try await subscribe(Self.fixed, change) }
    }
  }

  @Test func asksAgainWhenThePlanChangedMeanwhile() async {
    let dearer = Self.fixed.with("pricing", "detail", "amount", as: "130")
    await #expect(throws: WalletError.contextChanged) {
      try await subscribe(Self.fixed, Self.creation(Self.fixed), plansAfter: dearer)
    }
  }

}

// MARK: A change

extension SubscriptionPlanTests {
  private struct Change {
    var name: String
    var operation: String
    var result: JSONValue
    var charge: JSONValue = .null
    var mode: JSONValue = .null
    var spends = "subscription_live_4"
    var writes = "subscription_live_5"
    var paused = false
    var last: [JSONValue]

    var draft: JSONValue {
      let guardID = "guard-1"
      let owner = trigger(
        guardID,
        [
          "kind": "owner", "trigger_id": .string(guardID), "paused": .bool(paused),
          "actions": [.string(name)], "resulting_subscription": result,
        ]
      )
      func nft(_ name: String, _ key: String, _ value: JSONValue? = nil) -> JSONValue {
        var fields: [String: JSONValue] = ["object": .string(id), "key": .string(key)]
        fields["value"] = value
        return [name: ["Nft": .object(fields)]]
      }
      return [
        "version": 1, "authority": .string(account), "action": .string(name),
        "subscription_id": .string(id),
        "details": [
          "billing_trigger_id": .string(billing), "billing_trigger_operation": .string(operation),
          "effective_charge_ms": charge, "cancel_mode": mode, "resulting_subscription": result,
        ],
        "tx_instructions": .array(
          [
            owner,
            step("iroha.remove_key_value", nft("RemoveKeyValue", spends)),
            step(
              "iroha.execute_trigger",
              ["ExecuteTrigger": ["trigger": .string(guardID), "args": [:]]]
            ),
            step("iroha.set_key_value", nft("SetKeyValue", writes, .bool(true))),
          ] + last
        ),
      ]
    }
  }

  private static func binding(_ name: String, _ value: JSONValue? = nil) -> JSONValue {
    var fields: [String: JSONValue] = [
      "object": .string(billing), "key": .string("subscription_binding_\(digest)"),
    ]
    fields["value"] = value
    return [name: ["Trigger": .object(fields)]]
  }

  private static let unbinding = step("iroha.remove_key_value", binding("RemoveKeyValue"))
  private static let pausing = Change(
    name: "pause", operation: "unregister",
    result: state().with("status", as: ["status": "paused", "value": .null]),
    writes: "subscription_pause_5",
    last: [
      unbinding, step("iroha.unregister", ["Unregister": ["Trigger": .string(billing)]]),
    ]
  )
  private static let ending = Change(
    name: "cancel", operation: "none",
    result: state().with("cancel_at_period_end", as: .bool(true))
      .with("cancel_at_ms", as: .number(start + period)),
    mode: ["mode": "period_end", "value": .null],
    last: [
      unbinding, step("iroha.set_key_value", binding("SetKeyValue", .bool(true))),
    ]
  )
  private static let charging = Change(
    name: "charge_now", operation: "register",
    result: state().with("next_charge_ms", as: .number(start + 1000)),
    charge: .number(start + 1000), last: [charging(at: .null)]
  )

  private func update(
    _ kind: WalletAction.SubscriptionChange, _ route: String, _ draft: JSONValue,
    after: JSONValue? = nil
  ) async throws -> ActionPlan {
    func row(_ state: JSONValue) -> String {
      Self.text(
        ["subscription_id": .string(Self.id), "subscription": state, "plan": Self.fixed]
      )
    }
    let path = "/v1/subscriptions/\(Self.id)"
    let server = FakeServer([
      path: [row(Self.state()), row(Self.state()), row(after ?? Self.state())],
      "\(path)/\(route)": [Self.text(draft)],
    ])
    let shown = try await server.reader.subscription(Self.id).shown
    return try await server.planner(at: Self.start).plan(.changeSubscription(shown, kind))
  }

  @Test func acceptsEachChange() async throws {
    #expect(try await update(.pause, "pause", Self.pausing.draft).instructions.count == 6)
    #expect(try await update(.cancelAfterPeriod, "cancel", Self.ending.draft).instructions.count == 6)
    #expect(try await update(.chargeNow, "charge-now", Self.charging.draft).instructions.count == 5)
  }

  @Test func refusesAChangeWithoutItsGuard() async {
    var skipping = Self.pausing
    skipping.writes = "subscription_pause_6"
    var otherResult = Self.pausing
    otherResult.result = otherResult.result.with("failure_count", as: 9)
    var paused = Self.pausing
    paused.spends = "subscription_pause_4"
    var padded = Self.pausing
    padded.spends = "subscription_live_04"
    var kept = Self.pausing
    kept.last = [Self.unbinding]
    var late = Self.charging
    late.charge = .number(Self.start + 3_600_000)
    late.result = late.result.with("next_charge_ms", as: late.charge)
    var dated = Self.charging
    dated.last = [Self.charging(at: dated.charge)]
    for change in [skipping, otherResult, paused, padded, kept] {
      await #expect(throws: WalletError.unreadableAnswer) {
        try await update(.pause, "pause", change.draft)
      }
    }
    for change in [late, dated] {
      await #expect(throws: WalletError.unreadableAnswer) {
        try await update(.chargeNow, "charge-now", change.draft)
      }
    }
  }

  @Test func asksAgainWhenTheSubscriptionChangedMeanwhile() async {
    await #expect(throws: WalletError.contextChanged) {
      try await update(
        .pause, "pause", Self.pausing.draft, after: Self.state().with("failure_count", as: 1)
      )
    }
  }

  // MARK: Dates

  private func time(_ text: String) -> UInt64 {
    UInt64(ISO8601DateFormatter().date(from: text)!.timeIntervalSince1970 * 1000)
  }

  @Test func countsMonthsInShortMonthsToo() throws {
    let monthly = Self.fixed.with(
      "billing", "cadence",
      as: ["kind": "monthly_calendar", "detail": ["anchor_day": 31, "anchor_time_ms": 3_600_000]]
    )
    let terms = try SubscriptionTerms(monthly)
    #expect(try terms.firstCharge(at: time("2026-02-10T00:00:00Z")) == time("2026-02-28T01:00:00Z"))
    #expect(try terms.firstCharge(at: time("2026-02-28T01:00:00Z")) == time("2026-02-28T01:00:00Z"))
    let period = try terms.period(at: time("2026-02-28T01:00:00Z"))
    #expect(period.start == time("2026-02-28T01:00:00Z"))
    #expect(period.end == time("2026-03-31T01:00:00Z"))

    let afterwards = try SubscriptionTerms(
      monthly.with("billing", "bill_for", "period", as: "previous_period")
    )
    let past = try afterwards.period(at: time("2028-03-31T01:00:00Z"))
    #expect(past.start == time("2028-02-29T01:00:00Z"))
    #expect(past.end == time("2028-03-31T01:00:00Z"))
  }
}
