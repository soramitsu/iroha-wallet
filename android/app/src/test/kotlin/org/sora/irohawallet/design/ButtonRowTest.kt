package org.sora.irohawallet.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ButtonRowTest {
    @Test
    fun `buttons share a row evenly while every label fits`() {
        assertEquals(listOf(194, 194), buttonWidths(400, 12, listOf(80, 194)))
        assertEquals(listOf(400), buttonWidths(400, 12, listOf(90)))
    }

    @Test
    fun `a long label takes room from a short one`() {
        assertEquals(listOf(269, 119), buttonWidths(400, 12, listOf(250, 100)))
    }

    @Test
    fun `labels that do not fit get a line each`() {
        assertNull(buttonWidths(400, 12, listOf(250, 139)))
        assertNull(buttonWidths(400, 12, listOf(401)))
    }
}
