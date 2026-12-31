package org.sora.irohawallet.live

import kotlinx.coroutines.CancellationException
import org.hyperledger.iroha.sdk.core.util.HashLiteral
import org.sora.irohawallet.core.FinalizedAction
import org.sora.irohawallet.core.LedgerVerdict
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException

/**
 * Finds out what became of a transaction, by the rules of js/electron/transactionFinality.ts.
 *
 * Success needs all of it: the ledger's own state says Applied, the explorer has this very
 * transaction committed in that block without a rejection, and a second reading of status and
 * block says the same.
 */
internal class Finality(
    private val torii: Torii,
    private val pause: suspend (Long) -> Unit,
    private val now: () -> Long,
) {
    private class Status(val kind: String, val block: Long?)
    private data class Block(val height: Long, val hash: String, val transactionsHash: String?, val total: Long, val createdAt: String)

    /** Throws [WalletError.TimedOut] when the ledger has not decided within [patienceMs]. */
    suspend fun verdict(caller: Caller, hash: String, patienceMs: Long = PATIENCE_MS): LedgerVerdict {
        val deadline = now() + patienceMs
        while (true) {
            // A read that fails proves nothing either way, so it is simply tried again.
            val verdict = try {
                check(caller, hash)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: WalletException) {
                if (cause.error is WalletError.InvalidResponse) throw cause
                null
            }
            if (verdict != null) return verdict
            if (now() >= deadline) throw WalletException(WalletError.TimedOut)
            pause(INTERVAL_MS)
        }
    }

    private suspend fun check(caller: Caller, hash: String): LedgerVerdict? {
        val first = status(hash) ?: return null
        if (first.kind in FAILURES) return LedgerVerdict.Refused(rejection(caller, hash))
        if (first.kind != APPLIED) return null
        val height = first.block ?: invalid("status.block_height")

        requireCommitted(caller, hash, height)
        val block = block(caller, height)
        if (block.height != height || block.total < 1 || block.transactionsHash == null) invalid("block")

        val second = status(hash) ?: return null
        if (second.kind in FAILURES) return LedgerVerdict.Refused(rejection(caller, hash))
        if (second.kind != APPLIED) return null
        if (second.block != height || block(caller, height) != block) invalid("block changed")
        return LedgerVerdict.Final(FinalizedAction(hash, height, block.hash))
    }

    private suspend fun status(hash: String): Status? {
        val json = try {
            torii.read("/v1/pipeline/transactions/status", listOf("hash" to hash, "scope" to "global"))
        } catch (cause: WalletException) {
            if ((cause.error as? WalletError.Refused)?.status == NOT_FOUND) return null
            throw cause
        }
        val answer = Answer.of(json, "status").exactly("hash", "status", "scope", "resolved_from")
        if (answer.text("hash") != hash || answer.text("scope") != "global") invalid("status")
        val source = answer.text("resolved_from")
        if (source !in SOURCES) invalid("status.resolved_from")
        val status = answer.inner("status")
        val block = if ("block_height" in status.names) status.long("block_height") else null
        val kind = status.text("kind")
        if (kind !in KINDS || (status.names - "block_height") != setOf("kind")) invalid("status.kind")
        // Only the ledger's state, not a queue or cache, may say that it was applied.
        if (kind == APPLIED && (source != "state" || block == null || block < 1)) invalid("status.resolved_from")
        return Status(kind, block)
    }

    private suspend fun requireCommitted(caller: Caller, hash: String, height: Long) {
        val transaction = transaction(caller, hash)
        val isThisOne = digest(transaction.text("hash"), "transaction.hash") == hash && transaction.long("block") == height
        val isSuccess = transaction.text("status") == "Committed" && transaction.innerOrNull("rejection_reason") == null
        if (!isThisOne || !isSuccess) invalid("transaction")
    }

    private suspend fun rejection(caller: Caller, hash: String): String? = try {
        transaction(caller, hash).takeIf { digest(it.text("hash"), "transaction.hash") == hash }
            ?.innerOrNull("rejection_reason")?.text("message")
    } catch (_: WalletException) {
        null
    }

    private suspend fun transaction(caller: Caller, hash: String): Answer =
        Answer.of(torii.read("/v1/explorer/transactions/$hash", caller = caller), "transaction")

    private suspend fun block(caller: Caller, height: Long): Block {
        val block = Answer.of(torii.read("/v1/explorer/blocks/$height", caller = caller), "block")
        return Block(
            height = block.long("height"),
            hash = digest(block.text("hash"), "block.hash"),
            transactionsHash = block.textOrNull("transactions_hash")?.let { digest(it, "block.transactions_hash") },
            total = block.long("transactions_total"),
            createdAt = block.text("created_at"),
        )
    }

    companion object {
        const val PATIENCE_MS = 120_000L
        private const val INTERVAL_MS = 1_000L
        private const val NOT_FOUND = 404
        private const val APPLIED = "Applied"
        private val FAILURES = setOf("Rejected", "Expired")
        private val KINDS = setOf("Queued", "Approved", "Committed", APPLIED) + FAILURES
        private val SOURCES = setOf("queue", "cache", "state")

        /** The lowercase digest of a checksummed hash literal. */
        fun digest(literal: String, where: String): String = try {
            val bytes = HashLiteral.decode(literal)
            if (HashLiteral.canonicalize(bytes) != literal) invalid(where)
            bytes.toHexString()
        } catch (_: IllegalArgumentException) {
            invalid(where)
        }
    }
}
