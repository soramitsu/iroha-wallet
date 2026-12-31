package org.sora.irohawallet.core

/** XOR's asset definition, the same on both official networks. */
const val XOR_ASSET_ID = "6TEAJqbb8oEPmLncoNiMRbLEK6tw"

/** XOR has nine decimals on TAIRA and MINAMOTO. */
const val XOR_SCALE = 9

/**
 * The two official networks. [chainId] is for display only: signatures bind to the NetworkId
 * that the endpoint proves, never to this text.
 */
enum class WalletNetwork(
    val id: String,
    val label: String,
    val origin: String,
    val chainId: String,
    val addressPrefix: Int,
    val explorer: String,
) {
    Taira(
        id = "taira",
        label = "SORA TAIRA Testnet",
        origin = "https://taira.sora.org",
        chainId = "fc56984b-2be7-431d-840e-21514d1883f0",
        addressPrefix = 369,
        explorer = "https://taira-explorer.sora.org",
    ),
    Minamoto(
        id = "minamoto",
        label = "SORA MINAMOTO",
        origin = "https://minamoto.sora.org",
        chainId = "00000000-0000-0000-0000-000000000000",
        addressPrefix = 753,
        explorer = "https://minamoto-explorer.sora.org",
    ),
    ;

    companion object {
        fun forId(id: String?): WalletNetwork? = entries.firstOrNull { it.id == id }
    }
}

/** Where a network is read from. Only the network's own address may take a write. */
data class Server(val network: WalletNetwork, val origin: String = network.origin) {
    val isOfficial: Boolean get() = origin == network.origin

    companion object {
        private const val MAX_TYPED = 300
        private const val MAX_PORT = 65_535
        private val ORIGIN = Regex(
            "https://([a-z0-9](?:[a-z0-9.-]*[a-z0-9])?)(?::([1-9][0-9]{0,4}))?/?",
            RegexOption.IGNORE_CASE,
        )

        /** The origin of a typed address, or null for anything but a plain HTTPS one. */
        fun parse(network: WalletNetwork, text: String): Server? {
            val typed = text.trim()
            if (typed.length > MAX_TYPED) return null
            val (host, port) = ORIGIN.matchEntire(typed)?.destructured ?: return null
            if (".." in host || (port.isNotEmpty() && port.toInt() > MAX_PORT)) return null
            val suffix = if (port.isEmpty() || port == "443") "" else ":$port"
            return Server(network, "https://${host.lowercase()}$suffix")
        }
    }
}

/** One saved wallet acting on one network through one server. */
data class WalletSession(val server: Server, val accountId: String, val publicKeyHex: String) {
    constructor(network: WalletNetwork, accountId: String, publicKeyHex: String) :
        this(Server(network), accountId, publicKeyHex)

    val network: WalletNetwork get() = server.network

    /** Names what is kept for this session only. */
    val key: String get() = "${network.id}/${server.origin}/$publicKeyHex"
}

/** An ID cut in the middle for places where the whole one is one tap away. */
fun shortId(id: String, head: Int = 8, tail: Int = 6): String =
    if (id.length <= head + tail + 1) id else "${id.take(head)}…${id.takeLast(tail)}"

/** The first [length] units of a typed text, never half of a character. */
fun String.atMost(length: Int): String = take(length).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
