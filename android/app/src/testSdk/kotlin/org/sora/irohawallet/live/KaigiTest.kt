package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonNull
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.json.JsonString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.TestAccounts
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.HostedMeeting
import org.sora.irohawallet.core.Meeting
import org.sora.irohawallet.core.MeetingInvite
import org.sora.irohawallet.core.MeetingPlan
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import java.security.SecureRandom

/** Links and sealed descriptions are the ones the JS wallet's own code makes (kaigi.json). */
class KaigiTest {
    private val vectors = Json.parse(checkNotNull(javaClass.getResource("/kaigi.json")).readBytes()) as JsonObject
    private fun text(name: String) = (vectors[name] as JsonString).value
    private val callId = text("callId")
    private val owner = text("owner")
    private val guest = text("guest")
    private val invite = MeetingInvite(callId, text("secret"))
    private val plan = MeetingPlan("Festival", "Hanako 花子", 1_767_100_300_000, "v=0\r\no=host\r\n")
    private val hosted = HostedMeeting(invite, plan, 1_767_100_000_000, text("publicKey"), text("privateKey"))
    private val random = { size: Int -> ByteArray(size).also(SecureRandom()::nextBytes) }

    private fun call(
        encryptedOffer: Json? = vectors["offer"],
        status: String = "active",
        host: String = owner,
        room: String = "public",
        live: Boolean = true,
        extra: Pair<String, Any?>? = null,
    ): JsonObject {
        val meta = json(
            "schema" to "iroha-demo-kaigi-call-metadata/v2", "meetingCode" to callId.substringAfter("kaigi-"), "live" to live,
            "privacyMode" to "transparent", "peerIdentityReveal" to "RevealAfterJoin", "encryptedOffer" to encryptedOffer,
        )
        return json(
            "call_id" to callId, "privacy_mode" to "transparent", "room_policy" to room, "status" to status,
            "host_account_id" to host, "title" to "Festival", "scheduled_start_ms" to 1_767_100_300_000,
            "expires_at_ms" to 1_767_186_400_000, "metadata" to json(*listOfNotNull("kaigi_call" to meta, extra).toTypedArray()),
        )
    }

    private fun item(
        id: String = "ab".repeat(32),
        signer: String = guest,
        createdAt: Long = 1_767_100_060_000,
        sealed: Json? = vectors["answer"],
        call: String = callId,
        host: String = owner,
        metadata: Json? = null,
    ) = json(
        "entrypoint_hash" to id, "authority" to signer, "timestamp_ms" to 1_767_100_061_000, "call_id" to call,
        "signal_kind" to "answer", "host_account_id" to host, "participant_account_id" to signer, "created_at_ms" to createdAt,
        "metadata" to (metadata ?: json(
            "schema" to "iroha-demo-kaigi-chain-signal/v1", "callId" to call, "signalKind" to "answer", "hostAccountId" to host,
            "participantAccountId" to signer, "createdAtMs" to createdAt, "encryptedSignal" to sealed,
        )),
    )

    private fun page(vararg items: JsonObject) = json("has_more" to false, "items" to JsonArray(items.toList()))
    private fun refusal(work: () -> Unit) = assertThrows(WalletException::class.java) { work() }.error
    private fun answers(page: Json, meeting: HostedMeeting = hosted) = Kaigi.answers(page, meeting, owner) { "@" in it }

    @Test
    fun `a link opens here exactly when it opens in the JS wallet`() {
        for (row in (vectors["links"] as JsonArray).items) {
            val link = ((row as JsonObject)["link"] as JsonString).value
            val expected = (row["invite"] as? JsonArray)?.items?.map { (it as JsonString).value }
            assertEquals(link, expected, MeetingInvite.parse(link)?.let { listOf(it.callId, it.secret) })
        }
        assertEquals(invite, MeetingInvite.parse(" ${invite.link}\n"))
        assertFalse("a log must not give the call away", invite.secret in invite.toString())
    }

    @Test
    fun `the link this app shares is the one the JS wallet makes`() {
        assertEquals(((vectors["links"] as JsonArray).items[0] as JsonObject)["link"], JsonString(invite.link))
    }

