import SwiftUI
import WalletCore
import WalletDesign

struct SubscriptionsScreen: View {
  @State private var overview = Resource<SubscriptionOverview>()
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.subscriptions, refresh: load) {
      AvailabilityNotice(.changeSubscription)
      ResourceContent(overview, retry: load) { overview in
        Columns {
          SectionTitle(t("Active subscriptions"))
          if overview.subscriptions.isEmpty {
            EmptyMessage(
              .subscriptions, t("No subscriptions yet"),
              message: t("This account has no subscriptions on the active network.")
            )
            .panelBackground()
          }
          ForEach(overview.subscriptions) { subscription in card(subscription) }
        } trailing: {
          SectionTitle(t("Available plans"))
          if overview.plans.isEmpty {
            EmptyMessage(.subscriptions, t("No live plans found.")).panelBackground()
          }
          ForEach(overview.plans) { plan in
            let isTaken = overview.subscriptions.contains { $0.plan.id == plan.id }
            Panel {
              VStack(alignment: .leading, spacing: 4) {
                Text(plan.id).type(WalletType.strong, WalletColor.textStrong)
                Text(price(plan)).type(WalletType.body.with(size: 14), WalletColor.textMuted)
              }
              if !isTaken {
                Button(t("Subscribe to plan")) { start(.subscribe(plan)) }
                  .buttonStyle(SecondaryButtonStyle(fills: true))
                  .disabled(model.availability(of: .subscribe) != .available)
              }
            }
          }
        }
      }
    }
    .task(id: model.context) { await load() }
    .reloadsAfterAction(load)
  }

  private func load() async {
    guard let context = model.context else { return }
    await overview.load { [service = model.service] in try await service.subscriptions(context) }
  }

  private func price(_ plan: SubscriptionPlan) -> String {
    guard let price = plan.price else { return t("Depends on use") }
    let amount = Wording.amount(AssetAmount(plan.assetID ?? AssetID.xor, price))
    guard let period = plan.period else { return amount }
    return "\(amount) / \(Wording.period(period))"
  }

  private func card(_ subscription: Subscription) -> some View {
    let status = Wording.subscription(subscription.status)
    return Panel {
      HStack(spacing: 12) {
        KamonCrest(id: subscription.plan.provider)
        VStack(alignment: .leading, spacing: 2) {
          Text(subscription.plan.id).type(WalletType.strong, WalletColor.textStrong)
          Text(price(subscription.plan)).type(WalletType.body.with(size: 13), WalletColor.textMuted)
        }
        Spacer(minLength: 8)
        Pill(status.text, tone: status.tone)
      }
      if let next = subscription.nextCharge {
        FactList([
          Fact(subscription.endsAfterPeriod ? t("Canceling at period end") : t("Next auto-deduct"), Wording.date(next))
        ])
      }
      let changes = changes(subscription)
      if !changes.isEmpty {
        ViewThatFits(in: .horizontal) {
          HStack(spacing: 10) { buttons(changes, subscription) }
          VStack(spacing: 10) { buttons(changes, subscription) }
        }
      }
    }
  }

  private func buttons(
    _ changes: [WalletAction.SubscriptionChange], _ subscription: Subscription
  ) -> some View {
    ForEach(changes, id: \.self) { change in
      Button(ActionWording.subscription(change)) { start(.changeSubscription(subscription, change)) }
        .buttonStyle(SecondaryButtonStyle(change == .cancelAfterPeriod ? .danger : .plain))
        .disabled(model.availability(of: .changeSubscription) != .available)
    }
  }

  private func changes(_ subscription: Subscription) -> [WalletAction.SubscriptionChange] {
    switch subscription.status {
    case .active: subscription.endsAfterPeriod ? [.keep] : [.pause, .cancelAfterPeriod]
    case .paused: [.resume, .cancelAfterPeriod]
    case .pastDue: [.chargeNow, .cancelAfterPeriod]
    case .canceled, .suspended: []
    }
  }

  private func start(_ action: WalletAction) {
    guard let context = model.context else { return }
    Task { await model.action.start(action, context) }
  }
}
