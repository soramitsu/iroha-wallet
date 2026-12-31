package org.sora.irohawallet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VotingTest {
    private val clock = LedgerClock(height = 1_000, timestampMs = 5_000_000, blockTimeMs = 1_000)
    private val window = ProposalWindow(1_051, 8_000, 50, 604_800, titleMaxBytes = 12, questionMaxBytes = 40)

    @Test
    fun `block heights become times`() {
        assertEquals(5_060_000, clock.timeOf(1_060))
        assertEquals(4_990_000, clock.timeOf(990))
    }

    @Test
    fun `a question opens after there was time to sign it`() {
        assertEquals(1_351, Voting.startHeight(window, clock))
        assertEquals("a short range still gets its middle", 1_076, Voting.startHeight(window.copy(latestStart = 1_101), clock))
        assertEquals(1_400, Voting.closingHeight(1_351, 50))
    }

    @Test
    fun `offered lengths are the ones the network allows`() {
        assertEquals(listOf(3_600L, 86_400L, 259_200L, 604_800L), Voting.lengthChoices(window, clock))
        assertEquals(listOf(100L), Voting.lengthChoices(window.copy(longest = 100), clock))
    }

    @Test
    fun `text follows the ledger's own rules`() {
        assertEquals(Voting.TextProblem.Empty, Voting.textProblem("", 12, isMultiline = false))
        assertNull(Voting.textProblem("公園の灯", 12, isMultiline = false))
        assertEquals(Voting.TextProblem.TooLong, Voting.textProblem("公園の灯り", 12, isMultiline = false))
        assertEquals(Voting.TextProblem.Characters, Voting.textProblem("a\nb", 12, isMultiline = false))
        assertNull(Voting.textProblem("a\nb", 12, isMultiline = true))
        assertEquals(Voting.TextProblem.Characters, Voting.textProblem("a\u202Eb", 12, isMultiline = true))
        assertEquals(Voting.TextProblem.Characters, Voting.textProblem("a\tb", 12, isMultiline = true))
    }

    @Test
    fun `a decision always divides the whole amount`() {
        val total = Quantity.require("120.5")
        assertEquals(Quantity.require("20.5") to Quantity.require("100"), splitForBuyer(total, Quantity.require("20.5")))
        assertEquals(Quantity.ZERO to total, splitForBuyer(total, Quantity.ZERO))
        assertNull(splitForBuyer(total, Quantity.require("120.6")))
    }
}
