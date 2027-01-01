package org.sora.irohawallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.StakingOverview
import org.sora.irohawallet.core.Validator
import org.sora.irohawallet.core.ValidatorStatus
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.SegmentedControl
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

private enum class ValidatorOrder { TotalStake, SelfStake }

@Composable
fun StakingScreen(screen: Screen) = screen.Loaded(screen.load("staking") { screen.service.staking(screen.session) }) { overview ->
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var order by rememberSaveable { mutableStateOf(ValidatorOrder.TotalStake) }
    val validator = overview.validators.firstOrNull { it.accountId == chosen }

    Position(screen, overview)
    WriteGate(screen, Ability.Stake)
    HeadingText(t("Compare validators"))
    SegmentedControl(
        listOf(ValidatorOrder.TotalStake to t("Total stake"), ValidatorOrder.SelfStake to t("Self stake")),
        order,
        { order = it },
    )
    if (overview.validators.isEmpty()) {
        Panel { EmptyNote(t("No validators found for this lane."), icon = WalletIcon.Staking) }
    } else {
        val sorted = overview.validators.sortedByDescending {
            if (order == ValidatorOrder.TotalStake) it.totalStake else it.selfStake
        }
        ListPanel(sorted, Modifier.selectableGroup()) { row ->
            ValidatorRow(row, isSelected = row.accountId == chosen, order == ValidatorOrder.SelfStake) { chosen = row.accountId }
        }
    }
    if (validator != null) StakeForm(screen, validator, overview.available)
}

@Composable
private fun Position(screen: Screen, overview: StakingOverview) {
    val staked = overview.positions.fold(Quantity.ZERO) { total, position -> total + position.bonded }
    Panel {
        HeadingText(t("Your stake"))
        Figures(
            t("Staked") to staked.shown().text + " XOR",
            t("Available to stake") to (overview.available?.let { it.shown().text + " XOR" } ?: "—"),
        )
        overview.positions.forEach { position ->
            val validator = overview.validators.firstOrNull { it.accountId == position.validator }
            FactRow(validator.title(position.validator), position.bonded.shown().text + " XOR")
        }
        if (overview.rewards.isNotEmpty()) {
            RowDivider()
            BodyText(t("Pending Rewards"), color = WalletColor.textStrong.color, style = WalletType.strong.text)
            overview.rewards.forEach { FactRow(assetName(it.assetId), amountText(it.amount, it.assetId)) }
            val claimable = overview.rewards.firstOrNull { it.claimable && !it.amount.isZero }
            ActionButton(
                screen,
                t("Claim Rewards"),
                Ability.Stake,
                claimable?.let { WalletAction.ClaimRewards(it.laneId) },
                kind = ButtonKind.Secondary,
            )
        }
        if (overview.unbonding.isNotEmpty()) {
            RowDivider()
            BodyText(t("Pending Unbonds"), color = WalletColor.textStrong.color, style = WalletType.strong.text)
            overview.unbonding.forEach { unbonding ->
                val isReady = unbonding.releaseAtMs <= System.currentTimeMillis()
                FactRow(dateTimeText(unbonding.releaseAtMs), unbonding.amount.shown().text + " XOR")
                ActionButton(
                    screen,
                    t("Withdraw unstaked XOR"),
                    Ability.Stake,
                    if (isReady) WalletAction.WithdrawStake(unbonding.requestId, unbonding.validator, overview.laneId) else null,
                    kind = ButtonKind.Secondary,
                )
            }
        }
        HelperText(t("Unbond scheduling is unavailable because policy is not public."))
    }
}

private fun Validator?.title(accountId: String): String = this?.alias ?: shortId(accountId)

@Composable
private fun ValidatorRow(validator: Validator, isSelected: Boolean, showsSelfStake: Boolean, onSelect: () -> Unit) {
    val stake = if (showsSelfStake) validator.selfStake else validator.totalStake
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 68.dp)
            .padding(horizontal = WalletSpace.x4, vertical = WalletSpace.x2),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KamonCrest(validator.accountId)
        Column(Modifier.weight(1f)) {
            BodyText(validator.title(validator.accountId), color = WalletColor.textStrong.color, style = WalletType.strong.text)
            HelperText(shortId(validator.accountId), maxLines = 1)
            if (validator.status != ValidatorStatus.Active) StatusBadge(statusText(validator.status), tone = Tone.Warning)
        }
        BodyText(stake.shown().text, color = WalletColor.textStrong.color, style = WalletType.strong.figures)
        if (isSelected) LineIcon(WalletIcon.Check, WalletColor.accentStrong.color, size = 18.dp)
    }
}

@Composable
private fun statusText(status: ValidatorStatus): String = when (status) {
    ValidatorStatus.Active -> t("Accepting stake")
    ValidatorStatus.PendingActivation, ValidatorStatus.AwaitingReadiness -> t("Not active yet")
    ValidatorStatus.Exiting, ValidatorStatus.Exited -> t("Not accepting stake")
    ValidatorStatus.Slashed -> t("Slashed")
}

@Composable
private fun StakeForm(screen: Screen, validator: Validator, available: Quantity?) {
    var amount by rememberSaveable(validator.accountId) { mutableStateOf("") }
    val quantity = usableAmount(amount, available)
    Panel {
        HeadingText(t("Selected validator"))
        AccountLine(validator.accountId, name = validator.alias ?: t("Validator"))
        FactRow(t("Total stake"), validator.totalStake.shown().text + " XOR")
        FactRow(t("Self stake"), validator.selfStake.shown().text + " XOR")
        FactRow(t("Lane"), validator.laneId.toString())
        validator.commissionBasisPoints?.let { FactRow(t("Commission"), commissionText(it)) }
        Fact(t("Peer ID"), validator.peerId, isId = true)
        if (validator.acceptsStakeFrom(screen.session.accountId)) {
            AmountField(t("Bond amount"), amount, { amount = it }, balance = available)
            ActionButton(
                screen,
                t("Review stake"),
                Ability.Stake,
                quantity?.let {
                    val commission = validator.commissionBasisPoints.takeIf { validator.accountId != screen.session.accountId }
                    WalletAction.Stake(validator.accountId, validator.laneId, it, validator.peerId, commission)
                },
                Modifier.fillMaxWidth(),
            )
        } else {
            HelperText(t("This validator does not take new stake now."))
        }
    }
}
