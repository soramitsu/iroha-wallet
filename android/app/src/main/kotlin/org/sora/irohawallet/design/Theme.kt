package org.sora.irohawallet.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.sora.irohawallet.R
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** One token with a value for each theme, as 0xAARRGGBB. */
@Immutable
data class ThemeColor(val dark: Long, val light: Long) {
    fun value(isDark: Boolean): Color = Color(if (isDark) dark else light)

    val color: Color
        @Composable @ReadOnlyComposable
        get() = value(LocalDarkTheme.current)
}

@Immutable
data class ThemeGradient(
    val angle: Int,
    val isRadial: Boolean,
    val dark: List<Long>,
    val light: List<Long>,
) {
    fun stops(isDark: Boolean): List<Color> = (if (isDark) dark else light).map { Color(it) }

    /** A linear brush at the CSS angle: 180 runs top to bottom, 135 to the lower right. */
    fun linear(isDark: Boolean): Brush {
        val colors = stops(isDark)
        return object : ShaderBrush() {
            override fun createShader(size: Size): Shader {
                val radians = Math.toRadians(angle.toDouble())
                val direction = Offset(sin(radians).toFloat(), -cos(radians).toFloat())
                val half = (abs(size.width * direction.x) + abs(size.height * direction.y)) / 2
                val center = Offset(size.width / 2, size.height / 2)
                return LinearGradientShader(center - direction * half, center + direction * half, colors)
            }
        }
    }

    val brush: Brush
        @Composable @ReadOnlyComposable
        get() = linear(LocalDarkTheme.current)
}

@Immutable
data class TypeStyle(val size: Int, val weight: Int, val tracking: Number) {
    val text: TextStyle = TextStyle(
        fontFamily = Sora,
        fontSize = size.sp,
        fontWeight = FontWeight(weight),
        letterSpacing = tracking.toFloat().em,
        lineHeight = when {
            size >= 30 -> 1.15.em
            size >= 19 -> 1.3.em
            else -> 1.5.em
        },
        // Japanese breaks between phrases instead of in the middle of a word.
        lineBreak = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Strict, LineBreak.WordBreak.Phrase),
    )

    /** Digits of one width, so amounts line up. */
    val figures: TextStyle = text.copy(fontFeatureSettings = "tnum")
}

/** Android falls back to its own fonts for the scripts Sora lacks. */
val Sora = FontFamily(
    Font(R.font.sora_regular, FontWeight.Normal),
    Font(R.font.sora_medium, FontWeight.Medium),
    Font(R.font.sora_semibold, FontWeight.SemiBold),
    Font(R.font.sora_bold, FontWeight.Bold),
    Font(R.font.sora_extrabold, FontWeight.ExtraBold),
)

val LocalDarkTheme = staticCompositionLocalOf { false }

/** True when the system asks apps not to animate. */
val LocalReducedMotion = staticCompositionLocalOf { false }

enum class ThemeChoice { System, Light, Dark }

@Composable
fun WalletTheme(
    choice: ThemeChoice,
    copy: Copy,
    reducedMotion: Boolean,
    onTheme: (isDark: Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val isDark = when (choice) {
        ThemeChoice.System -> isSystemInDarkTheme()
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
    }
    LaunchedEffect(isDark) { onTheme(isDark) }
    fun ThemeColor.get() = value(isDark)
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    // Material only supplies sheets, ripples and text selection; everything else reads the tokens.
    val colors = base.copy(
        primary = WalletColor.accent.get(),
        onPrimary = WalletColor.textOnAccent.get(),
        background = WalletColor.background.get(),
        onBackground = WalletColor.text.get(),
        surface = WalletColor.surface.get(),
        onSurface = WalletColor.text.get(),
        surfaceContainerLow = WalletColor.surfaceRaised.get(),
        surfaceContainer = WalletColor.surfaceRaised.get(),
        surfaceContainerHigh = WalletColor.surfaceRaised.get(),
        onSurfaceVariant = WalletColor.textMuted.get(),
        outline = WalletColor.borderStrong.get(),
        scrim = WalletColor.overlay.get().copy(alpha = 1f),
        error = WalletColor.danger.get(),
    )
    CompositionLocalProvider(
        LocalDarkTheme provides isDark,
        LocalReducedMotion provides reducedMotion,
        LocalCopy provides copy,
    ) {
        MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography.copy(bodyLarge = WalletType.body.text), content = content)
    }
}

/** How much of the accent tint a selected place shows, so that its label can still be read. */
const val SELECTED_TINT_ALPHA = 0.72f
