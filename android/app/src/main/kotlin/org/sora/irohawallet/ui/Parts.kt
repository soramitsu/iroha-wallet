package org.sora.irohawallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.FeeKind
import org.sora.irohawallet.core.FeeLine
import org.sora.irohawallet.core.LoadModel
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.XOR_SCALE
import org.sora.irohawallet.core.amountProblem
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.CrestSize
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.TOUCH_TARGET
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

/** IDs and hashes: a fixed-width face that breaks anywhere. */
val monoStyle: TextStyle = WalletType.body.text.copy(fontFamily = FontFamily.Monospace, fontSize = WalletType.label.text.fontSize)

@Composable
fun MonoText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = WalletColor.text.color, style = monoStyle)
}

/** A label above its value, for reviews and details. */
@Composable
fun Fact(label: String, value: String, modifier: Modifier = Modifier, isId: Boolean = false) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LabelText(label)
        if (isId) MonoText(value) else BodyText(value, color = WalletColor.textStrong.color, style = WalletType.strong.text)
    }
}

/** A short label with its value at the far end, for lists of numbers. A long value goes below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FactRow(label: String, value: String, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.fillMaxWidth().heightIn(min = 28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        BodyText(label, Modifier.padding(end = WalletSpace.x4), color = WalletColor.textMuted.color)
        Text(value, color = WalletColor.textStrong.color, style = WalletType.strong.figures)
    }
}

/** The most that one part of a fee may cost. */
@Composable
fun FeeRow(fee: FeeLine) {
    val label = when (fee.kind) {
        FeeKind.Network -> t("Maximum network fee")
        FeeKind.Execution -> t("Execution")
    }
    FactRow(label, amountText(fee.maximum, fee.assetId))
}

@Composable
fun RowDivider() = HorizontalDivider(color = WalletColor.border.color)

@Composable
fun LoadingRow(text: String = t("Loading…")) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = WalletSpace.x3),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), color = WalletColor.accent.color, strokeWidth = 2.dp)
        HelperText(text)
    }
}

/** Says that a list is empty. [icon] is for a card that holds nothing else, [action] for the way out of it. */
@Composable
fun EmptyNote(title: String, detail: String? = null, icon: WalletIcon? = null, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = WalletSpace.x4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (icon == null) WalletSpace.x1 else WalletSpace.x2),
    ) {
        if (icon != null) {
            Box(Modifier.clip(RoundedCornerShape(14.dp)).background(WalletColor.accentSoft.color).padding(14.dp)) {
                LineIcon(icon, WalletColor.accentStrong.color, size = 24.dp)
            }
        }
        Text(title, color = WalletColor.textStrong.color, style = WalletType.strong.text, textAlign = TextAlign.Center)
        if (detail != null) {
            Text(detail, color = WalletColor.textMuted.color, style = WalletType.body.text, textAlign = TextAlign.Center)
        }
        action?.invoke()
    }
}

@Composable
fun ErrorNotice(error: WalletError, title: String? = null, onRetry: (() -> Unit)? = null) {
    Notice(
        title = title ?: t("This part is not here because it could not be loaded."),
        body = errorText(error),
        tone = Tone.Danger,
        action = onRetry?.let { { WalletButton(t("Try again"), it, kind = ButtonKind.Ghost) } },
    )
}

/** Why a read of this account brought nothing. An account without funds is shown the way to its first ones. */
@Composable
fun Screen.ReadProblem(error: WalletError, title: String? = null, onRetry: (() -> Unit)? = null) {
    if (error != WalletError.AccountNotOnLedger) return ErrorNotice(error, title, onRetry)
    Notice(t("Your account is not on this network yet"), errorText(error), Tone.Neutral) {
        WalletButton(
            t("Receive funds"),
            { navigator.select(Place.Feature(WalletFeature.Receive)) },
            kind = ButtonKind.Secondary,
            icon = WalletIcon.Receive,
        )
    }
}

/** Shows one read: a spinner at first, then the value, with any later failure above it. */
@Composable
fun <T> Screen.Loaded(model: LoadModel<T>, content: @Composable ColumnScope.(T) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.refreshIfStale(actions.lastWriteAtMs) }
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        state.error?.let { ReadProblem(it, onRetry = model::refresh) }
        val value = state.value
        if (value != null) content(value) else if (state.isLoading) Panel { LoadingRow() }
    }
}

