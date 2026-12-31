package org.sora.irohawallet.live

import org.bouncycastle.crypto.agreement.X25519Agreement
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters
import org.bouncycastle.crypto.params.X25519PublicKeyParameters
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonObject
import org.sora.irohawallet.core.HostedMeeting
import org.sora.irohawallet.core.Meeting
import org.sora.irohawallet.core.MeetingAnswer
import org.sora.irohawallet.core.MeetingAnswers
import org.sora.irohawallet.core.MeetingInvite
import org.sora.irohawallet.core.MeetingPlan
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.security.GeneralSecurityException
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Meetings as every Iroha Wallet makes them (js/electron/preload.ts and kaigiCrypto.ts). The
 * ledger sees that a call exists and who joins it. The names and the descriptions of the call
 * itself are sealed: the offer with the secret of the link, an answer with the host's key.
 */
internal object Kaigi {
    fun path(callId: String) = "/v1/kaigi/calls/${Torii.encoded(callId)}"

    /** A new meeting with its own ID, link secret and key. */
    fun host(plan: MeetingPlan, now: Long, random: (Int) -> ByteArray): HostedMeeting {
        val callId = "$DOMAIN:kaigi-${random(CODE_BYTES).toHexString()}"
        val privateKey = X25519PrivateKeyParameters(random(KEY_BYTES), 0)
        return HostedMeeting(
            MeetingInvite(callId, encoded(random(MeetingInvite.SECRET_BYTES))),
            plan,
            now,
            publicKey = encoded(privateKey.generatePublicKey().encoded),
            privateKey = encoded(privateKey.encoded),
        )
    }

    fun start(owner: String, meeting: HostedMeeting, random: (Int) -> ByteArray): Drafted {
        val callId = meeting.invite.callId
        val offer = json(
            "schema" to OFFER,
            "callId" to callId,
            "hostAccountId" to owner,
            "hostDisplayName" to name(meeting.plan.hostName),
            "hostParticipantId" to participantId(meeting.plan.hostName),
            "hostKaigiPublicKeyBase64Url" to meeting.publicKey,
            "createdAtMs" to meeting.createdAtMs,
            "description" to json("type" to "offer", "sdp" to meeting.plan.offer),
        )
        val call = json(
            "schema" to CALL,
            "meetingCode" to callId.substringAfter(':').removePrefix("kaigi-"),
            "live" to true,
            "privacyMode" to "transparent",
            "peerIdentityReveal" to "RevealAfterJoin",
            "encryptedOffer" to KaigiBox.seal(offer, meeting.invite.secret, random),
        )
        return Drafted(
            instruction(
                "CreateKaigi",
                "call" to json(
                    "id" to callId(callId),
                    "host" to owner,
                    "title" to meeting.plan.title.ifEmpty { null },
                    "description" to null,
                    "max_participants" to null,
                    "gas_rate_per_minute" to 0,
                    "metadata" to json("kaigi_call" to call),
                    "scheduled_start_ms" to meeting.plan.startsAtMs,
                    "billing_account" to null,
                    "privacy_mode" to json("mode" to "Transparent", "state" to null),
                    // Guests sign their own join, which only a public room lets them do.
                    "room_policy" to json("policy" to "Public", "state" to null),
                    "relay_manifest" to null,
                ),
            ),
        )
    }

    /** [current] is the meeting as the ledger has it right now. */
    fun join(owner: String, action: WalletAction.JoinMeeting, current: Meeting, now: Long, random: (Int) -> ByteArray): Drafted {
        val callId = action.invite.callId
        if (!current.isLive || now >= current.expiresAtMs) throw WalletException(WalletError.MeetingOver)
        // The answer was made for exactly this offer.
        if (current != action.meeting) throw WalletException(WalletError.ContextChanged)
        val answer = json(
            "schema" to ANSWER,
            "callId" to callId,
            "kind" to "answer",
            "participantAccountId" to owner,
            "participantId" to participantId(action.name),
            "participantName" to name(action.name),
            "walletIdentity" to owner,
            "roomId" to callId,
            "createdAtMs" to now,
            "description" to json("type" to "answer", "sdp" to action.answer),
        )
        val signal = json(
            "schema" to SIGNAL,
            "callId" to callId,
            "signalKind" to "answer",
            "hostAccountId" to current.hostAccountId,
            "participantAccountId" to owner,
            "createdAtMs" to now,
            "encryptedSignal" to KaigiBox.sealFor(answer, current.hostPublicKey, random),
        )
        return Drafted(
            instruction("JoinKaigi", "call_id" to callId(callId), "participant" to owner),
            metadata = json("kaigi_signal" to signal),
        )
    }

