package org.sora.irohawallet.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.design.generated.KamonPetalPaths
import org.sora.irohawallet.design.generated.KamonTone

/** A port of design/kamon.mjs. design/kamon-vectors.json keeps the two equal. */
@Immutable
data class Kamon(
    val tone: KamonTone,
    val petals: Int,
    val shape: String,
    val center: String,
    val frame: String,
) {
    companion object {
        const val XOR_ASSET_DEFINITION_ID = "6TEAJqbb8oEPmLncoNiMRbLEK6tw"
        private val petalChoices = listOf(3, 5, 6, 8)
        private val shapes = listOf("round", "sakura", "diamond", "leaf")
        private val centers = listOf("dot", "ring", "open")
        private val frames = listOf("thin", "thick", "none")

        private fun fnv1a32(id: String): UInt = id.encodeToByteArray().fold(0x811c9dc5u) { hash, byte ->
            (hash xor byte.toUByte().toUInt()) * 0x01000193u
        }

        fun of(id: String): Kamon {
            if (id == XOR_ASSET_DEFINITION_ID) return Kamon(KamonTone.Shu, 5, "sakura", "ring", "thin")
            var state = fnv1a32(id).takeIf { it != 0u } ?: 0x9e3779b9u
            fun <T> pick(choices: List<T>): T {
                // xorshift32
                state = state xor (state shl 13)
                state = state xor (state shr 17)
                state = state xor (state shl 5)
                return choices[(state % choices.size.toUInt()).toInt()]
            }
            return Kamon(pick(KamonTone.entries), pick(petalChoices), pick(shapes), pick(centers), pick(frames))
        }
    }
}

enum class CrestSize(val dp: Dp) { Small(26.dp), Medium(40.dp), Large(56.dp) }

/** A hint of an ID, not proof of it: always show the name or ID beside it. */
@Composable
fun KamonCrest(id: String, modifier: Modifier = Modifier, size: CrestSize = CrestSize.Medium) {
    val kamon = remember(id) { Kamon.of(id) }
    val petal = remember(kamon.shape, kamon.petals) {
        PathParser().parsePathString(KamonPetalPaths.path(kamon.shape, kamon.petals)).toPath()
    }
    val mark = kamon.tone.mark.color
    val field = kamon.tone.field.color
    Canvas(modifier.size(size.dp)) {
        withTransform({
            translate(this.size.width / 2, this.size.height / 2)
            scale(this.size.width / 64, this.size.height / 64, Offset.Zero)
        }) {
            drawCircle(field, 32f, Offset.Zero)
            if (kamon.frame != "none") {
                drawCircle(mark, 28.5f, Offset.Zero, style = Stroke(if (kamon.frame == "thick") 3f else 1.4f))
            }
            val spread = if (kamon.frame == "none") 1.08f else 0.94f
            repeat(kamon.petals) { index ->
                rotate(index * 360f / kamon.petals, Offset.Zero) {
                    scale(spread, Offset.Zero) { drawPath(petal, mark) }
                }
            }
            when (kamon.center) {
                "dot" -> drawCircle(mark, 3.6f, Offset.Zero)
                "ring" -> drawCircle(mark, 3f, Offset.Zero, style = Stroke(1.6f))
            }
        }
    }
}
