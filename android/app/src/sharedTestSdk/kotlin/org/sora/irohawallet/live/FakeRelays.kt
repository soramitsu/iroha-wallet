package org.sora.irohawallet.live

import kotlinx.coroutines.channels.Channel
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.net.URI

/** A relay whose other side is the test. Without a script it cannot be reached. */
internal class FakeRelays(private val script: ((URI, String) -> FakeRelay)? = null) : Relays {
    override suspend fun connect(uri: URI, token: String): Relay =
        (script ?: throw WalletException(WalletError.Offline))(uri, token)
}

internal class FakeRelay : Relay {
    override val frames = Channel<ByteArray>(Channel.UNLIMITED)
    val sent = Channel<ByteArray>(Channel.UNLIMITED)
    @Volatile var isClosed = false

    override fun send(frame: ByteArray) {
        sent.trySend(frame)
    }

    override fun close() {
        isClosed = true
        frames.close()
    }
}