    fun end(owner: String, callId: String, view: Json, now: Long): Drafted {
        val call = call(view, callId)
        if (call.text("host_account_id") != owner) throw WalletException(WalletError.ContextChanged)
        if (call.text("status") != "active") throw WalletException(WalletError.MeetingOver)
        return Drafted(instruction("EndKaigi", "call_id" to callId(callId), "ended_at_ms" to now))
    }

    /** A meeting with its offer opened. Fails when the link does not belong to it. */
    fun meeting(view: Json, invite: MeetingInvite, isAccount: (String) -> Boolean): Meeting {
        val call = call(view, invite.callId)
        val meta = call.inner("metadata").exactly("kaigi_call").inner("kaigi_call")
            .exactly("schema", "meetingCode", "live", "privacyMode", "peerIdentityReveal", "encryptedOffer")
        val isCurrent = meta.text("schema") == CALL && meta.flag("live") && meta.text("privacyMode") == "transparent" &&
            meta.text("peerIdentityReveal") == "RevealAfterJoin" &&
            meta.text("meetingCode") == invite.callId.substringAfter(':').removePrefix("kaigi-")
        if (!isCurrent) invalid("kaigi.metadata")
        val offer = Answer.of(KaigiBox.open(meta.inner("encryptedOffer"), invite.secret), "kaigi.offer").exactly(
            "schema", "callId", "hostAccountId", "hostDisplayName", "hostParticipantId", "hostKaigiPublicKeyBase64Url",
            "createdAtMs", "description",
        )
        val host = call.text("host_account_id")
        val description = offer.inner("description").exactly("type", "sdp")
        val isGenuine = offer.text("schema") == OFFER && offer.text("callId") == invite.callId &&
            offer.text("hostAccountId") == host && isAccount(host) && description.text("type") == "offer"
        if (!isGenuine) invalid("kaigi.offer")
        return Meeting(
            callId = invite.callId,
            title = if ("title" in call.names) call.textOrNull("title") else null,
            hostAccountId = host,
            hostName = offer.exact("hostDisplayName"),
            hostPublicKey = encoded(KaigiBox.decoded(offer, "hostKaigiPublicKeyBase64Url", KEY_BYTES)),
            offer = description.text("sdp").ifBlank { invalid("kaigi.offer.sdp") },
            startsAtMs = call.long("scheduled_start_ms"),
            expiresAtMs = call.long("expires_at_ms"),
            isLive = call.text("status") == "active",
        )
    }

    private fun call(view: Json, callId: String): Answer {
        val call = Answer.of(view, "kaigi")
        if (call.text("call_id") != callId) invalid("kaigi.call_id")
        if (call.text("privacy_mode") != "transparent" || call.text("room_policy") != "public") invalid("kaigi.room_policy")
        return call
    }

    /**
     * One page of answers. Anyone in the room can write a signal, so one that cannot be opened,
     * or does not fit its transaction, is left out and never hides the others. Only what the
     * node itself got wrong fails the page.
     */
    fun answers(page: Json, meeting: HostedMeeting, owner: String, isAccount: (String) -> Boolean): MeetingAnswers {
        val answer = Answer.of(page, "kaigi.signals")
        val hasMore = answer.flag("has_more")
        if (hasMore != ("next_cursor" in answer.names)) invalid("kaigi.signals.next_cursor")
        val cursor = if (hasMore) answer.text("next_cursor").takeIf(CURSOR::matches) ?: invalid("kaigi.signals.next_cursor") else null
        val items = answer.rows("items").mapNotNull { item ->
            if (item.text("call_id") != meeting.invite.callId) invalid("kaigi.signals.call_id")
            val id = item.text("entrypoint_hash").takeIf(HASH::matches) ?: invalid("kaigi.signals.entrypoint_hash")
            val signer = item.text("authority").takeIf(isAccount) ?: invalid("kaigi.signals.authority")
            val recordedAt = item.long("timestamp_ms")
            try {
                signal(item, id, signer, recordedAt, meeting, owner)
            } catch (_: WalletException) {
                null
            }
        }
        if (items.distinctBy { it.id }.size != items.size) invalid("kaigi.signals.entrypoint_hash")
        return MeetingAnswers(items.sortedBy { it.createdAtMs }, cursor)
    }

