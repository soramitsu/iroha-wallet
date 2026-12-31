package org.sora.irohawallet.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One pairing at a time with another app. It ends when the wallet or network changes. */
class ConnectModel(
    private val service: WalletService,
    private val session: WalletSession,
    isCurrent: Flow<Boolean> = flowOf(true),
) : ViewModel() {
    data class State(val connect: ConnectState? = null, val isBusy: Boolean = false, val error: WalletError? = null)

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()
    private var channel: ConnectChannel? = null
    private var watch: Job? = null

    init {
        viewModelScope.launch { isCurrent.filterNot { it }.collect { close() } }
    }

    fun open(link: String) = work {
        end()
        val opened = service.openConnect(session, link.trim())
        channel = opened
        watch = viewModelScope.launch { opened.state.collect { next -> mutable.update { it.copy(connect = next) } } }
    }

    fun answerOffer(approve: Boolean) = work { channel?.answerOffer(approve) }

    /** The answer names the request that was shown, so a newer one is never approved by accident. */
    fun answerRequest(requestId: String, approve: Boolean) = work { channel?.answerRequest(requestId, approve) }

    fun close() {
        end()
        mutable.value = State()
    }

    private fun end() {
        watch?.cancel()
        channel?.close()
        channel = null
    }

    private fun work(block: suspend () -> Unit) {
        if (mutable.value.isBusy) return
        mutable.update { it.copy(isBusy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                mutable.update { it.copy(error = cause.asWalletError()) }
            } finally {
                mutable.update { it.copy(isBusy = false) }
            }
        }
    }

    override fun onCleared() = end()
}
