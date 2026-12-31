package org.sora.irohawallet

import android.view.View
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.sora.irohawallet.core.CallConnection
import org.sora.irohawallet.core.CallMedia
import org.sora.irohawallet.core.MediaState

/** A pretend call: the controls answer, and nothing is recorded or sent. */
class SampleCallMedia : CallMedia {
    private val mutable = MutableStateFlow(MediaState())
    override val state: StateFlow<MediaState> = mutable.asStateFlow()
    override val view: StateFlow<View?> = MutableStateFlow(null)

    override suspend fun offer(): String = describe()
    override suspend fun answer(offer: String): String = describe().also { connect() }
    override suspend fun accept(answer: String) = connect()

    private suspend fun describe(): String {
        delay(PAUSE_MS)
        mutable.value = MediaState(CallConnection.New)
        return "sample"
    }

    private suspend fun connect() {
        mutable.update { it.copy(connection = CallConnection.Connecting) }
        delay(PAUSE_MS)
        mutable.update { it.copy(connection = CallConnection.Connected) }
    }

    override suspend fun microphone(on: Boolean) = mutable.update { it.copy(isMicrophoneOn = on) }
    override suspend fun camera(on: Boolean) = mutable.update { it.copy(isCameraOn = on) }
    override suspend fun flipCamera() = Unit

    override fun hangUp() {
        mutable.value = MediaState()
    }

    override fun close() = hangUp()

    private companion object {
        const val PAUSE_MS = 350L
    }
}