    @Test
    fun `a name gives the same participant ID as in the JS wallet`() {
        for (row in (vectors["names"] as JsonArray).items) {
            val (name, id) = (row as JsonArray).items.map { (it as JsonString).value }
            assertEquals(name, id, Kaigi.participantId(name))
        }
    }

    @Test
    fun `an offer that the JS wallet sealed opens with the link`() {
        val meeting = Kaigi.meeting(call(), invite) { true }
        assertEquals("Hanako 花子", meeting.hostName)
        assertEquals("v=0\r\no=host\r\n", meeting.offer)
        assertEquals(text("publicKey"), meeting.hostPublicKey)
        assertEquals("Festival", meeting.title)
        assertTrue(meeting.isLive)
        assertFalse(Kaigi.meeting(call(status = "ended"), invite) { true }.isLive)
    }

    @Test
    fun `a link with another secret does not open the call`() {
        val other = MeetingInvite(callId, "A".repeat(32))
        assertEquals(WalletError.InvalidMeetingLink, refusal { Kaigi.meeting(call(), other) { true } })
    }

    @Test
    fun `a call that is not what its link says is refused`() {
        val views = listOf(
            call(host = guest), call(room = "authenticated"), call(live = false), call(extra = "more" to 1),
            json("call_id" to "kaigi.universal:kaigi-1"),
        )
        for (view in views) assertTrue("$view", refusal { Kaigi.meeting(view, invite) { true } } is WalletError.InvalidResponse)
        assertTrue(refusal { Kaigi.meeting(call(), invite) { false } } is WalletError.InvalidResponse)
    }

    @Test
    fun `an answer that the JS wallet sealed opens with the host's key only`() {
        val answer = answers(page(item())).items.single()
        assertEquals(listOf("Kenji M", guest, "v=0\r\no=guest\r\n"), listOf(answer.name, answer.accountId, answer.answer))
        val stranger = HostedMeeting(invite, plan, hosted.createdAtMs, text("publicKey"), text("wrongKey"))
        assertTrue(answers(page(item()), stranger).items.isEmpty())
    }

    @Test
    fun `a signal nobody can use hides no other answer`() {
        val good = item(id = "cd".repeat(32))
        val useless = listOf(
            item(sealed = json("schema" to "x")), item(host = guest), item(signer = "mallory@universal"),
            item(createdAt = 1_767_100_060_001), item(createdAt = 1_767_100_062_000), item(metadata = JsonNull), item(metadata = json()),
        )
        for (bad in useless) assertEquals("$bad", listOf("cd".repeat(32)), answers(page(bad, good)).items.map { it.id })
    }

    @Test
    fun `what the node itself gets wrong fails the page`() {
        val wrong = listOf(item(call = "a.b:c"), item(id = "AB".repeat(32)), item(signer = "nobody"))
        for (bad in wrong) assertTrue("$bad", refusal { answers(page(bad)) } is WalletError.InvalidResponse)
        assertTrue(refusal { answers(json("has_more" to true, "items" to JsonArray(emptyList()))) } is WalletError.InvalidResponse)
        assertTrue(refusal { answers(page(item(), item())) } is WalletError.InvalidResponse)
    }

    @Test
    fun `a new meeting is one public call that only its link opens`() {
        val meeting = Kaigi.host(plan, 1_767_100_000_000, random)
        assertTrue(meeting.invite.callId.matches(Regex("kaigi\\.universal:kaigi-[0-9a-f]{16}")))
        assertEquals(meeting.invite, MeetingInvite.parse(meeting.invite.link))
        assertNotEquals(meeting.invite.secret, Kaigi.host(plan, 0, random).invite.secret)
        val drafted = Kaigi.start(owner, meeting, random)
        val create = Answer.of(drafted.instructions.single(), "x").inner("Kaigi").inner("CreateKaigi")
        val call = create.inner("call")
        assertEquals("kaigi.universal", call.inner("id").text("domain_id"))
        assertEquals(meeting.invite.callId.substringAfter(':'), call.inner("id").text("call_name"))
        assertEquals("Public", call.inner("room_policy").text("policy"))
        assertEquals("Transparent", call.inner("privacy_mode").text("mode"))
        assertEquals(owner, call.text("host"))
        assertEquals(plan.startsAtMs, call.long("scheduled_start_ms"))
        val public = drafted.instructions.single().toJsonString()
        for (secret in listOf(meeting.invite.secret, meeting.privateKey, plan.hostName, "o=host")) assertFalse(secret in public)

        val view = json(
            "call_id" to meeting.invite.callId, "privacy_mode" to "transparent", "room_policy" to "public", "status" to "active",
            "host_account_id" to owner, "scheduled_start_ms" to plan.startsAtMs, "expires_at_ms" to meeting.expiresAtMs,
            "metadata" to Json.parse(Answer.of(Json.parse(public), "x").inner("Kaigi").inner("CreateKaigi").inner("call").json("metadata").toJsonBytes()),
        )
        val opened = Kaigi.meeting(view, meeting.invite) { true }
        assertEquals(plan.offer, opened.offer)
        assertNull("a call without a title", opened.title)
    }

