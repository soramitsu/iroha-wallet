package org.sora.irohawallet

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.ActionOutcome
import org.sora.irohawallet.core.PaymentRequest
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.XOR_ASSET_ID

class SampleWalletServiceTest {
    private val service = SampleWalletService { 1_000_000_000_000 }
    private val session = WalletSession(WalletNetwork.Taira, "testSample", "aa".repeat(32))

    @Test
    fun `made-up data says that it is made up`() = assertTrue(service.isSample)

    @Test
    fun `a sample payment ends in a sample block and in the activity`() = runTest {
        val recipient = service.resolveRecipient(session, "hana@sora")
        val amount = Quantity.require("3.5")
        val review = service.prepare(session, WalletAction.Transfer(recipient, XOR_ASSET_ID, amount))
        assertTrue(service.confirm(review.token) is ActionOutcome.Finalized)
        val first = service.activity(session, null).items.first()
        assertEquals(amount to recipient, first.amount to first.counterparty)
    }

    @Test
    fun `a payment code carries its amount and note`() = runTest {
        val request = PaymentRequest("testSample", XOR_ASSET_ID, Quantity.require("12.25"), "Tea, two cups")
        assertEquals(request, service.readPaymentCode(session, service.paymentCode(session, request)))
        val error = try {
            service.readPaymentCode(session, "https://example.com")
            null
        } catch (cause: WalletException) {
            cause.error
        }
        assertEquals(WalletError.InvalidRecipient, error)
    }
}
