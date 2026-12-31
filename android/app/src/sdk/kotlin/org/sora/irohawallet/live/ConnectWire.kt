package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.connect.ConnectProtocolException
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException

/** What an app says about itself and what it wants to be allowed to ask for. */
internal class ConnectOpening(val appName: String?, val appUrl: String?, val permissions: ConnectPermissions?)

/** [purposes] are the only ones the app may ask a message signature for. */
internal class ConnectPermissions(val methods: List<String>, val purposes: List<String>) {
    val transactions: Boolean get() = "sign_transaction" in methods
    val messages: Boolean get() = "sign_raw" in methods
}

/**
 * The parts of a Connect frame that the SDK reads past: the app's name and permissions, pings
 * and server events. Every field is its length and then its bytes, all in little endian.
 */
internal object ConnectWire {
    const val MAX_FRAME_BYTES = 512 * 1024

    sealed interface Control {
        class Open(val opening: ConnectOpening) : Control
        class Ping(val nonce: Long) : Control
        data object ServerEvent : Control
        data object Other : Control
    }

    /** Null for an encrypted frame. */
    fun control(frame: ByteArray): Control? {
        val fields = Reader(frame)
        // The session, the direction and the sequence are checked by the SDK.
        repeat(3) { fields.field() }
        val kind = Reader(fields.field()).also { fields.end() }
        val isControl = kind.u32() == CONTROL_FRAME
        val payload = kind.field().also { kind.end() }
        if (!isControl) return null
        val control = Reader(payload)
        val tag = control.u32()
        val body = Reader(control.field()).also { control.end() }
        return when (tag) {
            OPEN -> Control.Open(opening(body))
            PING -> Control.Ping(Reader(body.field()).run { u64().also { end() } }).also { body.end() }
            SERVER_EVENT -> Control.ServerEvent
            else -> Control.Other
        }
    }

    fun pong(sessionId: ByteArray, sequence: Long, nonce: Long): ByteArray {
        val control = u32(PONG) + field(field(u64(nonce)))
        val session = sessionId.fold(ByteArrayOutputStream()) { out, byte -> out.apply { write(field(byteArrayOf(byte))) } }
        return field(session.toByteArray()) + field(u32(WALLET_TO_APP)) + field(u64(sequence)) +
            field(u32(CONTROL_FRAME) + field(control))
    }

    private fun opening(body: Reader): ConnectOpening {
        body.field()
        val app = body.optional()?.let(::Reader)
        val name = app?.text()
        val url = app?.optional()?.let(::text)
        // The icon is named only by its hash, which this app does not load.
        app?.run { optional(); end() }
        body.field()
        val permissions = body.optional()?.let(::Reader)?.run {
            val methods = texts(field(), MAX_METHODS)
            texts(field(), MAX_METHODS)
            val purposes = optional()?.let { texts(it, MAX_PURPOSES) }.orEmpty()
            end()
            ConnectPermissions(methods, purposes)
        }
        body.end()
        return ConnectOpening(name?.let(::shown), url?.let(::shown), permissions)
    }

    /** A name is the app's own claim, so it is kept short and cannot hide or reorder anything. */
    private fun shown(text: String): String? =
        text.filterNot(OffchainKey::isHidden).trim().take(MAX_NAME).ifEmpty { null }

    private fun texts(bytes: ByteArray, limit: Int): List<String> = Reader(bytes).run {
        val count = u64()
        if (count !in 0..limit) broken()
        val found = List(count.toInt()) { text(field()) }
        end()
        if (found.distinct().size != found.size || found.any { it.isEmpty() || it.length > MAX_TEXT || it.any(OffchainKey::isHidden) }) broken()
        found
    }

    private fun text(bytes: ByteArray): String = Reader(bytes).run {
        val text = field()
        end()
        try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(text)).toString()
        } catch (_: CharacterCodingException) {
            broken()
        }
    }

    private class Reader(private val bytes: ByteArray) {
        private var at = 0

        fun u32(): Int = number(Int.SIZE_BYTES).toInt()
        fun u64(): Long = number(Long.SIZE_BYTES)
        fun field(): ByteArray = take(u64())
        fun text(): String = text(field())

        fun optional(): ByteArray? = Reader(field()).run {
            when (take(1)[0].toInt()) {
                0 -> null
                1 -> field()
                else -> broken()
            }.also { end() }
        }

        fun end() {
            if (at != bytes.size) broken()
        }

        private fun number(size: Int): Long =
            ByteBuffer.wrap(take(size.toLong()).copyOf(Long.SIZE_BYTES)).order(ByteOrder.LITTLE_ENDIAN).long

        private fun take(count: Long): ByteArray {
            if (count < 0 || count > bytes.size - at) broken()
            return bytes.copyOfRange(at, at + count.toInt()).also { at += count.toInt() }
        }
    }

    private fun broken(): Nothing = throw ConnectProtocolException("The Connect frame is not well formed")

    private fun u32(value: Int) = ByteBuffer.allocate(Int.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
    private fun u64(value: Long) = ByteBuffer.allocate(Long.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array()
    private fun field(bytes: ByteArray) = u64(bytes.size.toLong()) + bytes

    private const val CONTROL_FRAME = 0
    private const val WALLET_TO_APP = 1
    private const val OPEN = 0
    private const val PING = 4
    private const val PONG = 5
    private const val SERVER_EVENT = 6
    private const val MAX_METHODS = 16
    private const val MAX_PURPOSES = 64
    private const val MAX_TEXT = 256
    private const val MAX_NAME = 80
}
