package org.sora.irohawallet.core

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.text
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.NamedParameterSpec

class Bip39Test {
    private val bip39 = Bip39(TestResources.words())
    private val vectors = TestResources.vectors("account-vectors").map { it.jsonObject }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun `a phrase gives the private key that the JS wallet derives`() {
        assertEquals(true, vectors.isNotEmpty())
        vectors.forEach { assertEquals(it.text("seedHex").lowercase(), bip39.privateKey(it.text("phrase")).hex()) }
    }

    /** The JDK makes an Ed25519 key from the first 32 random bytes, which are the vector's here. */
    @Test
    fun `that private key has the public key of the JS wallet`() {
        vectors.forEach { vector ->
            val seed = bip39.privateKey(vector.text("phrase"))
            val fixed = object : SecureRandom() {
                override fun nextBytes(bytes: ByteArray) = seed.copyInto(bytes).let {}
            }
            val pair = KeyPairGenerator.getInstance("Ed25519").apply { initialize(NamedParameterSpec.ED25519, fixed) }.generateKeyPair()
            assertEquals(vector.text("publicKeyHex").lowercase(), pair.public.encoded.takeLast(32).toByteArray().hex())
        }
    }

    @Test
    fun `made phrases are valid and different`() {
        listOf(12, 24).forEach { count ->
            val phrase = bip39.generate(count)
            assertEquals(count, phrase.split(' ').size)
            assertNull(bip39.problem(phrase))
            assertNotEquals(phrase, bip39.generate(count))
        }
    }

    @Test
    fun `known entropy gives the standard phrase`() {
        assertEquals("abandon ".repeat(11) + "about", bip39.fromEntropy(ByteArray(16)))
        assertEquals("zoo ".repeat(23) + "vote", bip39.fromEntropy(ByteArray(32) { -1 }))
    }

    @Test
    fun `a damaged phrase is refused with its reason`() {
        assertEquals(PhraseProblem.WordCount, bip39.problem("abandon about"))
        assertEquals(PhraseProblem.UnknownWord, bip39.problem("abandon ".repeat(11) + "sakura"))
        assertEquals(PhraseProblem.Checksum, bip39.problem("abandon ".repeat(12)))
        assertThrows(IllegalArgumentException::class.java) { bip39.privateKey("abandon ".repeat(12)) }
    }

    @Test
    fun `extra spaces and line breaks do not change the key`() {
        val phrase = vectors.first().text("phrase")
        val spaced = "  " + phrase.replace(" ", " \n ") + " "
        assertEquals(bip39.privateKey(phrase).hex(), bip39.privateKey(spaced).hex())
    }
}
