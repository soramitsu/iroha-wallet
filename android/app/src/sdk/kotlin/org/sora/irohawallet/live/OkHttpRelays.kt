package org.sora.irohawallet.live

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.asWalletError
import java.io.IOException
import java.net.URI
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Relay sockets over OkHttp. The token goes in the protocol header, never in the address. */
internal class OkHttpRelays(client: OkHttpClient) : Relays {
    private val client = client.newBuilder()
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .pingInterval(PING_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    override suspend fun connect(uri: URI, token: String): Relay {
        val protocol = "iroha-connect.token.v1." + Base64.getUrlEncoder().withoutPadding().encodeToString(token.toByteArray())
        val request = Request.Builder().url(uri.toString()).header(PROTOCOL, protocol).build()
        return suspendCancellableCoroutine { continuation ->
            val frames = Channel<ByteArray>(WAITING_FRAMES)
            val socket = client.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        if (response.header(PROTOCOL) != protocol) {
                            webSocket.cancel()
                            fail(IOException("The relay did not accept the wallet's protocol"))
                        } else if (continuation.isActive) {
                            continuation.resume(SocketRelay(webSocket, frames))
                        } else {
                            webSocket.cancel()
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        // An app that sends faster than its requests can be read is cut off.
                        val isKept = bytes.size <= ConnectWire.MAX_FRAME_BYTES && frames.trySend(bytes.toByteArray()).isSuccess
                        if (!isKept) stop(webSocket)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) = stop(webSocket)

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(NORMAL, null)
                        frames.close()
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = fail(t)

                    private fun stop(webSocket: WebSocket) {
                        webSocket.cancel()
                        frames.close()
                    }

                    private fun fail(cause: Throwable) {
                        frames.close()
                        if (continuation.isActive) continuation.resumeWithException(WalletException(cause.asWalletError(), cause))
                    }
                },
            )
            continuation.invokeOnCancellation { socket.cancel() }
        }
    }

    private class SocketRelay(private val socket: WebSocket, override val frames: Channel<ByteArray>) : Relay {
        override fun send(frame: ByteArray) {
            if (!socket.send(frame.toByteString())) throw WalletException(WalletError.Offline)
        }

        override fun close() {
            socket.close(NORMAL, null)
            frames.close()
        }
    }

    private companion object {
        const val PROTOCOL = "Sec-WebSocket-Protocol"
        const val CONNECT_SECONDS = 10L
        const val PING_SECONDS = 30L
        const val WAITING_FRAMES = 32
        const val NORMAL = 1000
    }
}
