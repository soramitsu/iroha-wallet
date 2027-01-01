package org.sora.irohawallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.Subscription
import org.sora.irohawallet.core.SubscriptionPlan
import org.sora.irohawallet.core.SubscriptionStatus
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

@Composable
fun SubscriptionsScreen(screen: Screen) =
    screen.Loaded(screen.load("subscriptions") { screen.service.subscriptions(screen.session) }) { overview ->
        WriteGate(screen, Ability.Subscribe)
        HeadingText(t("Your subscriptions"))
        if (overview.owned.isEmpty()) {
            Panel {
                EmptyNote(
                    t("No subscriptions yet"),
                    t("This account has no subscriptions on the active network."),
                    WalletIcon.Subscriptions,
                )
            }
        } else {
            ListPanel(overview.owned) { SubscriptionRow(screen, it) }
        }
        HeadingText(t("Available plans"))
        if (overview.plans.isEmpty()) {
            Panel { EmptyNote(t("No live plans found."), icon = WalletIcon.Subscriptions) }
        } else {
            ListPanel(overview.plans) { plan -> PlanRow(screen, plan) }
        }
    }

@Composable
private fun SubscriptionRow(screen: Screen, subscription: Subscription) {
    Entry(subscription.name, subscription.planId, subscription.provider, subscription.price?.let { amountText(it, subscription.assetId) } ?: t("Depends on use")) {
        Row(horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3), verticalAlignment = Alignment.CenterVertically) {
            StatusBadge(statusText(subscription.status), tone = tone(subscription.status))
            subscription.nextChargeMs?.let { HelperText(t("Next charge: {date}", "date" to dateTimeText(it))) }
        }
        subscription.changes.chunked(2).forEach { pair ->
            ButtonRow {
                pair.forEach { change ->
                    ActionButton(
                        screen,
                        changeText(change),
                        Ability.Subscribe,
                        WalletAction.ChangeSubscription(subscription.id, change),
                        kind = ButtonKind.Secondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanRow(screen: Screen, plan: SubscriptionPlan) =
    Entry(plan.name, plan.id, plan.provider, planPrice(plan)) {
        ActionButton(
            screen,
            t("Subscribe to plan"),
            Ability.Subscribe,
            WalletAction.Subscribe(plan),
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
        )
    }

/** The price with what it is for: a period, a month or one unit of use. */
@Composable
fun planPrice(plan: SubscriptionPlan): String {
    val price = plan.price
    val unitPrice = plan.unitPrice
    val period = plan.periodMs
    return when {
        price == null && unitPrice == null -> t("Depends on use")
        price == null -> amountText(checkNotNull(unitPrice), plan.assetId) + " / " + plan.unit
        period == null -> amountText(price, plan.assetId) + " · " + t("Monthly")
        else -> amountText(price, plan.assetId) + " / " + spanText(period)
    }
}

/** One plan or subscription: who is paid, how much, and what can be done. */
@Composable
private fun Entry(name: String?, id: String, provider: String, price: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
        Row(horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3), verticalAlignment = Alignment.CenterVertically) {
            KamonCrest(provider)
            Column(Modifier.weight(1f)) {
                BodyText(name ?: id, color = WalletColor.textStrong.color, style = WalletType.strong.text)
                HelperText(shortId(provider), maxLines = 1)
            }
            BodyText(price, color = WalletColor.textStrong.color, style = WalletType.strong.figures)
        }
        content()
    }
}

private fun tone(status: SubscriptionStatus): Tone = when (status) {
    SubscriptionStatus.Active -> Tone.Success
    SubscriptionStatus.PastDue, SubscriptionStatus.Suspended -> Tone.Danger
    SubscriptionStatus.Paused, SubscriptionStatus.Canceling -> Tone.Warning
    SubscriptionStatus.Canceled, SubscriptionStatus.Unknown -> Tone.Neutral
}

@Composable
private fun statusText(status: SubscriptionStatus): String = when (status) {
    SubscriptionStatus.Active -> t("Active")
    SubscriptionStatus.Paused -> t("Paused")
    SubscriptionStatus.PastDue -> t("Past due")
    SubscriptionStatus.Canceling -> t("Canceling at period end")
    SubscriptionStatus.Canceled -> t("Canceled")
    SubscriptionStatus.Suspended -> t("Suspended")
    SubscriptionStatus.Unknown -> t("Unknown")
}
