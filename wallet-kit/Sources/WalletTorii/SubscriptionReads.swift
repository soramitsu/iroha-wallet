import Foundation
import WalletCore

/// What a plan costs and when. A list row carries it beside its `id`.
private struct PlanWire: Decodable {
  struct Billing: Decodable {
    struct Cadence: Decodable {
      struct Detail: Decodable { let periodMs: UInt64? }
      let kind: String
      let detail: Detail
    }
    let cadence: Cadence
  }
  struct Pricing: Decodable {
    struct Detail: Decodable {
      let amount: TokenAmount?
      let assetDefinition: String
    }
    let kind: String
    let detail: Detail
  }
  let provider: String
  let billing: Billing
  let pricing: Pricing

  func plan(id: String) throws -> SubscriptionPlan {
    let isFixed = pricing.kind == "fixed"
    try require(isFixed ? pricing.detail.amount != nil : pricing.kind == "usage")
    let hasPeriod = billing.cadence.kind == "fixed_period"
    try require(
      hasPeriod ? billing.cadence.detail.periodMs != nil : billing.cadence.kind == "monthly_calendar"
    )
    return SubscriptionPlan(
      id: id, provider: provider, price: isFixed ? pricing.detail.amount : nil,
      assetID: pricing.detail.assetDefinition,
      period: billing.cadence.detail.periodMs.map { Double($0) / 1000 }
    )
  }
}

extension ToriiReader {
  public func subscriptions(of accountID: String) async throws -> SubscriptionOverview {
    async let plans = plans()
    async let owned = owned(by: accountID)
    return try await SubscriptionOverview(subscriptions: owned, plans: plans)
  }

  private struct ListAnswer<Item: Decodable>: Decodable {
    let items: [Item]
    let nextCursor: String?
  }

  /// Every row of a collection whose `field` has this value.
  private func readList<Item: Decodable>(
    _ path: [String], where field: String? = nil, is value: String = ""
  ) async throws -> [Item] {
    // Identifiers hold neither a quote nor a backslash, so the literal needs no escape.
    try require(!value.contains { $0 == "\"" || $0 == "\\" })
    let filter = field.map { "\($0) = \"\(value)\"" }
    return try await readAll { cursor in
      let answer: ListAnswer<Item> = try await read(
        path, query: [("filter", filter), ("limit", "100"), ("cursor", cursor)]
      )
      return (answer.items, answer.nextCursor)
    }
  }

  private func plans() async throws -> [SubscriptionPlan] {
    struct Row: Decodable {
      let id: String
      let plan: PlanWire

      private enum CodingKeys: CodingKey { case id }

      init(from decoder: any Decoder) throws {
        id = try decoder.container(keyedBy: CodingKeys.self).decode(String.self, forKey: .id)
        plan = try PlanWire(from: decoder)
      }
    }
    let rows: [Row] = try await readList(["v1", "subscriptions", "plans"])
    return try rows.map { try $0.plan.plan(id: $0.id) }
  }

  /// A list row carries the state's fields beside its `id`, and its status as plain text.
  private func owned(by accountID: String) async throws -> [Subscription] {
    struct Row: Decodable {
      let id: String
      let ownedBy: String
      let planId: String
      let provider: String
      let status: String
      let nextChargeMs: UInt64
      let cancelAtPeriodEnd: Bool
      let plan: PlanWire?
    }
    let rows: [Row] = try await readList(
      ["v1", "subscriptions"], where: "owned_by", is: accountID
    )
    return try rows.map { row in
      try require(row.ownedBy == accountID)
      return try shown(
        row.id, planID: row.planId, provider: row.provider, plan: row.plan, status: row.status,
        nextCharge: row.nextChargeMs, endsAfterPeriod: row.cancelAtPeriodEnd
      )
    }
  }

  // MARK: Exact rows, for the checks of a draft

  struct SubscriptionRow {
    let shown: Subscription
    let state: JSONValue
    let plan: JSONValue?
  }

  func subscription(_ id: String) async throws -> SubscriptionRow {
    let reply = try await get(["v1", "subscriptions", id])
    let wire: SubscriptionWire = try Self.json(reply)
    let exact = try Self.exact(reply)
    try require(wire.subscriptionId == id)
    let plan = exact["plan"].flatMap { $0 == .null ? nil : $0 }
    return SubscriptionRow(
      shown: try wire.shown(), state: try require(exact["subscription"]), plan: plan
    )
  }

  /// The terms of one plan. Plans can only be listed.
  func plan(_ id: String) async throws -> JSONValue? {
    let rows: [JSONValue] = try await readList(
      ["v1", "subscriptions", "plans"], where: "id", is: id
    )
    guard let row = rows.first else { return nil }
    guard case .object(var terms) = row, rows.count == 1, terms.removeValue(forKey: "id") == .string(id)
    else { throw WalletError.unreadableAnswer }
    return .object(terms)
  }
}

private struct SubscriptionWire: Decodable {
  struct State: Decodable {
    let planId: String
    let provider: String
    let subscriber: String
    let status: Tagged<StatusTag>
    let nextChargeMs: UInt64
    let cancelAtPeriodEnd: Bool
  }
  let subscriptionId: String
  let subscription: State
  let plan: PlanWire?

  func shown() throws -> Subscription {
    try WalletTorii.shown(
      subscriptionId, planID: subscription.planId, provider: subscription.provider, plan: plan,
      status: subscription.status.name, nextCharge: subscription.nextChargeMs,
      endsAfterPeriod: subscription.cancelAtPeriodEnd
    )
  }
}

private func shown(
  _ id: String, planID: String, provider: String, plan: PlanWire?, status: String,
  nextCharge: UInt64, endsAfterPeriod: Bool
) throws -> Subscription {
  let status = try require(Subscription.Status(rawValue: status))
  return Subscription(
    id: id,
    plan: try plan?.plan(id: planID)
      ?? SubscriptionPlan(id: planID, provider: provider, price: nil, assetID: nil, period: nil),
    status: status,
    nextCharge: status == .canceled ? nil : Date(milliseconds: nextCharge),
    endsAfterPeriod: endsAfterPeriod
  )
}
