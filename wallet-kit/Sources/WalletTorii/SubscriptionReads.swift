import Foundation
import WalletCore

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
    let hasMore: Bool
  }

  private func readList<Item: Decodable>(_ path: [String], ownedBy: String? = nil) async throws
    -> [Item]
  {
    let limit = 100
    var offset = 0
    return try await readAll { _ in
      let answer: ListAnswer<Item> = try await read(
        path,
        query: [
          ("owned_by", ownedBy), ("limit", String(limit)), ("offset", String(offset)),
          ("count_mode", "exact"),
        ]
      )
      offset += answer.items.count
      try require(!answer.hasMore || !answer.items.isEmpty)
      return (answer.items, answer.hasMore ? String(offset) : nil)
    }
  }

  private func plans() async throws -> [SubscriptionPlan] {
    struct Row: Decodable {
      let planId: String
      let plan: PlanWire
    }
    let rows: [Row] = try await readList(["v1", "subscriptions", "plans"])
    return try rows.map { try $0.plan.plan(id: $0.planId) }
  }

  private func owned(by accountID: String) async throws -> [Subscription] {
    let rows: [SubscriptionWire] = try await readList(["v1", "subscriptions"], ownedBy: accountID)
    try require(rows.allSatisfy { $0.subscription.subscriber == accountID })
    return try rows.map { try $0.shown() }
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
    let rows: [JSONValue] = try await readList(["v1", "subscriptions", "plans"])
    return rows.first { $0["plan_id"] == .string(id) }?["plan"]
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
    let status = try require(Subscription.Status(rawValue: subscription.status.name))
    return Subscription(
      id: subscriptionId,
      plan: try plan?.plan(id: subscription.planId)
        ?? SubscriptionPlan(
          id: subscription.planId, provider: subscription.provider, price: nil, assetID: nil,
          period: nil
        ),
      status: status,
      nextCharge: status == .canceled ? nil : Date(milliseconds: subscription.nextChargeMs),
      endsAfterPeriod: subscription.cancelAtPeriodEnd
    )
  }
}
