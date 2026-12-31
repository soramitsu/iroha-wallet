package org.sora.irohawallet.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import org.sora.irohawallet.design.generated.WalletSpace

/**
 * Buttons side by side, all as tall as the tallest. Where long words or large text need more room than
 * there is, they stand one below the other, so that no word is cut.
 */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, buttons: @Composable () -> Unit) {
    val density = LocalDensity.current
    val plan = remember(density) { ButtonPlan() }
    Layout(buttons, modifier) { measurables, constraints ->
        val gap = WalletSpace.x3.roundToPx()
        val total = constraints.maxWidth
        if (measurables.isEmpty() || !constraints.hasBoundedWidth) {
            val placed = measurables.map { it.measure(Constraints()) }
            return@Layout layout(placed.sumOf { it.width + gap }, placed.maxOfOrNull { it.height } ?: 0) {
                var x = 0
                for (button in placed) {
                    button.placeRelative(x, 0)
                    x += button.width + gap
                }
            }
        }
        val widths = plan.widths(total, measurables.size) {
            buttonWidths(total, gap, measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) })
        }
        if (widths == null) {
            val placed = measurables.map { it.measure(Constraints(minWidth = total, maxWidth = total)) }
            layout(total, placed.sumOf { it.height } + gap * (placed.size - 1)) {
                var y = 0
                for (button in placed) {
                    button.placeRelative(0, y)
                    y += button.height + gap
                }
            }
        } else {
            val height = measurables.zip(widths).maxOf { (button, width) -> button.minIntrinsicHeight(width) }
            val placed = measurables.zip(widths).map { (button, width) -> button.measure(Constraints.fixed(width, height)) }
            layout(total, height) {
                var x = 0
                for (button in placed) {
                    button.placeRelative(x, 0)
                    x += button.width + gap
                }
            }
        }
    }
}

/** Remembers the widths of a row, so that nothing moves under the finger when a label turns to "Copied". */
private class ButtonPlan {
    private var key: Pair<Int, Int>? = null
    private var widths: List<Int>? = null

    fun widths(total: Int, count: Int, plan: () -> List<Int>?): List<Int>? {
        if (key != total to count) {
            widths = plan()
            key = total to count
        }
        return widths
    }
}

/** Equal widths if every label fits, else room by the length of the label, or null if they need a line each. */
internal fun buttonWidths(total: Int, gap: Int, needed: List<Int>): List<Int>? {
    val room = total - gap * (needed.size - 1)
    val share = room / needed.size
    if (needed.all { it <= share }) return needed.map { share }
    val spare = room - needed.sum()
    return if (spare < 0) null else needed.map { it + spare / needed.size }
}