    private fun signal(item: Answer, id: String, signer: String, recordedAt: Long, meeting: HostedMeeting, owner: String): MeetingAnswer? {
        val signal = item.inner("metadata").exactly(
            "schema", "callId", "signalKind", "hostAccountId", "participantAccountId", "createdAtMs", "encryptedSignal",
        )
        val createdAt = item.long("created_at_ms")
        val isOwn = signal.text("schema") == SIGNAL && signal.text("callId") == meeting.invite.callId &&
            item.text("signal_kind") == "answer" && signal.text("signalKind") == "answer" &&
            item.text("host_account_id") == owner && signal.text("hostAccountId") == owner &&
            item.text("participant_account_id") == signer && signal.text("participantAccountId") == signer &&
            signal.long("createdAtMs") == createdAt && createdAt <= recordedAt
        if (!isOwn) return null
        val answer = Answer.of(KaigiBox.openWith(signal.inner("encryptedSignal"), meeting.privateKey), "kaigi.answer").exactly(
            "schema", "callId", "kind", "participantAccountId", "participantId", "participantName", "walletIdentity", "roomId",
            "createdAtMs", "description",
        )
        val description = answer.inner("description").exactly("type", "sdp")
        val isGenuine = answer.text("schema") == ANSWER && answer.text("kind") == "answer" && description.text("type") == "answer" &&
            answer.text("callId") == meeting.invite.callId && answer.text("roomId") == meeting.invite.callId &&
            answer.text("participantAccountId") == signer && answer.text("walletIdentity") == signer && answer.long("createdAtMs") == createdAt
        val sdp = description.text("sdp")
        if (!isGenuine || sdp.isBlank()) return null
        return MeetingAnswer(id, signer, answer.exact("participantName"), sdp, createdAt)
    }

    /** A name as the other apps accept it: not empty, without spaces around it, in one spelling. */
    private fun name(typed: String): String =
        java.text.Normalizer.normalize(typed.trim(), java.text.Normalizer.Form.NFC).ifEmpty { "Guest" }

    private fun Answer.exact(name: String): String = text(name).takeIf {
        it.isNotEmpty() && it.trim() == it && java.text.Normalizer.isNormalized(it, java.text.Normalizer.Form.NFC)
    } ?: invalid("$where.$name")

    /** "Hanako S." as "hanako-s". A name without such letters gives "participant". */
    fun participantId(name: String): String = name.trim().lowercase(Locale.ROOT)
        .map { if (it == '_' || it.isWhitespace()) '-' else it }
        .filter { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        .joinToString("").replace(DASHES, "-").trim('-').ifEmpty { "participant" }

    private fun callId(callId: String): JsonObject =
        json("domain_id" to callId.substringBefore(':'), "call_name" to callId.substringAfter(':'))

    /** A call without a hidden roster has none of the proofs. */
    private fun instruction(name: String, vararg fields: Pair<String, Any?>): JsonObject = json(
        "Kaigi" to json(name to json(*fields, "commitment" to null, "nullifier" to null, "roster_root" to null, "proof" to null)),
    )

    private const val DOMAIN = "kaigi.universal"
    private const val CALL = "iroha-demo-kaigi-call-metadata/v2"
    private const val OFFER = "iroha-demo-kaigi-offer/v2"
    private const val SIGNAL = "iroha-demo-kaigi-chain-signal/v1"
    private const val ANSWER = "iroha-demo-kaigi-answer/v1"
    private const val CODE_BYTES = 8
    private const val KEY_BYTES = 32
    private val DASHES = Regex("-+")
    private val HASH = Regex("[0-9a-f]{64}")
    private val CURSOR = Regex("[A-Za-z0-9_-]{1,1024}")
}

/** AES-256-GCM under a key from the link's secret, or from a one-time X25519 key and the host's. */
internal object KaigiBox {
    fun seal(content: JsonObject, secret: String, random: (Int) -> ByteArray): JsonObject {
        val salt = random(SALT_BYTES)
        return json("schema" to SECRET_BOX, *encrypt(content, key(decoded(secret), salt, SECRET_LINK), salt, random))
    }

