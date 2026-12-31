package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.client.RequestSigner
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.sora.irohawallet.TestAccounts
import org.sora.irohawallet.core.WalletNetwork

/**
 * An account name for reads on the JVM. Checking a real account ID needs the native bridge,
 * so tests with one run on a device.
 */
internal const val ALIAS = "first@universal"

/** A signed caller whose signature nothing here checks. */
internal fun caller() = Caller(
    WalletNetwork.Taira,
    NetworkId.parse(FakeNode.hash(0x21)),
    ALIAS,
    RequestSigner { ByteArray(64) { 1 } },
    TestAccounts.first.publicKeyHex.hexToByteArray(),
)
