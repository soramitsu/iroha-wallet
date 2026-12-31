package org.sora.irohawallet.live

import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.HKDFParameters
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer

/** An account's key for messages, as the ledger has it registered. */
internal data class RegisteredKey(val publicKeyHex: String, val generation: Long)

/**
 * Messages that an app asks for are never signed with the key that moves money. They are
 * signed with a second key, made from the first, over an envelope that no transaction can look
 * like. The derivation and the envelope are those of js/electron/offchainSigningKey.ts.
 */
internal object OffchainKey {
    /** Runs [use] with the private message key, and clears it afterwards. */
    fun <T> derive(accountKey: ByteArray, use: (ByteArray) -> T): T {
        val seed = ByteArray(KEY_BYTES)
        try {
            HKDFBytesGenerator(SHA256Digest()).run {
                init(HKDFParameters(accountKey, null, DERIVATION.toByteArray()))
                generateBytes(seed, 0, seed.size)
            }
            return use(seed)
        } finally {
            seed.fill(0)
        }
    }

    /**
     * The bytes that a message signature covers. They name the network, the account and the
     * registration of the key, so the signature is worth nothing anywhere else.
     */
    fun envelope(networkId: ByteArray, account: ByteArray, generation: Long, purpose: String, message: ByteArray): ByteArray {
        requireReadable(purpose)
        val tag = purpose.toByteArray()
        return ByteArrayOutputStream().run {
            write(DOMAIN)
            write(CONNECT_MESSAGE)
            write(networkId)
            write(number(account.size.toLong(), Int.SIZE_BYTES))
            write(account)
            write(number(generation, Int.SIZE_BYTES))
            write(number(tag.size.toLong(), Int.SIZE_BYTES))
            write(tag)
            write(number(message.size.toLong(), Long.SIZE_BYTES))
            write(message)
            toByteArray()
        }
    }

    /**
     * Refuses a purpose that could stand for something else: the one that signs requests to the
     * network, and any that cannot be read exactly on screen.
     */
    fun requireReadable(purpose: String) {
        val isReadable = purpose.isNotEmpty() && purpose.toByteArray().size <= MAX_PURPOSE_BYTES && purpose.trim() == purpose &&
            Normalizer.isNormalized(purpose, Normalizer.Form.NFC) && purpose.none(::isHidden)
        if (!isReadable) {
            throw ConnectRefusal(UNSUPPORTED, "The wallet signs raw requests only under an exactly displayable domain tag.")
        }
        if (purpose == TORII_REQUEST) {
            throw ConnectRefusal(UNSUPPORTED, "The wallet does not sign raw requests under a reserved Torii domain tag.")
        }
    }

    /** Characters that change what a person reads without being seen. */
    fun isHidden(character: Char): Boolean = when (character.category) {
        CharCategory.CONTROL, CharCategory.FORMAT, CharCategory.SURROGATE,
        CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR,
        -> true
        else -> false
    }

    /** Null when the account has registered no key for messages. */
    suspend fun registered(torii: Torii, accountId: String): RegisteredKey? {
        val json = try {
            torii.read("/v1/accounts/${Torii.encoded(accountId)}/signing-key", maxBytes = MAX_ANSWER_BYTES)
        } catch (cause: WalletException) {
            if ((cause.error as? WalletError.Refused)?.status == NOT_FOUND) return null
            throw cause
        }
        val answer = Answer.of(json, "signing_key").exactly("public_key", "generation")
        val key = PUBLIC_KEY.matchEntire(answer.text("public_key"))?.groupValues?.get(1) ?: invalid("signing_key.public_key")
        // The first key has generation 1, and every change raises it.
        val generation = answer.long("generation").takeIf { it in 1..MAX_GENERATION } ?: invalid("signing_key.generation")
        return RegisteredKey(key.lowercase(), generation)
    }

    private fun number(value: Long, bytes: Int): ByteArray =
        ByteBuffer.allocate(Long.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array().copyOf(bytes)

    private const val DERIVATION = "iroha:wallet:offchain-signing-key:v1"
    private const val TORII_REQUEST = "iroha:torii:canonical-request:v1"
    private const val UNSUPPORTED = "UNSUPPORTED_DOMAIN_TAG"
    private const val CONNECT_MESSAGE = 1
    private const val KEY_BYTES = 32
    private const val MAX_PURPOSE_BYTES = 256
    private const val MAX_ANSWER_BYTES = 1024L
    private const val MAX_GENERATION = 0xffff_ffffL
    private const val NOT_FOUND = 404
    private val DOMAIN = "iroha:offchain:v1\u0000".toByteArray()
    private val PUBLIC_KEY = Regex("ed0120([0-9A-F]{64})")
}
