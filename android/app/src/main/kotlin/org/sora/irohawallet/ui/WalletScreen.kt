package org.sora.irohawallet.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.sora.irohawallet.core.ActivityModel
import org.sora.irohawallet.core.Direction
import org.sora.irohawallet.core.Holding
import org.sora.irohawallet.core.Movement
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.CrestSize
import org.sora.irohawallet.design.DawnStage
import org.sora.irohawallet.design.Disclosure
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.NARROW_STAGE_HEIGHT
import org.sora.irohawallet.design.NARROW_STAGE_WIDTH
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

@Composable
fun WalletScreen(screen: Screen) {
    val holdings = screen.load("holdings") { screen.service.holdings(screen.session) }
    val state by holdings.state.collectAsStateWithLifecycle()
    LaunchedEffect(holdings) { holdings.refreshIfStale(screen.actions.lastWriteAtMs) }
    val isNew = state.error == WalletError.AccountNotOnLedger
    val primary = state.value?.firstOrNull { it.assetId == XOR_ASSET_ID && it.isGlobal }
    val balance = primary?.quantity ?: Quantity.ZERO.takeIf { state.value != null || isNew }

    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        BalanceStage(screen, balance, state.isLoading, canSend = primary != null && !primary.quantity.isZero)
        if (isNew || state.value?.none { !it.quantity.isZero } == true) NextStep(screen)
        state.error?.takeUnless { isNew }?.let { ErrorNotice(it, t("Balances unavailable"), holdings::refresh) }
        screen.connection.error?.let { ErrorNotice(it, t("Endpoint offline"), screen.app::checkConnection) }
        state.value?.takeIf { it.isNotEmpty() }?.let { AssetList(it) }
        RecentActivity(screen, isNew)
        WalletDetails(screen)
    }
}

/** The balance on the dawn. Narrow stages keep the buttons on the waves, clear of the sun. */
@Composable
private fun BalanceStage(screen: Screen, balance: Quantity?, isLoading: Boolean, canSend: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val isNarrow = maxWidth < NARROW_STAGE_WIDTH
        DawnStage(Modifier.fillMaxWidth().heightIn(min = if (isNarrow) NARROW_STAGE_HEIGHT else 300.dp)) {
            // The stage grows with its content, so large text never runs under the buttons.
            Column(
                Modifier.heightIn(min = if (isNarrow) NARROW_STAGE_HEIGHT else 0.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.padding(WalletSpace.x5)) {
                    BodyText(t("Available balance"), color = WalletColor.textMuted.color, style = WalletType.strong.text)
                    Balance(balance, isLoading)
                    Row(
                        Modifier.padding(top = WalletSpace.x2),
                        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KamonCrest(XOR_ASSET_ID, size = CrestSize.Small)
                        BodyText("XOR", color = WalletColor.textStrong.color, style = WalletType.strong.text)
                    }
                    if (!isNarrow) StageButtons(screen, canSend, Modifier.padding(top = WalletSpace.x5).width(320.dp))
                }
                if (isNarrow) StageButtons(screen, canSend, Modifier.fillMaxWidth().padding(WalletSpace.x4))
            }
        }
    }
}

@Composable
private fun StageButtons(screen: Screen, canSend: Boolean, modifier: Modifier) {
    ButtonRow(modifier) {
        WalletButton(
            t("Send"),
            { screen.navigator.select(Place.Feature(WalletFeature.Send)) },
            icon = WalletIcon.Send,
            enabled = canSend,
            onStage = true,
        )
        WalletButton(
            t("Receive"),
            { screen.navigator.select(Place.Feature(WalletFeature.Receive)) },
            kind = ButtonKind.Secondary,
            icon = WalletIcon.Receive,
            onStage = true,
        )
    }
}

@Composable
private fun Balance(balance: Quantity?, isLoading: Boolean) {
    val shown = balance?.shown()
    val spoken = when {
        shown != null -> "${shown.text} XOR"
        isLoading -> t("Refreshing…")
        else -> t("Balances unavailable")
    }
    val style = WalletType.display.figures
    val text = buildAnnotatedString {
        if (shown == null) {
            append("—")
        } else {
            append(shown.whole)
            withStyle(SpanStyle(color = WalletColor.textMuted.color)) { append(shown.decimals) }
            // Half of a letter's spacing is on each side, so this takes back what the digits beside a mark take away.
            val room = SpanStyle(letterSpacing = style.letterSpacing * -1f)
            marks(shown.text).forEach { addStyle(room, it, it + 1) }
        }
    }
    val length = shown?.text?.length ?: 1
    // The figure keeps its exact digits and gets smaller instead of being cut.
    val size = when {
        length <= 10 -> 46.sp
        length <= 14 -> 38.sp
        length <= 20 -> 28.sp
        else -> 20.sp
    }
    Text(
        text,
        Modifier.padding(top = WalletSpace.x1).clearAndSetSemantics { contentDescription = spoken },
        color = WalletColor.textStrong.color,
        style = style.copy(fontSize = size),
    )
}

/** Where the marks between the digits are. Large digits stand close together, but a comma would touch the next one. */
internal fun marks(amount: String): List<Int> = amount.indices.filter { !amount[it].isDigit() }

@Composable
private fun NextStep(screen: Screen) {
    Panel {
        LabelText(t("Your next step"))
        HeadingText(t("Receive your first funds"))
        BodyText(t("Share this address with the sender. Make sure they use the same network."))
        WalletButton(
            t("Receive funds"),
            { screen.navigator.select(Place.Feature(WalletFeature.Receive)) },
            kind = ButtonKind.Secondary,
            icon = WalletIcon.Receive,
        )
    }
}

