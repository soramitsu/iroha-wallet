package org.sora.irohawallet.design

import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletGradient
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** WCAG contrast of the token pairs that the screens really use. */
class ContrastTest {
    private class Rgb(val red: Double, val green: Double, val blue: Double) {
        /** This colour painted over [below] with [alpha]. */
        fun over(below: Rgb, alpha: Double) = Rgb(
            red * alpha + below.red * (1 - alpha),
            green * alpha + below.green * (1 - alpha),
            blue * alpha + below.blue * (1 - alpha),
        )

        val luminance: Double
            get() = 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)

        private fun linear(part: Double) = if (part <= 0.04045) part / 12.92 else ((part + 0.055) / 1.055).pow(2.4)
    }

    private fun rgb(argb: Long) = Rgb((argb shr 16 and 0xFF) / 255.0, (argb shr 8 and 0xFF) / 255.0, (argb and 0xFF) / 255.0)

    private fun alpha(argb: Long) = (argb shr 24 and 0xFF) / 255.0

    private fun ThemeColor.argb(isDark: Boolean) = if (isDark) dark else light

    private fun contrast(first: Rgb, second: Rgb): Double {
        val a = first.luminance
        val b = second.luminance
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    private fun requireContrast(name: String, foreground: Rgb, background: Rgb, least: Double) {
        val found = contrast(foreground, background)
        assertTrue("$name has contrast $found, needs $least", found >= least)
    }

    private fun eachTheme(check: (isDark: Boolean, theme: String) -> Unit) {
        check(true, "dark")
        check(false, "light")
    }

    private val text = mapOf(
        "text" to WalletColor.text,
        "textStrong" to WalletColor.textStrong,
        "textMuted" to WalletColor.textMuted,
        "accentStrong" to WalletColor.accentStrong,
        "success" to WalletColor.success,
        "danger" to WalletColor.danger,
    )

    @Test
    fun `text can be read on every surface`() = eachTheme { isDark, theme ->
        val surfaces = mapOf(
            "background" to WalletColor.background,
            "surface" to WalletColor.surface,
            "surfaceRaised" to WalletColor.surfaceRaised,
            "surfaceInset" to WalletColor.surfaceInset,
        )
        for ((surfaceName, surface) in surfaces) {
            for ((name, color) in text) {
                requireContrast("$theme $name on $surfaceName", rgb(color.argb(isDark)), rgb(surface.argb(isDark)), 4.5)
            }
        }
    }

    @Test
    fun `text outside panels can be read while a petal passes behind it`() = eachTheme { isDark, theme ->
        val petal = WalletColor.petal.argb(isDark)
        val background = rgb(petal).over(rgb(WalletColor.background.argb(isDark)), alpha(petal) * PETAL_LAYER_ALPHA)
        for (name in listOf("text", "textStrong", "textMuted")) {
            requireContrast("$theme $name on a petal", rgb(text.getValue(name).argb(isDark)), background, 4.5)
        }
    }

    @Test
    fun `badges and notices can be read on their tint`() = eachTheme { isDark, theme ->
        val pairs = mapOf(
            "success" to (WalletColor.success to WalletColor.successSoft),
            "warning" to (WalletColor.warning to WalletColor.warningSoft),
            "danger" to (WalletColor.danger to WalletColor.dangerSoft),
        )
        for ((name, pair) in pairs) {
            val tint = pair.second.argb(isDark)
            for (below in listOf(WalletColor.background, WalletColor.surface, WalletColor.surfaceRaised)) {
                val background = rgb(tint).over(rgb(below.argb(isDark)), alpha(tint))
                requireContrast("$theme $name on its tint", rgb(pair.first.argb(isDark)), background, 4.5)
            }
        }
    }

    @Test
    fun `the selected place can be read in the sidebar`() = eachTheme { isDark, theme ->
        val tint = WalletColor.accentSoft.argb(isDark)
        val background = rgb(tint).over(rgb(WalletColor.surface.argb(isDark)), alpha(tint) * SELECTED_TINT_ALPHA)
        requireContrast("$theme selected place", rgb(WalletColor.accentStrong.argb(isDark)), background, 4.5)
    }

    @Test
    fun `the balance can be read on the dawn and labels on red`() = eachTheme { isDark, theme ->
        val stage = if (isDark) WalletGradient.stage.dark else WalletGradient.stage.light
        for (stop in stage) {
            for (color in listOf(WalletColor.textStrong, WalletColor.textMuted)) {
                requireContrast("$theme text on the stage", rgb(color.argb(isDark)), rgb(stop), 4.5)
            }
        }
        for (stop in if (isDark) WalletGradient.accent.dark else WalletGradient.accent.light) {
            requireContrast("$theme button label", rgb(WalletColor.textOnAccent.argb(isDark)), rgb(stop), 4.5)
        }
    }

    @Test
    fun `the focus ring stands out from the field`() = eachTheme { isDark, theme ->
        requireContrast("$theme focus", rgb(WalletColor.focus.argb(isDark)), rgb(WalletColor.surfaceInset.argb(isDark)), 3.0)
    }
}
