package org.sora.irohawallet.core

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where private keys live. A key is named by its public key, so one entry serves both networks. */
interface SecretVault {
    /** Throws [WalletError.VaultUnavailable] when the key cannot be stored. */
    fun store(publicKeyHex: String, privateKey: ByteArray)
    fun contains(publicKeyHex: String): Boolean

    /** Lends the private key to [block] and clears it afterwards. */
    fun <T> use(publicKeyHex: String, block: (ByteArray) -> T): T
}

/**
 * Private keys sealed with an AES key that never leaves the Android Keystore and works only
 * while this device is unlocked. The sealed files are in the no-backup folder; without this
 * device's Keystore they are useless.
 */
class KeystoreVault(context: Context) : SecretVault {
    private val folder = File(context.noBackupFilesDir, "vault")

    override fun store(publicKeyHex: String, privateKey: ByteArray) = guarded {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, sealingKey())
            updateAAD(publicKeyHex.toByteArray())
        }
        val sealed = cipher.iv + cipher.doFinal(privateKey)
        folder.mkdirs()
        val target = file(publicKeyHex)
        val draft = File(folder, "${target.name}.new")
        draft.outputStream().use {
            it.write(sealed)
            it.fd.sync()
        }
        if (!draft.renameTo(target)) throw IOException("The key could not be saved")
    }

    override fun contains(publicKeyHex: String): Boolean = file(publicKeyHex).isFile

    override fun <T> use(publicKeyHex: String, block: (ByteArray) -> T): T {
        if (!contains(publicKeyHex)) throw WalletException(WalletError.KeyMissing)
        val privateKey = guarded {
            val sealed = file(publicKeyHex).readBytes()
            if (sealed.size <= IV_BYTES) throw IOException("The sealed key is cut short")
            Cipher.getInstance(TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, sealingKey(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
                updateAAD(publicKeyHex.toByteArray())
                doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
            }
        }
        return try {
            block(privateKey)
        } finally {
            privateKey.fill(0)
        }
    }

    private fun file(publicKeyHex: String): File {
        require(PUBLIC_KEY.matches(publicKeyHex)) { "A vault entry is named by a public key" }
        return File(folder, publicKeyHex)
    }

    @Synchronized
    private fun sealingKey(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // Most devices keep the key in the main secure processor instead.
            }
        }
        return generate(strongBox = false)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            spec.setUnlockedDeviceRequired(true)
            spec.setIsStrongBoxBacked(strongBox)
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec.build())
            generateKey()
        }
    }

    private inline fun <T> guarded(work: () -> T): T = try {
        work()
    } catch (cause: GeneralSecurityException) {
        throw WalletException(WalletError.VaultUnavailable, cause)
    } catch (cause: IOException) {
        throw WalletException(WalletError.VaultUnavailable, cause)
    } catch (cause: ProviderException) {
        throw WalletException(WalletError.VaultUnavailable, cause)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "iroha-wallet-vault-v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        val PUBLIC_KEY = Regex("[0-9a-f]{64}")
    }
}
