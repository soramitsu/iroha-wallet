package org.sora.irohawallet.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletGradient
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletRadius
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType

val TOUCH_TARGET = 48.dp
private val STAGE_BUTTON_HEIGHT = 52.dp
private const val DISABLED_ALPHA = 0.5f
private val STAGE_BUTTON_RADIUS = 16.dp

enum class ButtonKind { Primary, Secondary, Ghost }

/** One Primary per screen. [onStage] gives the taller button that sits on the dawn. */
@Composable
fun WalletButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Primary,
    icon: WalletIcon? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    onStage: Boolean = false,
) {
    val shape = RoundedCornerShape(if (onStage) STAGE_BUTTON_RADIUS else WalletRadius.control)
    val active = enabled && !busy
    val glow = WalletGradient.accent.stops(LocalDarkTheme.current).first()
    val textColor = when {
        !enabled -> WalletColor.textMuted.color
        kind == ButtonKind.Primary -> WalletColor.textOnAccent.color
        kind == ButtonKind.Secondary -> WalletColor.textStrong.color
        else -> WalletColor.textMuted.color
    }
    // A button that cannot be pressed is quiet, but solid: the waves of the dawn never show through its label.
    val quiet = Modifier
        .clip(shape)
        .background(WalletColor.surfaceSoft.color)
        .border(1.dp, WalletColor.border.color, shape)
    val surface = when (kind) {
        ButtonKind.Primary -> if (!enabled) quiet else Modifier
            .then(
                if (active) {
                    Modifier.dropShadow(shape, Shadow(radius = 18.dp, color = glow.copy(alpha = 0.32f), offset = DpOffset(0.dp, 7.dp)))
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(WalletGradient.accent.brush)
        ButtonKind.Secondary -> if (!enabled) quiet else Modifier
            .clip(shape)
            .background(WalletColor.surfaceRaised.color)
            .border(1.dp, WalletColor.border.color, shape)
        ButtonKind.Ghost -> Modifier.clip(shape).alpha(if (enabled) 1f else DISABLED_ALPHA)
    }
    Row(
        modifier
            .then(surface)
            .clickable(enabled = active, role = Role.Button, onClick = onClick)
            .defaultMinSize(TOUCH_TARGET, if (onStage) STAGE_BUTTON_HEIGHT else TOUCH_TARGET)
            .padding(horizontal = if (kind == ButtonKind.Ghost) WalletSpace.x2 else WalletSpace.x4, vertical = WalletSpace.x2),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = textColor, strokeWidth = 2.dp)
        } else if (icon != null) {
            LineIcon(icon, textColor, size = 20.dp)
        }
        Text(
            label,
            color = textColor,
            style = WalletType.strong.text.copy(fontWeight = if (kind == ButtonKind.Primary) FontWeight.Bold else FontWeight.SemiBold),
            textAlign = TextAlign.Center,
        )
    }
}

/** A raised card with one border line and no shadow. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(WalletSpace.x4),
    spacing: Dp = WalletSpace.x3,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(WalletRadius.panel)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(WalletColor.surfaceRaised.color)
            .border(1.dp, WalletColor.border.color, shape)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
fun HeadingText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.semantics { heading() },
        color = WalletColor.textStrong.color,
        style = WalletType.heading.text,
    )
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier, color: Color = WalletColor.text.color, style: TextStyle = WalletType.body.text) {
    Text(text, modifier, color = color, style = style)
}

/** Quiet supporting text. */
@Composable
fun HelperText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text,
        modifier,
        color = WalletColor.textMuted.color,
        style = WalletType.body.text.copy(fontSize = WalletType.label.text.fontSize * 1.1f),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun LabelText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = WalletColor.textMuted.color, style = WalletType.label.text)
}

enum class Tone { Neutral, Success, Warning, Danger }

@Composable
private fun Tone.colors(): Pair<Color, Color> = when (this) {
    Tone.Neutral -> WalletColor.textMuted.color to WalletColor.surfaceSoft.color
    Tone.Success -> WalletColor.success.color to WalletColor.successSoft.color
    Tone.Warning -> WalletColor.warning.color to WalletColor.warningSoft.color
    Tone.Danger -> WalletColor.danger.color to WalletColor.dangerSoft.color
}

