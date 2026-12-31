package org.sora.irohawallet.core

import android.view.View
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class CallConnection { Idle, New, Connecting, Connected, Disconnected, Failed, Closed }

/** A call starts muted, with the camera off. */
data class MediaState(
    val connection: CallConnection = CallConnection.Idle,
    val isMicrophoneOn: Boolean = false,
    val isCameraOn: Boolean = false,
    val hasRemoteVideo: Boolean = false,
)

/** The sound and picture of one call. It is given no key, no secret and no account. */
interface CallMedia {
    val state: StateFlow<MediaState>

    /**
     * The pictures, for the screen to place. Null when there are none. It has to be on screen
     * for [offer] and [answer], because a hidden page is not given a microphone.
     */
    val view: StateFlow<View?>

    /** Opens the microphone and describes this side of a new call. */
    suspend fun offer(): String
    suspend fun answer(offer: String): String
    suspend fun accept(answer: String)
    suspend fun microphone(on: Boolean)
    suspend fun camera(on: Boolean)
    suspend fun flipCamera()

    /** Lets go of the microphone and the camera at once. */
    fun hangUp()
    fun close()
}

/**
 * One meeting at a time, as host or as guest. The network carries only the sealed offer and
 * the sealed answer, each in a transaction that the person reviews like any other.
 */
class MeetingModel(
    private val service: WalletService,
    private val session: WalletSession,
    private val actions: ActionModel,
    val media: CallMedia,
    isCurrent: Flow<Boolean> = flowOf(true),
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    sealed interface Step {
        data object Idle : Step

        /** The call is being made ready. Nothing has been sent. */
        data object Preparing : Step
        data class Invited(val invite: MeetingInvite, val meeting: Meeting) : Step

        /** The meeting is on the ledger. [guest] is set once someone's answer fits the call. */
        data class Hosting(
            val meeting: HostedMeeting,
            /** The final block that holds the meeting. */
            val blockHeight: Long,
            val guest: String? = null,
            val isUnreachable: Boolean = false,
        ) : Step
        data class Joined(val meeting: Meeting, val blockHeight: Long) : Step
    }

    data class State(val step: Step = Step.Idle, val error: WalletError? = null)

    private val mutable = MutableStateFlow(State())
    val state: StateFlow<State> = mutable.asStateFlow()
    private var job: Job? = null

    /** Changes of the microphone and camera happen one after another. */
    private val controls = Mutex()
    private var isCameraPaused = false

    init {
        // When another wallet or network is chosen, nobody is there to review anything.
        viewModelScope.launch { isCurrent.filterNot { it }.collect { hangUp() } }
    }

    fun start(title: String, hostName: String, startsAtMs: Long) = begin {
        val offer = media.offer()
        val meeting = service.hostMeeting(session, MeetingPlan(title.trim(), hostName.trim(), startsAtMs, offer))
        val block = recorded(WalletAction.StartMeeting(meeting)) ?: return@begin leave()
        waitForGuest(Step.Hosting(meeting, block))
    }

    fun open(link: String) = begin {
        val invite = MeetingInvite.parse(link) ?: throw WalletException(WalletError.InvalidMeetingLink)
        val meeting = service.meeting(session, invite)
        if (!meeting.isLive || now() >= meeting.expiresAtMs) throw WalletException(WalletError.MeetingOver)
        show(Step.Invited(invite, meeting))
    }

    fun join(name: String) {
        val invited = state.value.step as? Step.Invited ?: return
        begin {
            val answer = media.answer(invited.meeting.offer)
            val action = WalletAction.JoinMeeting(invited.invite, invited.meeting, name.trim(), answer)
            val block = recorded(action)
            if (block == null) media.hangUp()
            show(if (block == null) invited else Step.Joined(invited.meeting, block))
        }
    }

    /** Ends the call here at once. A host is then asked to end the meeting for everyone. */
    fun leave() {
        val hosted = (state.value.step as? Step.Hosting)?.meeting
        hangUp()
        if (hosted != null && now() < hosted.expiresAtMs) {
            actions.prepare(WalletAction.EndMeeting(hosted.invite.callId, hosted.plan.title))
        }
    }

    private fun hangUp() {
        job?.cancel()
        isCameraPaused = false
        media.hangUp()
        mutable.value = State()
    }

    fun setMicrophone(on: Boolean) = control { media.microphone(on) }
    fun setCamera(on: Boolean) = control { media.camera(on) }
    fun flipCamera() = control { media.flipCamera() }

    /**
     * Android takes the camera from an app that nobody sees and does not tell the call, which
     * would stay without a picture even afterwards. So it is turned off here and opened again.
     */
    fun setVisible(isVisible: Boolean) {
        if (!isVisible && media.state.value.isCameraOn) {
            isCameraPaused = true
            setCamera(false)
        } else if (isVisible && isCameraPaused) {
            isCameraPaused = false
            setCamera(true)
        }
    }

    private fun control(change: suspend () -> Unit) {
        mutable.update { it.copy(error = null) }
        viewModelScope.launch { controls.withLock { reportErrors { change() } } }
    }

    private fun begin(work: suspend () -> Unit) {
        val before = state.value.step
        if (before == Step.Preparing || before is Step.Hosting || before is Step.Joined) return
        mutable.value = State(Step.Preparing)
        job = viewModelScope.launch {
            reportErrors(
                onError = {
                    media.hangUp()
                    // A link that was opened stays open, so joining can be tried again.
                    mutable.value = State(before as? Step.Invited ?: Step.Idle, it)
                },
                work,
            )
        }
    }

    private suspend fun reportErrors(onError: (WalletError) -> Unit = { error -> mutable.update { it.copy(error = error) } }, work: suspend () -> Unit) =
        try {
            work()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cause: Exception) {
            onError(cause.asWalletError())
        }

    private fun show(step: Step) = mutable.update { it.copy(step = step) }

    /** Hands [action] to the review. Gives the block that it is final in, or null when it was refused or left. */
    private suspend fun recorded(action: WalletAction): Long? {
        actions.prepare(action)
        val step = actions.step.first { it == ActionStep.Idle || it is ActionStep.Finished && it.review.action == action }
        // The call is what the person is waiting for, so it opens at once and names the block.
        actions.dismiss()
        return (step as? ActionStep.Finished)?.result?.blockHeight
    }

    private suspend fun waitForGuest(hosting: Step.Hosting) {
        val meeting = hosting.meeting
        show(hosting)
        val seen = HashSet<String>()
        var cursor: String? = null
        while (now() < meeting.expiresAtMs) {
            try {
                val page = service.meetingAnswers(session, meeting, cursor)
                // After the last page a fresh look also finds answers that came in later.
                cursor = page.cursor
                show(hosting)
                val guest = page.items.firstOrNull { seen.add(it.id) && fits(it) }
                if (guest != null) return show(hosting.copy(guest = guest.name))
            } catch (_: WalletException) {
                cursor = null
                show(hosting.copy(isUnreachable = true))
            }
            delay(POLL_MS)
        }
    }

    /** An answer that does not belong to this call is never tried again. */
    private suspend fun fits(answer: MeetingAnswer): Boolean = try {
        media.accept(answer.answer)
        true
    } catch (_: WalletException) {
        false
    }

    override fun onCleared() = media.close()

    private companion object {
        const val POLL_MS = 5_000L
    }
}
