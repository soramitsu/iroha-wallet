package org.sora.irohawallet.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.sora.irohawallet.design.generated.WalletFeature

class NavigatorTest {
    private val navigator = Navigator(listOf(Navigator.HOME))

    @Test
    fun `back leads through the places visited to the wallet`() {
        navigator.select(Place.More)
        navigator.open(WalletFeature.Settings)
        navigator.back()
        assertEquals(Place.More, navigator.current)
        navigator.back()
        assertEquals(Navigator.HOME, navigator.current)
        assertFalse(navigator.canGoBack)
        navigator.back()
        assertEquals(Navigator.HOME, navigator.current)
    }

    @Test
    fun `a place is never twice in the way back`() {
        navigator.open(WalletFeature.Activity)
        navigator.open(WalletFeature.Send)
        navigator.open(WalletFeature.Activity)
        assertEquals(listOf(Navigator.HOME, Place.Feature(WalletFeature.Activity)), navigator.places)
    }

    @Test
    fun `every feature can be named`() {
        WalletFeature.entries.forEach { assertEquals(Place.Feature(it), Place.forKey(it.id)) }
        assertEquals(Place.More, Place.forKey("more"))
        assertNull(Place.forKey("nowhere"))
    }
}