    fun open(box: Answer, secret: String): Json {
        box.exactly("schema", "saltBase64Url", "ivBase64Url", "ciphertextBase64Url", "authTagBase64Url")
        if (box.text("schema") != SECRET_BOX) invalid("${box.where}.schema")
        return decrypt(box, key(decoded(secret), decoded(box, "saltBase64Url", SALT_BYTES), SECRET_LINK))
    }

    fun sealFor(content: JsonObject, recipient: String, random: (Int) -> ByteArray): JsonObject {
        val salt = random(SALT_BYTES)
        val once = X25519PrivateKeyParameters(random(KEY_BYTES), 0)
        return json(
            "schema" to SEALED_BOX,
            "ephemeralPublicKeyBase64Url" to encoded(once.generatePublicKey().encoded),
            *encrypt(content, key(shared(once, decoded(recipient)), salt, LINK), salt, random),
        )
    }

    fun openWith(box: Answer, privateKey: String): Json {
        box.exactly("schema", "ephemeralPublicKeyBase64Url", "saltBase64Url", "ivBase64Url", "ciphertextBase64Url", "authTagBase64Url")
        if (box.text("schema") != SEALED_BOX) invalid("${box.where}.schema")
        val secret = shared(X25519PrivateKeyParameters(decoded(privateKey), 0), decoded(box, "ephemeralPublicKeyBase64Url", KEY_BYTES))
        return decrypt(box, key(secret, decoded(box, "saltBase64Url", SALT_BYTES), LINK))
    }

    private fun shared(own: X25519PrivateKeyParameters, other: ByteArray): ByteArray = try {
        ByteArray(KEY_BYTES).also { X25519Agreement().run { init(own); calculateAgreement(X25519PublicKeyParameters(other, 0), it, 0) } }
    } catch (_: IllegalStateException) {
        // A public key that gives everybody the same secret.
        invalid("kaigi.key")
    }

    private fun key(secret: ByteArray, salt: ByteArray, purpose: String) = ByteArray(KEY_BYTES).also {
        HKDFBytesGenerator(SHA256Digest()).run {
            init(HKDFParameters(secret, salt, purpose.toByteArray()))
            generateBytes(it, 0, it.size)
        }
    }

    private fun encrypt(content: JsonObject, key: ByteArray, salt: ByteArray, random: (Int) -> ByteArray): Array<Pair<String, String>> {
        val iv = random(IV_BYTES)
        val sealed = cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(content.toJsonBytes())
        return arrayOf(
            "saltBase64Url" to encoded(salt),
            "ivBase64Url" to encoded(iv),
            "ciphertextBase64Url" to encoded(sealed.copyOf(sealed.size - TAG_BYTES)),
            "authTagBase64Url" to encoded(sealed.copyOfRange(sealed.size - TAG_BYTES, sealed.size)),
        )
    }

    private fun decrypt(box: Answer, key: ByteArray): Json = try {
        val sealed = decoded(box, "ciphertextBase64Url", null) + decoded(box, "authTagBase64Url", TAG_BYTES)
        Json.parse(cipher(Cipher.DECRYPT_MODE, key, decoded(box, "ivBase64Url", IV_BYTES)).doFinal(sealed))
    } catch (cause: GeneralSecurityException) {
        throw WalletException(WalletError.InvalidMeetingLink, cause)
    } catch (_: IllegalArgumentException) {
        invalid(box.where)
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, iv)) }

    /** Base64url in its one canonical spelling. */
    fun decoded(answer: Answer, name: String, size: Int?): ByteArray {
        val text = answer.text(name)
        val bytes = try {
            decoded(text)
        } catch (_: IllegalArgumentException) {
            invalid("${answer.where}.$name")
        }
        if (encoded(bytes) != text || size != null && bytes.size != size) invalid("${answer.where}.$name")
        return bytes
    }

    private fun decoded(text: String): ByteArray = Base64.getUrlDecoder().decode(text)

    private const val SECRET_BOX = "iroha-demo-kaigi-secret-box/v1"
    private const val SEALED_BOX = "iroha-demo-kaigi-sealed-box/v1"
    private const val SECRET_LINK = "iroha-demo-kaigi-secret-link-v1"
    private const val LINK = "iroha-demo-kaigi-link-v1"
    private const val KEY_BYTES = 32
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
}

private fun encoded(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
