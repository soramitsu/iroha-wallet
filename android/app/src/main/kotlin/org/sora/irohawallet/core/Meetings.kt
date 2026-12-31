package org.sora.irohawallet.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * What a meeting link holds: the call, and the secret that opens the host's sealed offer.
 * Whoever has the link can join, so the secret is never logged and never sent to the ledger.
 */
class MeetingInvite(val callId: String, val secret: String) {
    val link: String get() = "iroha://kaigi/join?call=${URLEncoder.encode(callId, "UTF-8")}&secret=$secret"

    override fun equals(other: Any?) = other is MeetingInvite && other.callId == callId && other.secret == secret
    override fun hashCode() = 31 * callId.hashCode() + secret.hashCode()
    override fun toString() = "MeetingInvite($callId)"

    companion object {
        const val SECRET_BYTES = 24
        private const val MAX_LINK = 2048
        private val CALL = Regex("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?:[^\\s@#\$:]+")
        private val SECRET = Regex("[A-Za-z0-9_-]{32}")
        private val PAGES = setOf("http", "https", "iroha-app", "file")

        /** A link of any of the four apps, with the call and the secret exactly once. Null for anything else. */
        fun parse(text: String): MeetingInvite? {
            val typed = text.trim()
            if (typed.length > MAX_LINK) return null
            val route = typed.removePrefix("#")
            if (route.startsWith(ROUTE)) return fields(route.removePrefix(ROUTE))
            val uri = try {
                URI(typed)
            } catch (_: URISyntaxException) {
                return null
            }
            if (uri.rawUserInfo != null) return null
            val isDeepLink = uri.scheme == "iroha" && uri.rawAuthority == "kaigi" && uri.rawPath == "/join" && uri.rawFragment == null
            if (isDeepLink) return fields(uri.rawQuery ?: return null)
            val fragment = uri.rawFragment
            if (uri.scheme !in PAGES || uri.rawQuery != null || fragment == null || !fragment.startsWith(ROUTE)) return null
            return fields(fragment.removePrefix(ROUTE))
        }

        private fun fields(query: String): MeetingInvite? {
            if ('#' in query) return null
            val fields = query.split('&').map { it.substringBefore('=') to it.substringAfter('=', "") }
            if (fields.size != 2 || fields.mapTo(HashSet()) { it.first } != setOf("call", "secret")) return null
            val call = try {
                URLDecoder.decode(fields.first { it.first == "call" }.second, "UTF-8")
            } catch (_: IllegalArgumentException) {
                return null
            }
            val secret = fields.first { it.first == "secret" }.second
            return if (isCallId(call) && SECRET.matches(secret)) MeetingInvite(call, secret) else null
        }

        fun isCallId(text: String): Boolean =
            CALL.matches(text) && java.text.Normalizer.isNormalized(text, java.text.Normalizer.Form.NFC)

        private const val ROUTE = "/kaigi?"
    }
}

/** What a host decides. [offer] is the description that the call page made. */
class MeetingPlan(val title: String, val hostName: String, val startsAtMs: Long, val offer: String)

/** A host's meeting. The keys open the answers of guests, and only this app has them. */
class HostedMeeting(
    val invite: MeetingInvite,
    val plan: MeetingPlan,
    val createdAtMs: Long,
    val publicKey: String,
    val privateKey: String,
) {
    /** The ledger ends every call this long after it was made, whenever it starts. */
    val expiresAtMs: Long get() = createdAtMs + LIFETIME_MS

    private companion object {
        const val LIFETIME_MS = 24 * 60 * 60_000L
    }
}

/** A meeting as a guest finds it, with the host's offer already opened. */
data class Meeting(
    val callId: String,
    val title: String?,
    val hostAccountId: String,
    val hostName: String,
    val hostPublicKey: String,
    val offer: String,
    val startsAtMs: Long,
    val expiresAtMs: Long,
    val isLive: Boolean,
)

/** A guest's answer that only the host can open. [id] is the transaction it came with. */
data class MeetingAnswer(val id: String, val accountId: String, val name: String, val answer: String, val createdAtMs: Long)

data class MeetingAnswers(val items: List<MeetingAnswer>, val cursor: String?)
