package org.sora.irohawallet.design

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import org.sora.irohawallet.design.generated.WalletColor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * How strongly petals show. They drift behind the whole page, so they stay faint enough for
 * the text above them to keep its contrast; DesignContrastTest checks this number.
 */
const val PETAL_LAYER_ALPHA = 0.3f

private const val AREA_PER_PETAL = 26_000f
private const val MIN_PETALS = 12
private const val MAX_PETALS = 36
private const val FRAME_NANOS = 1_000_000_000f / 60
private const val DRAW_INTERVAL_NANOS = 1_000_000_000L / 31

private class Petal(random: Random, width: Float, height: Float) {
    var x = random.nextFloat() * width
    var y = random.nextFloat() * height
    val size = 8 + random.nextFloat() * 8
    val fall = 0.4f + random.nextFloat() * 1.2f
    val drift = -0.5f + random.nextFloat()
    var rotation = random.nextFloat() * 360
    val spin = -0.6f + random.nextFloat() * 1.2f
    val sway = 0.5f + random.nextFloat() * 0.8f

    fun advance(frames: Float, width: Float, height: Float, random: Random) {
        y += fall * frames
        x += (drift + sin(y / 40) * sway * 0.3f) * frames
        rotation += spin * frames
        if (y > height + size * 2) {
            y = -size * 2
            x = random.nextFloat() * width
        }
        if (x > width + size) x = -size
        if (x < -size) x = width + size
    }
}

/** The petal every SORA Nexus app draws (iroha_connect_widget/src/sakura.js), one unit in size. */
private fun petalPath() = Path().apply {
    val w = 0.78f
    val h = 1.12f
    moveTo(0f, -h * 0.76f)
    cubicTo(w * 0.22f, -h * 1.02f, w * 0.56f, -h * 0.92f, w * 0.68f, -h * 0.54f)
    cubicTo(w * 0.9f, -h * 0.02f, w * 0.62f, h * 0.46f, w * 0.22f, h * 0.95f)
    cubicTo(w * 0.08f, h * 1.11f, w * 0.03f, h * 1.2f, 0f, h * 1.23f)
    cubicTo(-w * 0.06f, h * 1.16f, -w * 0.16f, h * 1.05f, -w * 0.3f, h * 0.9f)
    cubicTo(-w * 0.74f, h * 0.34f, -w * 0.95f, -h * 0.06f, -w * 0.66f, -h * 0.58f)
    cubicTo(-w * 0.56f, -h * 0.92f, -w * 0.2f, -h * 1.02f, 0f, -h * 0.76f)
    close()
}

/** A slow drift of sakura behind everything; a still frame when motion is reduced. */
@Composable
fun SakuraLayer(modifier: Modifier = Modifier) {
    val still = LocalReducedMotion.current
    val density = LocalDensity.current.density
    val color = WalletColor.petal.color
    val path = remember { petalPath() }
    val random = remember { Random(753) }
    val petals = remember { mutableListOf<Petal>() }
    var frame by remember { mutableLongStateOf(0L) }
    if (!still) {
        // The frame clock stops with the activity, so nothing moves in the background.
        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos { now -> if (now - frame >= DRAW_INTERVAL_NANOS || now < frame) frame = now }
            }
        }
    }
    val lastDrawn = remember { longArrayOf(0L) }
    Canvas(modifier) {
        val width = size.width / density
        val height = size.height / density
        val now = frame
        if (petals.isEmpty()) {
            val count = max(MIN_PETALS, min(MAX_PETALS, (width * height / AREA_PER_PETAL).roundToInt()))
            repeat(count) { petals += Petal(random, width, height) }
        }
        val frames = if (lastDrawn[0] == 0L) 0f else ((now - lastDrawn[0]) / FRAME_NANOS).coerceIn(0f, 6f)
        lastDrawn[0] = now
        petals.forEach { petal ->
            petal.advance(frames, width, height, random)
            withTransform({
                translate(petal.x * density, petal.y * density)
                rotate(petal.rotation, Offset.Zero)
                scale(petal.size * density, petal.size * density, Offset.Zero)
            }) {
                drawPath(path, color, alpha = PETAL_LAYER_ALPHA)
            }
        }
    }
}
