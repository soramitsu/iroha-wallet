package org.sora.irohawallet.core

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Reasons a phrase cannot be restored. None of them repeats the phrase. */
enum class PhraseProblem { WordCount, UnknownWord, Checksum }

/**
 * BIP-39 as js/src/utils/mnemonic.ts uses it: the English list, 12 or 24 words, no passphrase,
 * and the first 32 bytes of the seed as the Ed25519 private key.
 */
class Bip39(private val words: List<String>) {
    private val indexes = words.withIndex().associate { (index, word) -> word to index }

    init {
        require(words.size == LIST_SIZE && indexes.size == LIST_SIZE) { "The BIP-39 word list is damaged" }
    }

    fun generate(wordCount: Int = 24, random: SecureRandom = SecureRandom()): String {
        require(wordCount in WORD_COUNTS)
        val entropy = ByteArray(wordCount * BITS_PER_WORD / 33 * 4)
        random.nextBytes(entropy)
        return fromEntropy(entropy).also { entropy.fill(0) }
    }

    fun fromEntropy(entropy: ByteArray): String {
        val checksum = MessageDigest.getInstance("SHA-256").digest(entropy)
        val bits = entropy + checksum
        val count = (entropy.size * 8 + entropy.size / 4) / BITS_PER_WORD
        return (0 until count).joinToString(" ") { word ->
            words[(0 until BITS_PER_WORD).fold(0) { index, bit -> index shl 1 or bits.bit(word * BITS_PER_WORD + bit) }]
        }
    }

    fun problem(phrase: String): PhraseProblem? {
        val parts = normalize(phrase).split(' ')
        if (parts.size !in WORD_COUNTS) return PhraseProblem.WordCount
        val positions = parts.map { indexes[it] ?: return PhraseProblem.UnknownWord }
        val total = parts.size * BITS_PER_WORD
        val entropyBits = total / 33 * 32
        val entropy = ByteArray(entropyBits / 8)
        fun bit(at: Int) = positions[at / BITS_PER_WORD] shr (BITS_PER_WORD - 1 - at % BITS_PER_WORD) and 1
        for (at in 0 until entropyBits) entropy[at / 8] = (entropy[at / 8].toInt() or (bit(at) shl (7 - at % 8))).toByte()
        val checksum = MessageDigest.getInstance("SHA-256").digest(entropy)
        entropy.fill(0)
        return if ((entropyBits until total).all { bit(it) == checksum.bit(it - entropyBits) }) null else PhraseProblem.Checksum
    }

    fun isWord(text: String): Boolean = text in indexes

    /** The Ed25519 private key. The caller clears it. */
    fun privateKey(phrase: String): ByteArray {
        require(problem(phrase) == null) { "The recovery phrase is not valid" }
        val spec = PBEKeySpec(normalize(phrase).toCharArray(), "mnemonic".toByteArray(), ROUNDS, SEED_BITS)
        try {
            val seed = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded
            return seed.copyOf(PRIVATE_KEY_BYTES).also { seed.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        val WORD_COUNTS = setOf(12, 24)
        private const val LIST_SIZE = 2048
        private const val BITS_PER_WORD = 11
        private const val ROUNDS = 2048
        private const val SEED_BITS = 512
        private const val PRIVATE_KEY_BYTES = 32

        fun fromAssets(context: Context): Bip39 = Bip39(
            context.assets.open("bip39-english.txt").bufferedReader().use { it.readLines() }.filter { it.isNotEmpty() },
        )

        fun normalize(phrase: String): String =
            Normalizer.normalize(phrase, Normalizer.Form.NFKD).trim().split(Regex("\\s+")).joinToString(" ")

        private fun ByteArray.bit(at: Int): Int = this[at / 8].toInt() shr (7 - at % 8) and 1
    }
}
