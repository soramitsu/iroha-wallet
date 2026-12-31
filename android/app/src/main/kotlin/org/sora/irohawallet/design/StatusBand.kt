package org.sora.irohawallet.design

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/** Covers what scrolls behind the clock and icons at the top, so neither is read through the other. */
fun Modifier.statusBand(statusBars: WindowInsets, color: Color): Modifier = drawWithContent {
    drawContent()
    drawRect(color, size = Size(size.width, statusBars.getTop(this).toFloat()))
}
