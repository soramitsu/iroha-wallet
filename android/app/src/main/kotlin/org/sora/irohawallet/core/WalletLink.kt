package org.sora.irohawallet.core

/**
 * An `iroha://` link that another app or a web page opened. It is never trusted: it only
 * brings a person to the right screen with the link filled in, and the screen reads it as if
 * it had been pasted. [text] is null for a link that cannot be read. It is kept out of
 * [toString], because a meeting link holds a secret.
 */
class WalletLink private constructor(val kind: Kind, val text: String?) {
    enum class Kind { Pairing, Meeting }

    override fun toString() = "WalletLink($kind)"

    companion object {
        private const val MAX_LINK = 2048
        private val PAIRING = Regex("iroha://connect\\?[!-~]+")

        /** Null for a link that is not one of this wallet's at all. */
        fun parse(link: String?): WalletLink? = when {
            link == null -> null
            link.startsWith("iroha://connect") ->
                WalletLink(Kind.Pairing, link.takeIf { it.length <= MAX_LINK && PAIRING.matches(it) })
            link.startsWith("iroha://kaigi/") -> WalletLink(Kind.Meeting, MeetingInvite.parse(link)?.link)
            else -> null
        }
    }
}
