import Foundation

public struct SubscriptionPlan: Hashable, Identifiable, Sendable {
  public let id: String
  public let provider: String
  /// Nothing when the plan charges by use.
  public let price: TokenAmount?
  public let assetID: String?
  public let period: TimeInterval?

  public init(
    id: String, provider: String, price: TokenAmount?, assetID: String?, period: TimeInterval?
  ) {
    self.id = id
    self.provider = provider
    self.price = price
    self.assetID = assetID
    self.period = period
  }
}

public struct Subscription: Hashable, Identifiable, Sendable {
  public enum Status: String, Sendable {
    case active, paused, canceled, suspended
    case pastDue = "past_due"
  }

  public let id: String
  public let plan: SubscriptionPlan
  public let status: Status
  public let nextCharge: Date?
  public let endsAfterPeriod: Bool

  public init(
    id: String, plan: SubscriptionPlan, status: Status, nextCharge: Date?, endsAfterPeriod: Bool
  ) {
    self.id = id
    self.plan = plan
    self.status = status
    self.nextCharge = nextCharge
    self.endsAfterPeriod = endsAfterPeriod
  }
}

public struct SubscriptionOverview: Sendable {
  public let subscriptions: [Subscription]
  public let plans: [SubscriptionPlan]

  public init(subscriptions: [Subscription], plans: [SubscriptionPlan]) {
    self.subscriptions = subscriptions
    self.plans = plans
  }
}