@Composable
fun StatusBadge(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Neutral) {
    val (ink, field) = tone.colors()
    Text(
        text,
        modifier
            .clip(CircleShape)
            // The field is a thin tint, so petals would show through the words.
            .background(WalletColor.surface.color)
            .background(field)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        color = ink,
        style = WalletType.label.text,
        maxLines = 1,
    )
}

@Composable
fun Notice(title: String, body: String, tone: Tone, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val (ink, field) = tone.colors()
    val shape = RoundedCornerShape(WalletRadius.control)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(WalletColor.surface.color)
            .background(field)
            .border(BorderStroke(1.dp, ink.copy(alpha = 0.3f)), shape)
            .padding(WalletSpace.x4)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(WalletSpace.x1),
    ) {
        Text(title, color = ink, style = WalletType.strong.text)
        if (body.isNotEmpty()) BodyText(body)
        action?.invoke()
    }
}

/** A labelled text field on the inset surface. */
@Composable
fun WalletField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    errorText: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle = WalletType.body.text,
    isSecret: Boolean = false,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(WalletRadius.control)
    val line = when {
        errorText != null -> WalletColor.danger.color
        focused -> WalletColor.focus.color
        else -> WalletColor.borderStrong.color
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The field itself says its name to a screen reader.
        LabelText(label, Modifier.clearAndSetSemantics { })
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            minLines = minLines,
            keyboardOptions = keyboard,
            visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = textStyle.copy(color = WalletColor.textStrong.color),
            cursorBrush = SolidColor(WalletColor.accent.color),
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    if (errorText != null) error(errorText)
                },
            decorationBox = { inner ->
                Row(
                    Modifier
                        .clip(shape)
                        .background(WalletColor.surfaceInset.color)
                        .border(if (focused) 2.dp else 1.dp, line, shape)
                        .heightIn(min = TOUCH_TARGET)
                        .padding(horizontal = WalletSpace.x3, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2),
                ) {
                    Box(Modifier.weight(1f)) { inner() }
                    trailing?.invoke(this)
                }
            },
        )
        if (errorText != null) {
            Text(errorText, color = WalletColor.danger.color, style = WalletType.label.text)
        } else if (hint != null) {
            HelperText(hint)
        }
    }
}

@Composable
fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(WalletRadius.control)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(WalletColor.surfaceInset.color)
            .border(1.dp, WalletColor.border.color, shape)
            .padding(4.dp)
            .height(IntrinsicSize.Min)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            val inner = RoundedCornerShape(WalletRadius.control - 3.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(inner)
                    .background(if (isSelected) WalletColor.surfaceRaised.color else Color.Transparent)
                    .then(if (isSelected) Modifier.border(1.dp, WalletColor.border.color, inner) else Modifier)
                    .selectable(isSelected, role = Role.Tab) { onSelect(value) }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = WalletSpace.x2, vertical = WalletSpace.x2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (isSelected) WalletColor.accentStrong.color else WalletColor.textMuted.color,
                    style = WalletType.strong.text,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A panel that opens to show the technical part of a screen. */
@Composable
fun Disclosure(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = if (expanded) t("Show less") else t("Technical details")
    Panel(modifier, padding = PaddingValues(0.dp), spacing = 0.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = state }
                .heightIn(min = 52.dp)
                .padding(horizontal = WalletSpace.x4, vertical = WalletSpace.x2),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), color = WalletColor.textStrong.color, style = WalletType.strong.text)
            LineIcon(WalletIcon.Chevron, WalletColor.textMuted.color, Modifier.rotate(if (expanded) -90f else 90f), size = 18.dp)
        }
        if (expanded) {
            Column(
                Modifier.padding(start = WalletSpace.x4, end = WalletSpace.x4, bottom = WalletSpace.x4),
                verticalArrangement = Arrangement.spacedBy(WalletSpace.x3),
                content = content,
            )
        }
    }
}
