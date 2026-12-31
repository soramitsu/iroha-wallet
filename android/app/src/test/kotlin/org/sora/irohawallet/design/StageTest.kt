package org.sora.irohawallet.design

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.ui.marks

class StageTest {
    private fun stars(width: Float, height: Float = 300f) = StagePlacement.of(Size(width, height)).stars(width, 580f)

    @Test
    fun `no star can stand between the digits of an amount`() {
        assertTrue(stars(380f, 330f).isEmpty())
        assertTrue(stars(579f).isEmpty())
        for (width in listOf(580f, 760f, 1100f, 1600f)) {
            val placement = StagePlacement.of(Size(width, 300f))
            val shown = stars(width)
            assertTrue("$width has some", shown.isNotEmpty())
            for ((at, _) in shown) assertTrue("$width", placement.map(at).x >= width * 0.6f)
        }
    }

    @Test
    fun `the marks of a large amount get room on both sides`() {
        assertEquals(listOf(2, 6), marks("12,480.5075"))
        assertEquals(listOf(1), marks("0.5"))
        assertTrue(marks("830").isEmpty())
        assertTrue("digits of every language", marks("٨٣٠").isEmpty())
    }
}
