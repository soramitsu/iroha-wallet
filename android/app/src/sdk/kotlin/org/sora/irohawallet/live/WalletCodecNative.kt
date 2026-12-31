package org.sora.irohawallet.live

/**
 * wallet-codec/: the Rust crate that also gives the desktop wallet its instruction bytes.
 * The native side looks this name up, so neither the object nor its method may be renamed.
 */
internal object WalletCodecNative {
    init {
        System.loadLibrary("iroha_wallet_codec")
    }

    /** One request and its answer, both JSON in UTF-8. No key or phrase ever goes in. */
    external fun call(request: ByteArray): ByteArray
}