@Composable
private fun AssetList(holdings: List<Holding>) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
        HeadingText(t("Assets"))
        ListPanel(holdings) { holding ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = WalletSpace.x4, vertical = WalletSpace.x2),
                horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KamonCrest(holding.assetId)
                Column(Modifier.weight(1f)) {
                    BodyText(assetName(holding.assetId, holding.name), color = WalletColor.textStrong.color, style = WalletType.strong.text)
                    HelperText(if (holding.isGlobal) shortId(holding.assetId) else holding.scope, maxLines = 1)
                }
                Text(
                    holding.quantity.shown().text,
                    color = WalletColor.textStrong.color,
                    style = WalletType.strong.figures,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun RecentActivity(screen: Screen, isNew: Boolean) {
    val model = screen.activityModel()
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.refreshIfStale(screen.actions.lastWriteAtMs) }
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            HeadingText(t("Recent activity"))
            WalletButton(t("View all activity"), { screen.navigator.open(WalletFeature.Activity) }, kind = ButtonKind.Ghost)
        }
        ActivityList(state.items.take(5), state, isNew, model::refresh)
    }
}

@Composable
fun Screen.activityModel(): ActivityModel =
    viewModel(key = "activity/${session.network.id}/${session.publicKeyHex}") { ActivityModel(service, session) }

@Composable
fun ActivityScreen(screen: Screen) {
    val model = screen.activityModel()
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.refreshIfStale(screen.actions.lastWriteAtMs) }
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        ActivityList(state.items, state, isNew = state.error == WalletError.AccountNotOnLedger, onRetry = model::refresh)
        if (state.nextCursor != null) {
            WalletButton(t("Load more"), model::loadMore, Modifier.fillMaxWidth(), ButtonKind.Secondary, busy = state.isLoading)
        }
    }
}

@Composable
private fun ActivityList(
    items: List<Movement>,
    state: ActivityModel.State,
    isNew: Boolean,
    onRetry: () -> Unit,
) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    state.error?.takeUnless { isNew }?.let { ErrorNotice(it, onRetry = onRetry) }
    when {
        items.isNotEmpty() -> ListPanel(items) { movement ->
            ActivityRow(movement, isOpen = movement.id == openId) {
                openId = if (openId == movement.id) null else movement.id
            }
            if (movement.id == openId) MovementDetails(movement)
        }
        state.isLoading -> Panel { LoadingRow(t("Loading activity…")) }
        state.error == null || isNew -> Panel {
            EmptyNote(t("No activity yet. Your transfers will appear here."), icon = WalletIcon.Receive)
        }
    }
}

@Composable
fun ActivityRow(movement: Movement, isOpen: Boolean, onClick: () -> Unit) {
    val isIncoming = movement.direction == Direction.Incoming
    val rejected = movement.succeeded == false
    val title = when {
        rejected -> t("Rejected")
        movement.direction == Direction.Incoming -> t("Received")
        movement.direction == Direction.Outgoing -> t("Sent")
        else -> t("Network activity")
    }
    val hint = if (isOpen) t("Show less") else t("View transaction details")
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = hint, role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp)
            .padding(horizontal = WalletSpace.x4, vertical = WalletSpace.x2),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            val other = movement.counterparty
            if (other != null) {
                KamonCrest(other)
                if (movement.direction != Direction.Self) DirectionBadge(isIncoming, Modifier.align(Alignment.BottomEnd))
            } else {
                LineIcon(WalletIcon.Network, WalletColor.textMuted.color, size = 40.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            BodyText(title, color = WalletColor.textStrong.color, style = WalletType.strong.text)
            Text(
                movement.counterparty?.let(::shortId) ?: assetName(movement.assetId),
                color = WalletColor.textMuted.color,
                style = WalletType.body.text.copy(fontSize = 13.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            movement.amount?.let { amount ->
                // Nothing moved when the ledger rejected it, so there is no sign.
                val sign = when {
                    rejected || movement.direction == Direction.Self || movement.direction == null -> ""
                    isIncoming -> "+"
                    else -> "−"
                }
                Text(
                    sign + amountText(amount, movement.assetId),
                    color = if (isIncoming && !rejected) WalletColor.success.color else WalletColor.textStrong.color,
                    style = WalletType.strong.figures,
                )
            }
            movement.timestampMs?.let {
                Text(ageText(it), color = WalletColor.textMuted.color, style = WalletType.body.text.copy(fontSize = 13.sp))
            }
        }
    }
}

@Composable
private fun MovementDetails(movement: Movement) {
    Column(
        Modifier.fillMaxWidth().padding(start = WalletSpace.x4, end = WalletSpace.x4, bottom = WalletSpace.x4),
        verticalArrangement = Arrangement.spacedBy(WalletSpace.x3),
    ) {
        if (movement.succeeded == false) StatusBadge(t("Nothing moved"), tone = Tone.Danger)
        movement.counterparty?.let {
            Fact(if (movement.direction == Direction.Incoming) t("From") else t("To"), it, isId = true)
        }
        movement.timestampMs?.let { Fact(t("Date"), dateTimeText(it)) }
        Fact(t("Block height"), numberText(movement.blockHeight))
        movement.hash?.let { Fact(t("Transaction ID"), it, isId = true) }
        ButtonRow {
            movement.counterparty?.let {
                CopyButton(it, t("Copy address"))
            }
            movement.hash?.let { CopyButton(it, t("Copy transaction ID")) }
        }
    }
}

@Composable
private fun WalletDetails(screen: Screen) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Disclosure(t("Wallet details"), isOpen, { isOpen = !isOpen }) {
        Fact(t("Account ID"), screen.session.accountId, isId = true)
        Fact(t("Network"), screen.session.network.label)
        CopyButton(screen.session.accountId, t("Copy address"))
    }
}
