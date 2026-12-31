package org.sora.irohawallet.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.design.generated.DawnStageGeometry
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletGradient
import org.sora.irohawallet.design.generated.WalletMotion
import org.sora.irohawallet.design.generated.WalletRadius
import kotlin.math.max

/** Below this width the buttons rest on the waves and the stage is at least [NARROW_STAGE_HEIGHT] tall. */
val NARROW_STAGE_WIDTH = 580.dp
val NARROW_STAGE_HEIGHT = 330.dp

private const val SUNRISE_DISTANCE = 84f

/** The share of the stage, at its end, that no amount reaches. */
private const val CLEAR_SKY = 0.4f

/** Where the artwork lands: it covers the stage and stays anchored bottom right. */
internal data class StagePlacement(val scale: Float, val left: Float, val top: Float) {
    fun map(point: Offset) = Offset(left + point.x * scale, top + point.y * scale)

    /**
     * The stars on a stage [width] wide. Behind an amount a star reads as a decimal point,
     * so they keep to the end of the stage, and one below [narrow] has none.
     */
    fun stars(width: Float, narrow: Float): List<Pair<Offset, Float>> {
        if (width < narrow) return emptyList()
        return DawnStageGeometry.stars.filter { (at, radius) -> map(at).x - radius * scale >= width * (1 - CLEAR_SKY) }
    }

    companion object {
        fun of(size: Size): StagePlacement {
            val field = DawnStageGeometry.size
            val scale = max(size.width / field.width, size.height / field.height)
            return StagePlacement(scale, size.width - field.width * scale, size.height - field.height * scale)
        }
    }
}

/** The dawn sky behind the balance. The content keeps to the upper start side, clear of the sun. */
@Composable
fun DawnStage(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val isDark = LocalDarkTheme.current
    val still = LocalReducedMotion.current
    var risen by rememberSaveable { mutableStateOf(false) }
    val sunrise = remember { Animatable(if (risen || still) 1f else 0f) }
    LaunchedEffect(Unit) {
        sunrise.animateTo(1f, tween(WalletMotion.sunrise, easing = CubicBezierEasing(0.2f, 0.75f, 0.25f, 1f)))
        risen = true
    }
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val waveFill = WalletColor.waveFill.color
    val waveLine = WalletColor.waveLine.color
    val star = WalletColor.textStrong.color
    val shape = RoundedCornerShape(WalletRadius.stage)
    Box(
        modifier
            .clip(shape)
            .drawWithCache {
                val placement = StagePlacement.of(size)
                val field = DawnStageGeometry.size
                val stars = if (isDark) placement.stars(size.width, NARROW_STAGE_WIDTH.toPx()) else emptyList()
                val sky = WalletGradient.stage.stops(isDark)
                val skyBrush = Brush.verticalGradient(sky, 0f, field.height)
                val center = DawnStageGeometry.sunCenter
                val sunBrush = Brush.verticalGradient(
                    WalletGradient.sun.stops(isDark),
                    center.y - DawnStageGeometry.SUN_RADIUS,
                    center.y + DawnStageGeometry.SUN_RADIUS,
                )
                val glowBrush = Brush.radialGradient(
                    WalletGradient.sunGlow.stops(isDark),
                    center,
                    DawnStageGeometry.GLOW_RADIUS,
                )
                onDrawBehind {
                    scale(if (mirrored) -1f else 1f, 1f) {
                        withTransform({
                            translate(placement.left, placement.top)
                            scale(placement.scale, placement.scale, Offset.Zero)
                        }) {
                            drawRect(skyBrush, Offset.Zero, field)
                            stars.forEach { (at, radius) -> drawCircle(star, radius, at) }
                            translate(top = (1 - sunrise.value) * SUNRISE_DISTANCE) {
                                drawCircle(glowBrush, DawnStageGeometry.GLOW_RADIUS, center, alpha = sunrise.value)
                                drawCircle(sunBrush, DawnStageGeometry.SUN_RADIUS, center, alpha = sunrise.value)
                            }
                            DawnStageGeometry.mist.forEach { bar: Rect ->
                                drawRoundRect(sky.last(), bar.topLeft, bar.size, CornerRadius(bar.height / 2))
                            }
                            DawnStageGeometry.waveCenters.forEach { at ->
                                drawCircle(waveFill, DawnStageGeometry.WAVE_RADIUS, at)
                                DawnStageGeometry.waveRings.forEach { ring ->
                                    drawCircle(waveLine, DawnStageGeometry.WAVE_RADIUS * ring, at, style = Stroke(1.2f))
                                }
                            }
                        }
                    }
                }
            }
            .border(1.dp, WalletColor.border.color, shape),
        content = content,
    )
}
