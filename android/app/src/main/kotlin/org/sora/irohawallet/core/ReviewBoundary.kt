package org.sora.irohawallet.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** An unsigned transaction with the exact fee quote it is reviewed under. */
class PreparedAction<Draft>(
    val session: WalletSession,
    val networkId: String,
    val action: WalletAction,
    val draft: Draft,
    val quote: FeeQuote,
    /** When the unsigned transaction itself runs out. */
    val draftExpiresAtMs: Long,
    val facts: List<ReviewFact> = emptyList(),
)

/** [terms] is the typed fee intent the signature will bind; equality means an unchanged quote. */
data class FeeQuote(val lines: List<FeeLine>, val terms: Any)

class SignedAction(val hash: String, val bytes: Any)

/** What the ledger said about a hash. */
sealed interface LedgerVerdict {
    data class Final(val result: FinalizedAction) : LedgerVerdict
    data class Refused(val reason: String?) : LedgerVerdict
}

interface ReviewDependencies<Draft> {
    suspend fun prepare(session: WalletSession, action: WalletAction): PreparedAction<Draft>

    /** Checks the endpoint again and that it still is [PreparedAction.networkId]. */
    suspend fun verify(prepared: PreparedAction<Draft>)
    suspend fun quote(prepared: PreparedAction<Draft>): FeeQuote
    suspend fun sign(prepared: PreparedAction<Draft>): SignedAction
    suspend fun submit(prepared: PreparedAction<Draft>, signed: SignedAction)

    /** Throws when nothing is known yet. */
    suspend fun verdict(prepared: PreparedAction<Draft>, hash: String): LedgerVerdict
    fun now(): Long
    fun newToken(): String
}

/**
 * Holds every unsigned transaction between its review and its one signature, as
 * js/electron/transactionReview.ts does.
 *
 * A screen only ever gets a token and what to show. Confirming checks the endpoint again,
 * quotes the fee again and signs the very draft that was reviewed. Once a hash exists the
 * transaction is never signed or sent again; confirming then only asks for its result.
 */
class ReviewBoundary<Draft>(private val dependencies: ReviewDependencies<Draft>) {
    private enum class Stage { Prepared, Submitted, Complete }

    private inner class Entry(val prepared: PreparedAction<Draft>, val review: ActionReview) {
        val lock = Mutex()

        @Volatile var stage = Stage.Prepared

        @Volatile var isCancelled = false

        @Volatile var hash: String? = null
        var outcome: ActionOutcome? = null
    }

    private val entries = ConcurrentHashMap<String, Entry>()

    suspend fun prepare(session: WalletSession, action: WalletAction): ActionReview {
        entries.values.removeAll { it.stage == Stage.Complete }
        entries.values.filter { it.stage == Stage.Prepared }.forEach { cancel(it.review.token) }
        if (entries.size >= MAX_RETAINED) throw WalletException(WalletError.TooManyPending)
        return retain(dependencies.prepare(session, action))
    }

    suspend fun confirm(token: String): ActionOutcome {
        val entry = entries[token] ?: throw WalletException(WalletError.ReviewMissing)
        // Two taps wait for one another, so there is never a second signature.
        return entry.lock.withLock {
            entry.outcome ?: if (entry.hash == null) signAndSubmit(entry) else settle(entry)
        }
    }

    fun pending(session: WalletSession): PendingAction? = entries.values
        .firstOrNull { it.stage == Stage.Submitted && it.review.session == session }
        ?.let { entry -> entry.hash?.let { PendingAction(entry.review, it) } }

    /** Drops a review that was not sent. A sent one stays until its result is known. */
    fun cancel(token: String) {
        val entry = entries[token] ?: return
        if (entry.stage == Stage.Prepared) {
            entry.isCancelled = true
            entries.remove(token)
        }
    }

    private fun retain(prepared: PreparedAction<Draft>): ActionReview {
        val now = dependencies.now()
        val expiresAt = minOf(now + REVIEW_LIFETIME_MS, prepared.draftExpiresAtMs)
        if (expiresAt <= now) throw WalletException(WalletError.ReviewExpired)
        val review = ActionReview(
            token = dependencies.newToken(),
            session = prepared.session,
            networkId = prepared.networkId,
            action = prepared.action,
            fees = prepared.quote.lines,
            maximumDebits = maximumDebits(prepared.action.debit, prepared.quote.lines),
            expiresAtMs = expiresAt,
            facts = prepared.facts,
        )
        entries[review.token] = Entry(prepared, review)
        return review
    }

    private fun requireConfirmable(entry: Entry) {
        if (entry.isCancelled) throw WalletException(WalletError.ReviewMissing)
        if (dependencies.now() >= entry.review.expiresAtMs) throw WalletException(WalletError.ReviewExpired)
    }

    private suspend fun signAndSubmit(entry: Entry): ActionOutcome {
        val signed = try {
            requireConfirmable(entry)
            dependencies.verify(entry.prepared)
            requireConfirmable(entry)
            val quote = dependencies.quote(entry.prepared)
            requireConfirmable(entry)
            if (quote != entry.prepared.quote) {
                entries.remove(entry.review.token)
                val prepared = with(entry.prepared) {
                    PreparedAction(session, networkId, action, draft, quote, draftExpiresAtMs, facts)
                }
                return ActionOutcome.ReviewChanged(retain(prepared))
            }
            dependencies.sign(entry.prepared).also { requireConfirmable(entry) }
        } catch (cause: Throwable) {
            cancel(entry.review.token)
            throw cause
        }
        entry.hash = signed.hash
        entry.stage = Stage.Submitted
        try {
            dependencies.submit(entry.prepared, signed)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A failed request does not prove that the ledger refused it.
            return ActionOutcome.Pending(signed.hash)
        }
        return settle(entry)
    }

    private suspend fun settle(entry: Entry): ActionOutcome {
        val hash = requireNotNull(entry.hash)
        val verdict = try {
            dependencies.verdict(entry.prepared, hash)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return ActionOutcome.Pending(hash)
        }
        val outcome = when (verdict) {
            is LedgerVerdict.Refused -> ActionOutcome.Rejected(hash, verdict.reason)
            is LedgerVerdict.Final ->
                if (verdict.result.hash == hash) ActionOutcome.Finalized(verdict.result) else return ActionOutcome.Pending(hash)
        }
        entry.outcome = outcome
        entry.stage = Stage.Complete
        return outcome
    }

    companion object {
        const val REVIEW_LIFETIME_MS = 120_000L
        const val MAX_RETAINED = 32
    }
}
