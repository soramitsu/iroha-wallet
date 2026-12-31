package org.sora.irohawallet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class QuantityTest {
    @Test
    fun `ledger literals are read exactly`() {
        assertEquals("0.1", Quantity.require("0.1").literal)
        assertEquals("0.3", (Quantity.require("0.1") + Quantity.require("0.2")).literal)
        assertEquals("12480.5075", Quantity.require("12480.507500").literal)
        assertEquals("1000", Quantity.require("1000").literal)
        assertEquals("0.${"0".repeat(27)}1", Quantity.require("0.${"0".repeat(27)}1").literal)
    }

    @Test
    fun `anything else is refused instead of rounded`() {
        listOf("", " 1", "1 ", "+1", "-1", "1e3", "01", ".5", "1.", "1,5", "NaN", "Infinity", "0x10", "1_000", "١")
            .forEach { assertNull("“$it”", Quantity.parse(it)) }
        assertNull("29 decimals", Quantity.parse("0.${"0".repeat(28)}1"))
        assertNull("513 bits", Quantity.of(BigDecimal(java.math.BigInteger.ONE.shiftLeft(512))))
        assertNull("huge exponent", Quantity.parse("9".repeat(201)))
    }

    @Test
    fun `a balance never goes below zero`() {
        assertNull(Quantity.require("1") - Quantity.require("1.000000001"))
        assertEquals(Quantity.ZERO, Quantity.require("1.5") - Quantity.require("1.50"))
    }

    @Test
    fun `typed amounts follow the language and never guess a grouping mark`() {
        assertEquals("1.5", Quantity.parseInput(" 1.5 ", Locale.US)?.literal)
        assertEquals("1.5", Quantity.parseInput("1,5", Locale.GERMANY)?.literal)
        assertEquals("1.5", Quantity.parseInput("1.5", Locale.GERMANY)?.literal)
        assertEquals("12.5", Quantity.parseInput("١٢٫٥", Locale.forLanguageTag("ar"))?.literal)
        assertEquals("150", Quantity.parseInput("１５０", Locale.JAPAN)?.literal)
        assertNull(Quantity.parseInput("1,500", Locale.US))
        assertNull(Quantity.parseInput("1.500,25", Locale.GERMANY))
        assertNull(Quantity.parseInput("1 500", Locale.FRANCE))
    }

    @Test
    fun `display groups the whole part and keeps every decimal`() {
        val shown = DisplayQuantity.of(Quantity.require("1234567.000000001"), Locale.US)
        assertEquals("1,234,567", shown.whole)
        assertEquals(".000000001", shown.decimals)
        assertEquals("1.234.567,5", DisplayQuantity.of(Quantity.require("1234567.5"), Locale.GERMANY).text)
        assertEquals("7", DisplayQuantity.of(Quantity.require("7"), Locale.JAPAN).text)
    }

    @Test
    fun `the send form says what is wrong with an amount`() {
        val balance = Quantity.require("10")
        fun problem(text: String) = amountProblem(text, Locale.US, balance)
        assertNull(problem(""))
        assertNull(problem("10"))
        assertEquals(AmountProblem.NotAnAmount, problem("ten"))
        assertEquals(AmountProblem.Zero, problem("0.0"))
        assertEquals(AmountProblem.TooManyDecimals, problem("0.0000000001"))
        assertEquals(AmountProblem.MoreThanBalance, problem("10.000000001"))
    }

    @Test
    fun `a form is ready only when everything in it can be used`() {
        val form = SendForm("test…", XOR_ASSET_ID, "3")
        val balance = Quantity.require("10")
        assertTrue(form.isReady(Locale.US, balance))
        assertEquals(false, form.copy(recipient = " ").isReady(Locale.US, balance))
        assertEquals(false, form.copy(amount = "11").isReady(Locale.US, balance))
        assertEquals(false, form.copy(assetId = null).isReady(Locale.US, balance))
        val filled = form.filledFrom(PaymentRequest("testOther", amount = Quantity.require("0.5"), note = "Tea"))
        assertEquals(SendForm("testOther", XOR_ASSET_ID, "0.5", "Tea"), filled)
    }

    @Test
    fun `totals are kept apart for each asset`() {
        val fees = listOf(
            FeeLine(FeeKind.Network, XOR_ASSET_ID, Quantity.require("0.01")),
            FeeLine(FeeKind.Execution, "other", Quantity.require("2")),
        )
        assertEquals(
            listOf(Debit(XOR_ASSET_ID, Quantity.require("1.51")), Debit("other", Quantity.require("2"))),
            maximumDebits(Debit(XOR_ASSET_ID, Quantity.require("1.5")), fees),
        )
    }
}