    private val joining = Kaigi.meeting(call(), invite) { true }
    private val join = WalletAction.JoinMeeting(invite, joining, "Kenji M", "v=0\r\no=guest\r\n")

    @Test
    fun `joining sends an answer that only the host can read`() {
        val now = 1_767_100_060_000
        val drafted = Kaigi.join(guest, join, joining, now, random)
        val body = Answer.of(drafted.instructions.single(), "x").inner("Kaigi").inner("JoinKaigi")
        assertEquals(guest, body.text("participant"))
        val signal = drafted.metadata["kaigi_signal"] as JsonObject
        assertFalse("o=guest" in drafted.metadata.toJsonString())
        assertFalse("Kenji" in drafted.metadata.toJsonString())
        val answer = answers(page(item(metadata = signal))).items.single()
        assertEquals("v=0\r\no=guest\r\n", answer.answer)
        assertEquals("Kenji M", answer.name)
    }

    @Test
    fun `nobody joins a meeting that is over or was changed`() {
        fun joinAt(now: Long, current: Meeting) = refusal { Kaigi.join(guest, join, current, now, random) }
        assertEquals(WalletError.MeetingOver, joinAt(joining.expiresAtMs, joining))
        assertEquals(WalletError.MeetingOver, joinAt(0, joining.copy(isLive = false)))
        assertEquals(WalletError.ContextChanged, joinAt(0, joining.copy(offer = "other")))
    }

    @Test
    fun `only the host ends a meeting that is still going on`() {
        val end = Kaigi.end(owner, callId, call(), 77)
        val body = Answer.of(end.instructions.single(), "x").inner("Kaigi").inner("EndKaigi")
        assertEquals(77L, body.long("ended_at_ms"))
        assertEquals(WalletError.ContextChanged, refusal { Kaigi.end(guest, callId, call(), 77) })
        assertEquals(WalletError.MeetingOver, refusal { Kaigi.end(owner, callId, call(status = "expired"), 77) })
    }

    @Test
    fun `a call is read without a signature and its answers with one`() = runBlocking {
        val path = "/v1/kaigi/calls/$callId"
        val node = FakeNode.honest().json(path, call().toJsonString()).json("$path/signals", page(item()).toJsonString())
        val me = TestAccounts.first
        val vault = MemoryVault().apply { store(me.publicKeyHex, me.seedHex.hexToByteArray()) }
        val service = LiveWalletService(
            node, FakeRelays(), vault, Bip39(TestResources.words()), MemoryPins(), pause = {}, isAccount = { text, _ -> "@" in text },
        )
        val session = WalletSession(WalletNetwork.Taira, owner, me.publicKeyHex)
        assertEquals("Hanako 花子", service.meeting(session, invite).hostName)
        assertTrue(node.requests.last().headers.keys.none { it.startsWith("X-Iroha", true) })
        assertEquals("Kenji M", service.meetingAnswers(session, hosted, null).items.single().name)
        val asked = node.requests.last()
        assertEquals("limit=50", asked.uri.query)
        assertTrue(asked.headers.keys.any { it.equals("X-Iroha-Public-Key", true) })
        val missing = MeetingInvite("kaigi.universal:kaigi-0", invite.secret)
        assertEquals(WalletError.InvalidMeetingLink, assertThrows(WalletException::class.java) { runBlocking { service.meeting(session, missing) } }.error)
    }
}
