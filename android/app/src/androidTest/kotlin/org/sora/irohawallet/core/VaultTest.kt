package org.sora.irohawallet.core

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The vault on this device's own Keystore. */
@RunWith(AndroidJUnit4::class)
class VaultTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val vault = KeystoreVault(context)
    private val folder = File(context.noBackupFilesDir, "vault")

    /** Names no real key, so a wallet that is already on this device stays as it is. */
    private val name = "0f".repeat(32)
    private val other = "f0".repeat(32)
    private val secret = ByteArray(32) { (it + 1).toByte() }

    @After
    fun clear() = listOf(name, other).forEach { File(folder, it).delete() }

    private fun refusal(block: () -> Unit): WalletError = assertThrows(WalletException::class.java) { block() }.error

    @Test
    fun aKeyComesBackAndIsClearedAfterUse() {
        vault.store(name, secret)
        assertTrue(vault.contains(name))
        val lent = KeystoreVault(context).use(name) { key ->
            assertArrayEquals(secret, key)
            key
        }
        assertArrayEquals(ByteArray(32), lent)
        assertThrows(IllegalStateException::class.java) { vault.use(name) { error("the work failed") } }
    }

    @Test
    fun theFileHoldsOnlySealedBytes() {
        vault.store(name, secret)
        val first = File(folder, name).readBytes()
        assertEquals("nonce, key and tag", 12 + 32 + 16, first.size)
        assertFalse(first.toHexString().contains(secret.toHexString().take(16)))
        vault.store(name, secret)
        assertFalse("every seal has its own nonce", first.contentEquals(File(folder, name).readBytes()))
        assertEquals(listOf(name), folder.list().orEmpty().filter { it.startsWith(name) })
    }

    @Test
    fun aChangedOrExchangedFileIsRefused() {
        vault.store(name, secret)
        val file = File(folder, name)
        val sealed = file.readBytes()
        File(folder, other).writeBytes(sealed)
        assertEquals("a file belongs to one key", WalletError.VaultUnavailable, refusal { vault.use(other) { } })
        file.writeBytes(sealed.copyOf().also { it[20] = (it[20] + 1).toByte() })
        assertEquals(WalletError.VaultUnavailable, refusal { vault.use(name) { } })
        file.writeBytes(ByteArray(5))
        assertEquals(WalletError.VaultUnavailable, refusal { vault.use(name) { } })
    }

    @Test
    fun aKeyThatIsNotHereIsMissing() {
        assertFalse(vault.contains(name))
        assertEquals(WalletError.KeyMissing, refusal { vault.use(name) { } })
        assertThrows(IllegalArgumentException::class.java) { vault.contains("../settings") }
    }
}
