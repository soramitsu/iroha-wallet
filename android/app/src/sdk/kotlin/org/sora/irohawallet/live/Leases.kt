package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.json.JsonObject
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletSession

/**
 * Joins a shared SoraCloud lease. The instruction carries a signature of its own over the
 * lease's terms, which the ledger accepts only from the account that signs the transaction.
 *
 * The desktop wallet asks a node for this instruction and refuses it unless it is exactly the
 * one it expects, so this one is made here. The fee is quoted with a placeholder of the same
 * size: the real signature is made only after the terms and the fee were approved.
 */
internal object Leases {
    fun draft(action: WalletAction.JoinCloudLease, session: WalletSession, codec: WalletCodec, key: VaultKey): Drafted {
        // Made first, because the codec also checks every name and amount.
        val signed = codec.leaseProvenance(terms(action))
        val signer = "ed0120${session.publicKeyHex.uppercase()}"
        return Drafted(
            instruction(action, signer, placeholder),
            approved = { listOf(instruction(action, signer, key.requests.sign(signed))) },
        )
    }

    private fun terms(action: WalletAction.JoinCloudLease): JsonObject = json(
        "repo_id" to action.query.repository,
        "revision" to action.query.revision,
        "service_name" to action.serviceName,
        "apartment_name" to null,
        "storage_class" to action.query.storage.name,
        "lease_term_ms" to Public.termMs(action.query),
        "lease_asset_definition_id" to action.assetId,
        "base_fee" to action.fee,
    )

    private fun instruction(action: WalletAction.JoinCloudLease, signer: String, signature: ByteArray): JsonObject = json(
        "JoinSoracloudHfSharedLease" to json(
            "repo_id" to action.query.repository,
            "resolved_revision" to action.query.revision,
            "service_name" to action.serviceName,
            "apartment_name" to null,
            "storage_class" to json("type" to action.query.storage.name, "value" to null),
            "lease_term_ms" to Public.termMs(action.query),
            "lease_asset_definition_id" to action.assetId,
            "base_fee" to action.fee,
            "provenance" to json("signer" to signer, "signature" to signature.toHexString().uppercase()),
        ),
    )

    /** Proves nothing. Iroha does not read a signature of zeros at all. */
    private val placeholder = ByteArray(64) { 1 }
}
