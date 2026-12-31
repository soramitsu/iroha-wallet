package org.sora.irohawallet.core

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val FRESH_MS = 30_000L

/** What a screen shows of one read. A failed refresh keeps the last value and says so. */
data class Loaded<T>(val value: T? = null, val isLoading: Boolean = true, val error: WalletError? = null)

/** One read that a screen shows and can repeat. */
class LoadModel<T>(private val now: () -> Long = System::currentTimeMillis, private val read: suspend () -> T) : ViewModel() {
    private val mutable = MutableStateFlow(Loaded<T>())
    val state: StateFlow<Loaded<T>> = mutable.asStateFlow()
    private var job: Job? = null
    private var loadedAtMs = now()

    init {
        refresh()
    }

    /** Coming back to a screen reads again unless its value is fresh and nothing was written since. */
    fun refreshIfStale(lastWriteAtMs: Long = 0) {
        val isStale = mutable.value.error != null || now() - loadedAtMs > FRESH_MS || lastWriteAtMs >= loadedAtMs
        if (!mutable.value.isLoading && isStale) refresh()
    }

    fun refresh() {
        job?.cancel()
        mutable.update { it.copy(isLoading = true, error = null) }
        job = viewModelScope.launch {
            // A write that lands while this reads makes the value stale, so the start counts.
            val startedAtMs = now()
            try {
                val value = read()
                loadedAtMs = startedAtMs
                mutable.value = Loaded(value, isLoading = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                mutable.update { it.copy(isLoading = false, error = cause.asWalletError()) }
            }
        }
    }
}

/** Activity, page after page. */
class ActivityModel(
    private val service: WalletService,
    private val session: WalletSession,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    data class State(
        val items: List<Movement> = emptyList(),
        val nextCursor: String? = null,
        val isLoading: Boolean = true,
        val error: WalletError? = null,
    )

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()
    private var job: Job? = null
    private var loadedAtMs = now()

    init {
        refresh()
    }

    fun refresh() = load(cursor = null)

    fun refreshIfStale(lastWriteAtMs: Long = 0) {
        val isStale = mutable.value.error != null || now() - loadedAtMs > FRESH_MS || lastWriteAtMs >= loadedAtMs
        if (!mutable.value.isLoading && isStale) refresh()
    }

    fun loadMore() {
        val cursor = mutable.value.nextCursor ?: return
        if (!mutable.value.isLoading) load(cursor)
    }

    private fun load(cursor: String?) {
        job?.cancel()
        mutable.update { it.copy(isLoading = true, error = null) }
        job = viewModelScope.launch {
            val startedAtMs = now()
            try {
                val page = service.activity(session, cursor)
                loadedAtMs = startedAtMs
                mutable.update { before ->
                    val items = if (cursor == null) page.items else before.items + page.items
                    State(items.distinctBy { it.id }, page.nextCursor, isLoading = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                mutable.update { it.copy(isLoading = false, error = cause.asWalletError()) }
            }
        }
    }
}
