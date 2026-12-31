package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

/** The real socket code against a small relay on this machine. */
class OkHttpRelaysTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val token = "A".repeat(43)
    private val protocol = "iroha-connect.token.v1." + Base64.getUrlEncoder().withoutPadding().encodeToString(token.toByteArray())
    private val address = URI("http://127.0.0.1:${server.localPort}/v1/connect/ws?sid=s&role=wallet")
    private val relays = OkHttpRelays(OkHttpClient())

    @After
    fun close() = server.close()

    /** Takes one connection, answers its upgrade with [accepted] as the protocol, and goes on with [then]. */
    private fun relay(accepted: (String) -> String = { it }, then: (Socket, DataInputStream) -> Unit) = thread {
        server.accept().use { socket ->
            val input = DataInputStream(socket.getInputStream().buffered())
            val headers = HashMap<String, String>()
            while (true) {
                val line = generateSequence { input.read().takeIf { it >= 0 }?.toChar() }.takeWhile { it != '\n' }.joinToString("").trim()
                if (line.isEmpty()) break
                headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
            }
            val key = headers.getValue("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            val proof = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(key.toByteArray()))
            socket.getOutputStream().write(
                (
                    "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Accept: $proof\r\nSec-WebSocket-Protocol: ${accepted(headers.getValue("sec-websocket-protocol"))}\r\n\r\n"
                    ).toByteArray(),
            )
            then(socket, input)
        }
    }

    @Test
    fun `frames go both ways and the token stays out of the address`() = runBlocking {
        var offered = ""
        var received = ByteArray(0)
        val side = relay({ offered = it; it }) { socket, input ->
            socket.getOutputStream().write(byteArrayOf(0x82.toByte(), 3, 1, 2, 3))
            input.readUnsignedByte()
            val length = input.readUnsignedByte() and 0x7f
            val mask = ByteArray(4).also(input::readFully)
            received = ByteArray(length).also(input::readFully).mapIndexed { at, byte -> (byte.toInt() xor mask[at % 4].toInt()).toByte() }
                .toByteArray()
            // Text is no Connect frame, so it ends the connection.
            socket.getOutputStream().write(byteArrayOf(0x81.toByte(), 1, 'x'.code.toByte()))
        }
        val relay = relays.connect(address, token)
        assertArrayEquals(byteArrayOf(1, 2, 3), relay.frames.receive())
        relay.send(byteArrayOf(9, 8))
        assertNull(relay.frames.receiveCatching().getOrNull())
        side.join(5_000)
        assertEquals(protocol, offered)
        assertArrayEquals(byteArrayOf(9, 8), received)
        relay.close()
    }

    @Test
    fun `a relay that accepts another token is refused`() = runBlocking {
        relay({ "iroha-connect.token.v1.other" }) { _, input -> input.read() }
        val refused = runCatching { relays.connect(address, token) }.exceptionOrNull()
        assertTrue(refused.toString(), (refused as WalletException).error == WalletError.Offline)
    }
}
