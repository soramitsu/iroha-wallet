package org.sora.irohawallet.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ReviewBoundaryTest {
    private val firstQuote = FeeQuote(listOf(FeeLine(FeeKind.Network, XOR_ASSET_ID, Quantity.require("0.01"))), "terms-1")

    private inner class Ledger : ReviewDependencies<String> {
        val calls = mutableListOf<String>()
        var time = 0L
        var quote = firstQuote
        var tokens = 0
        var draftExpiresAt = Long.MAX_VALUE
        var onVerify: suspend () -> Unit = {}
        var onSubmit: suspend () -> Unit = {}
        var verdict: suspend (String) -> LedgerVerdict = { LedgerVerdict.Final(FinalizedAction(it, 7, "block")) }

        override suspend fun prepare(session: WalletSession, action: WalletAction): PreparedAction<String> {
            calls += "prepare"
            return PreparedAction(session, "network", action, "draft", quote, draftExpiresAt)
        }

        override suspend fun verify(prepared: PreparedAction<String>) {
            calls += "verify"
            onVerify()
        }

        override suspend fun quote(prepared: PreparedAction<String>): FeeQuote {
            calls += "quote"
            return quote
        }

        override suspend fun sign(prepared: PreparedAction<String>): SignedAction {
            calls += "sign"
            return SignedAction("hash-1", prepared.draft)
        }

        override suspend fun submit(prepared: PreparedAction<String>, signed: SignedAction) {
            calls += "submit"
            onSubmit()
        }

        override suspend fun verdict(prepared: PreparedAction<String>, hash: String): LedgerVerdict {
            calls += "verdict"
            return verdict(hash)
        }

        override fun now() = time

        override fun newToken() = "token-${++tokens}"
    }

    private val ledger = Ledger()
    private val boundary = ReviewBoundary(ledger)

    private suspend fun errorOf(work: suspend () -> Unit): WalletError? = try {
        work()
        null
    } catch (cause: WalletException) {
        cause.error
    }

    @Test
    fun `the review shows the most that can leave the wallet`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        assertEquals(listOf(Debit(XOR_ASSET_ID, Quantity.require("5.01"))), review.maximumDebits)
        assertEquals(ReviewBoundary.REVIEW_LIFETIME_MS, review.expiresAtMs)
        assertEquals("nothing is signed for a review", listOf("prepare"), ledger.calls)
    }

    @Test
    fun `confirming checks the server and the fee again before the one signature`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        val outcome = boundary.confirm(review.token)
        assertEquals(ActionOutcome.Finalized(FinalizedAction("hash-1", 7, "block")), outcome)
        assertEquals(listOf("prepare", "verify", "quote", "sign", "submit", "verdict"), ledger.calls)
        assertEquals("a later tap gets the same result", outcome, boundary.confirm(review.token))
        assertEquals(1, ledger.calls.count { it == "sign" })
    }

    @Test
    fun `a changed fee needs a new approval`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.quote = FeeQuote(listOf(FeeLine(FeeKind.Network, XOR_ASSET_ID, Quantity.require("0.02"))), "terms-2")
        val outcome = boundary.confirm(review.token) as ActionOutcome.ReviewChanged
        assertEquals("0.02", outcome.review.fees.single().maximum.literal)
        assertTrue("sign" !in ledger.calls)
        assertEquals(WalletError.ReviewMissing, errorOf { boundary.confirm(review.token) })
        assertTrue(boundary.confirm(outcome.review.token) is ActionOutcome.Finalized)
    }

    @Test
    fun `the same amounts under other terms are a changed fee too`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.quote = firstQuote.copy(terms = "terms-2")
        assertTrue(boundary.confirm(review.token) is ActionOutcome.ReviewChanged)
        assertTrue("sign" !in ledger.calls)
    }

    @Test
    fun `an old review cannot be signed`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.time = review.expiresAtMs
        assertEquals(WalletError.ReviewExpired, errorOf { boundary.confirm(review.token) })
        assertTrue("sign" !in ledger.calls)
        ledger.draftExpiresAt = ledger.time
        assertEquals(WalletError.ReviewExpired, errorOf { boundary.prepare(TEST_SESSION, TEST_TRANSFER) })
    }

    @Test
    fun `a review that is cancelled during the check is not signed`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.onVerify = { boundary.cancel(review.token) }
        assertEquals(WalletError.ReviewMissing, errorOf { boundary.confirm(review.token) })
        assertTrue("sign" !in ledger.calls)
    }

    @Test
    fun `a server that fails the check stops the signature`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.onVerify = { throw WalletException(WalletError.EndpointNotVerified(EndpointIdentity.Mismatched)) }
        assertEquals(WalletError.EndpointNotVerified(EndpointIdentity.Mismatched), errorOf { boundary.confirm(review.token) })
        assertTrue("sign" !in ledger.calls)
    }

    @Test
    fun `after a lost answer nothing is sent twice`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.onSubmit = { throw java.io.IOException("connection reset") }
        assertEquals(ActionOutcome.Pending("hash-1"), boundary.confirm(review.token))
        assertEquals("hash-1", boundary.pending(TEST_SESSION)?.hash)
        assertNull("another wallet does not see it", boundary.pending(TEST_SESSION.copy(accountId = "testCarol")))
        boundary.cancel(review.token)
        assertTrue(boundary.confirm(review.token) is ActionOutcome.Finalized)
        assertEquals(1, ledger.calls.count { it == "submit" })
        assertEquals(1, ledger.calls.count { it == "sign" })
        assertNull(boundary.pending(TEST_SESSION))
    }

    @Test
    fun `success needs the block of this very hash`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        ledger.verdict = { LedgerVerdict.Final(FinalizedAction("another-hash", 7, "block")) }
        assertEquals(ActionOutcome.Pending("hash-1"), boundary.confirm(review.token))
        ledger.verdict = { LedgerVerdict.Refused("Not permitted") }
        assertEquals(ActionOutcome.Rejected("hash-1", "Not permitted"), boundary.confirm(review.token))
    }

    @Test
    fun `two taps at once make one signature`() = runTest {
        val review = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        val gate = CompletableDeferred<Unit>()
        ledger.onVerify = { gate.await() }
        val taps = List(2) { async { boundary.confirm(review.token) } }
        gate.complete(Unit)
        assertEquals(1, taps.awaitAll().toSet().size)
        assertEquals(1, ledger.calls.count { it == "sign" })
    }

    @Test
    fun `a new review replaces one that was never sent`() = runTest {
        val first = boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        boundary.prepare(TEST_SESSION, TEST_TRANSFER)
        assertEquals(WalletError.ReviewMissing, errorOf { boundary.confirm(first.token) })
    }

    @Test
    fun `unconfirmed transactions are never forgotten to make room`() = runTest {
        ledger.onSubmit = { throw java.io.IOException("offline") }
        repeat(ReviewBoundary.MAX_RETAINED) {
            boundary.confirm(boundary.prepare(TEST_SESSION, TEST_TRANSFER).token)
        }
        assertEquals(WalletError.TooManyPending, errorOf { boundary.prepare(TEST_SESSION, TEST_TRANSFER) })
        if (boundary.pending(TEST_SESSION) == null) fail("The pending transactions are gone")
    }
}
