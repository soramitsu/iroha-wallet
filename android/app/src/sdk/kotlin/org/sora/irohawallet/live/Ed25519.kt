package org.sora.irohawallet.live

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.hyperledger.iroha.sdk.client.RequestSigner
import org.sora.irohawallet.core.SecretVault
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException

/** Ed25519 without the platform's provider, which older Android versions do not have. */
internal object Ed25519 {
    fun publicKey(privateKey: ByteArray): ByteArray =
        Ed25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded

    fun sign(privateKey: ByteArray, message: ByteArray): ByteArray = Ed25519Signer().run {
        init(true, Ed25519PrivateKeyParameters(privateKey, 0))
        update(message, 0, message.size)
        generateSignature()
    }
}

/** A key in the vault. It is read for each signature and cleared right after. */
internal class VaultKey(private val vault: SecretVault, private val publicKeyHex: String) {
    val publicKey: ByteArray get() = publicKeyHex.hexToByteArray()

    /** Signs the exact bytes of a request. */
    val requests = RequestSigner { message -> sign(message) }

    /** Signs a transaction by its hash, as the ledger verifies it. */
    fun signHash(hash: ByteArray): ByteArray {
        require(hash.size == HASH_BYTES) { "A transaction is signed by its 32-byte hash" }
        return sign(hash)
    }

    /** The public half of the second key, which signs messages for apps. */
    fun messagePublicKeyHex(): String =
        vault.use(publicKeyHex) { privateKey -> OffchainKey.derive(privateKey) { Ed25519.publicKey(it).toHexString() } }

    /** Signs a message envelope, only while the second key is still the one the account registered. */
    fun signMessage(envelope: ByteArray, registeredPublicKeyHex: String): ByteArray = vault.use(publicKeyHex) { privateKey ->
        OffchainKey.derive(privateKey) { key ->
            if (Ed25519.publicKey(key).toHexString() != registeredPublicKeyHex) throw WalletException(WalletError.ContextChanged)
            Ed25519.sign(key, envelope)
        }
    }

    private fun sign(message: ByteArray): ByteArray =
        vault.use(publicKeyHex) { privateKey -> Ed25519.sign(privateKey, message) }

    private companion object {
        const val HASH_BYTES = 32
    }
}