/** An account with its crest, name and ID. The crest is never shown without them. */
@Composable
fun AccountLine(accountId: String, modifier: Modifier = Modifier, name: String? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KamonCrest(accountId, size = CrestSize.Medium)
        Column(Modifier.weight(1f)) {
            if (name != null) {
                Text(name, color = WalletColor.textStrong.color, style = WalletType.strong.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                shortId(accountId),
                color = WalletColor.textMuted.color,
                style = WalletType.body.text,
                maxLines = 1,
                // Where there is less room, the cut in the middle grows and both ends stay.
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
        trailing()
    }
}

/** A tappable line of a list with an arrow at the end. */
@Composable
fun LinkRow(
    title: String,
    detail: String?,
    icon: WalletIcon?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(horizontal = WalletSpace.x4, vertical = WalletSpace.x2),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(WalletColor.surfaceSoft.color),
                contentAlignment = Alignment.Center,
            ) { LineIcon(icon, WalletColor.accentStrong.color, size = 20.dp) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = WalletColor.textStrong.color, style = WalletType.strong.text)
            if (detail != null) HelperText(detail)
        }
        trailing()
        LineIcon(WalletIcon.Chevron, WalletColor.textMuted.color, size = 16.dp)
    }
}

/** Rows that share one panel, edge to edge, with a line between them. */
@Composable
fun <T> ListPanel(items: List<T>, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    Panel(modifier, padding = PaddingValues(0.dp), spacing = 0.dp) {
        items.forEachIndexed { index, item ->
            if (index > 0) RowDivider()
            row(item)
        }
    }
}

@Composable
fun CopyButton(text: String, label: String, modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.Secondary) {
    val copier = rememberCopier()
    WalletButton(
        if (copier.justCopied) t("Copied") else label,
        { copier.copy(text) },
        modifier,
        kind = kind,
        icon = if (copier.justCopied) WalletIcon.Check else WalletIcon.Copy,
    )
}

/** The small arrow at the lower end corner of a crest. */
@Composable
fun DirectionBadge(isIncoming: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .offset(x = 4.dp, y = 4.dp)
            .size(20.dp)
            .clip(CircleShape)
            .background(WalletColor.surfaceRaised.color)
            .padding(2.dp)
            .clip(CircleShape)
            .background(if (isIncoming) WalletColor.successSoft.color else WalletColor.surfaceSoft.color),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(
            if (isIncoming) WalletIcon.Receive else WalletIcon.Send,
            if (isIncoming) WalletColor.success.color else WalletColor.text.color,
            size = 11.dp,
        )
    }
}

@Composable
fun ToolButton(icon: WalletIcon, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, rotation: Float = 0f) {
    Box(
        modifier
            .size(TOUCH_TARGET)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { LineIcon(icon, WalletColor.textStrong.color, Modifier.rotate(rotation)) }
}

/** An amount of one asset, with what is wrong with it said under the field. */
@Composable
fun AmountField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    balance: Quantity? = null,
    assetId: String = XOR_ASSET_ID,
    hint: String? = null,
) {
    val scale = if (assetId == XOR_ASSET_ID) XOR_SCALE else Quantity.MAX_SCALE
    WalletField(
        label,
        value,
        onValueChange,
        modifier,
        hint = hint ?: balance?.let { t("Available: {amount}", "amount" to amountText(it, assetId)) },
        errorText = amountProblem(value, currentLocale, balance, scale)?.let { problemText(it) },
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        trailing = { BodyText(assetName(assetId), color = WalletColor.textMuted.color) },
    )
}

/** The typed amount when it can be used, or null. */
@Composable
@ReadOnlyComposable
fun usableAmount(text: String, balance: Quantity? = null, assetId: String = XOR_ASSET_ID): Quantity? {
    val scale = if (assetId == XOR_ASSET_ID) XOR_SCALE else Quantity.MAX_SCALE
    return if (amountProblem(text, currentLocale, balance, scale) == null) Quantity.parseInput(text, currentLocale) else null
}

/** Opens the review of [action]. It stays off until the action is complete and the network allows it. */
@Composable
fun ActionButton(
    screen: Screen,
    label: String,
    ability: Ability,
    action: WalletAction?,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
) = WalletButton(
    label,
    { action?.let(screen.actions::prepare) },
    modifier,
    kind = kind,
    enabled = action != null && screen.canWrite(ability),
)

/** A small number with its label above, for the top of a screen. */
@Composable
fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LabelText(label)
        Text(value, color = WalletColor.textStrong.color, style = WalletType.heading.figures)
    }
}

/** Figures side by side, or below each other when the window is too narrow for them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Figures(vararg figures: Pair<String, String>) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x5),
        verticalArrangement = Arrangement.spacedBy(WalletSpace.x3),
    ) {
        figures.forEach { (label, value) -> Figure(label, value) }
    }
}
