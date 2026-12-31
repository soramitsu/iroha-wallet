package org.sora.irohawallet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WalletLinkTest {
    private val meeting = MeetingInvite("wonderland.universal:tea-123", "s".repeat(32)).link
    private val pairing = "iroha://connect?sid=${"A".repeat(43)}&node=https%3A%2F%2Ftaira.sora.org&token=${"B".repeat(43)}"

    @Test
    fun `a link goes to its own screen as it was written`() {
        WalletLink.parse(pairing)!!.let {
            assertEquals(WalletLink.Kind.Pairing, it.kind)
            assertEquals(pairing, it.text)
        }
        WalletLink.parse(meeting)!!.let {
            assertEquals(WalletLink.Kind.Meeting, it.kind)
            assertEquals(meeting, it.text)
            assertFalse("the secret stays out of logs", "ssss" in it.toString())
        }
    }

    @Test
    fun `what cannot be read is not filled in`() {
        listOf(
            "iroha://connect", "iroha://connect?", "iroha://connect/x?sid=1", "iroha://connect@evil.example?sid=1",
            "$pairing\nx", "$pairing 花", pairing + "x".repeat(2048),
        ).forEach {
            assertEquals(it.take(80), WalletLink.Kind.Pairing, WalletLink.parse(it)?.kind)
            assertNull(it.take(80), WalletLink.parse(it)?.text)
        }
        listOf("iroha://kaigi/join", "$meeting&x=1", meeting.replace("join", "end"), "$meeting#x").forEach {
            assertEquals(it, WalletLink.Kind.Meeting, WalletLink.parse(it)?.kind)
            assertNull(it, WalletLink.parse(it)?.text)
        }
    }

    @Test
    fun `anything else is not for this wallet`() {
        listOf(null, "", "https://taira.sora.org", "iroha://send?to=x", "IROHA://connect?x=1", "javascript:alert(1)").forEach {
            assertNull(it, WalletLink.parse(it))
        }
    }
}
