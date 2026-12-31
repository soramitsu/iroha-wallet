package org.sora.irohawallet.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ActionStep {
    data object Idle : ActionStep

    /** Checking the details and the network fee. Nothing is signed yet. */
    data class Preparing(val action: WalletAction) : ActionStep
    data class Reviewing(val review: ActionReview, val feeChanged: Boolean = false) : ActionStep
    data class Confirming(val review: ActionReview) : ActionStep

    /** Sent but not confirmed yet; asking again never sends twice. */
    data class Waiting(val review: ActionReview, val hash: String, val isChecking: Boolean = false) : ActionStep
    data class Finished(val review: ActionReview, val result: FinalizedAction) : ActionStep
    data class Rejected(val review: ActionReview, val hash: String, val reason: String?) : ActionStep

    /** Nothing was signed. */
    data class Failed(val action: WalletAction, val error: WalletError) : ActionStep
}

/** The one prepare, review, confirm and recover flow behind every write in the app. */
class ActionModel(
    private val service: WalletService,
    private val session: WalletSession,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val mutable = MutableStateFlow<ActionStep>(ActionStep.Idle)
    val step: StateFlow<ActionStep> = mutable.asStateFlow()
    private var job: Job? = null

    /** When the ledger last recorded something from here, so that screens read again. */
    var lastWriteAtMs = 0L
        private set

    init {
        // A transaction sent before the screen was closed is still waiting for its result.
        viewModelScope.launch {
            try {
                val pending = service.pending(session) ?: return@launch
                if (mutable.value == ActionStep.Idle) mutable.value = ActionStep.Waiting(pending.review, pending.hash)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Nothing to recover is the ordinary case.
            }
        }
    }

    fun prepare(action: WalletAction) {
        if (mutable.value.isBusy) return
        run(ActionStep.Preparing(action), action) { ActionStep.Reviewing(service.prepare(session, action)) }
    }

    fun confirm() {
        when (val step = mutable.value) {
            is ActionStep.Reviewing ->
                run(ActionStep.Confirming(step.review), step.review.action) { outcome(step.review) }
            is ActionStep.Waiting ->
                if (!step.isChecking) run(step.copy(isChecking = true), step.review.action) { outcome(step.review) }
            else -> Unit
        }
    }

    /** Leaves the review. A transaction that was sent stays with the service. */
    fun dismiss() {
        when (val step = mutable.value) {
            is ActionStep.Preparing -> job?.cancel()
            is ActionStep.Reviewing -> service.cancel(step.review.token)
            is ActionStep.Confirming -> return
            else -> Unit
        }
        mutable.value = ActionStep.Idle
    }

    private suspend fun outcome(review: ActionReview): ActionStep = when (val outcome = service.confirm(review.token)) {
        is ActionOutcome.Finalized -> {
            lastWriteAtMs = now()
            ActionStep.Finished(review, outcome.result)
        }
        is ActionOutcome.ReviewChanged -> ActionStep.Reviewing(outcome.review, feeChanged = true)
        is ActionOutcome.Pending -> ActionStep.Waiting(review, outcome.hash)
        is ActionOutcome.Rejected -> ActionStep.Rejected(review, outcome.hash, outcome.reason)
    }

    private fun run(busy: ActionStep, action: WalletAction, work: suspend () -> ActionStep) {
        val before = mutable.value
        mutable.value = busy
        job = viewModelScope.launch {
            mutable.value = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                // Once a hash exists the transaction may have happened, so never say it failed.
                if (before is ActionStep.Waiting) before else ActionStep.Failed(action, cause.asWalletError())
            }
        }
    }

    private val ActionStep.isBusy: Boolean
        get() = this is ActionStep.Preparing || this is ActionStep.Confirming || this is ActionStep.Waiting
}
