package org.sora.irohawallet.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.design.generated.WalletIcon

private val directional = setOf(WalletIcon.Send, WalletIcon.Receive, WalletIcon.Chevron)

/** A line icon. It carries no description: the control or text beside it does. */
@Composable
fun LineIcon(icon: WalletIcon, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val paths = remember(icon) { icon.paths.map { PathParser().parsePathString(it).toPath() } }
    val mirrored = icon in directional && LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size)) {
        val factor = this.size.width / 24
        scale(if (mirrored) -1f else 1f, 1f) {
            scale(factor, Offset.Zero) {
                paths.forEach { drawPath(it, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
        }
    }
}
