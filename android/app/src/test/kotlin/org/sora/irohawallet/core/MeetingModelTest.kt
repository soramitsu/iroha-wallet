package org.sora.irohawallet.core

import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.sora.irohawallet.core.MeetingModel.Step

@OptIn(ExperimentalCoroutinesApi::class)
class MeetingModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val invite = MeetingInvite("kaigi.universal:kaigi-1", "A".repeat(32))
    private val meeting = Meeting(invite.callId, "Festival", "testHost", "Hanako", "key", "their offer", 0, DAY, isLive = true)
    private val media = Media()
    private val current = MutableStateFlow(true)

    private class Media : CallMedia {
        override val state = MutableStateFlow(MediaState())
        override val view = MutableStateFlow<View?>(null)
        val calls = mutableListOf<String>()
        var refuses = false
        override suspend fun offer(): String {
            calls += "offer"
            if (refuses) throw WalletException(WalletError.MediaRefused)
            return "my offer"
        }
        override suspend fun answer(offer: String) = "answer to $offer".also { calls += "answer" }
        override suspend fun accept(answer: String) {
            calls += "accept $answer"
            if (answer == "broken") throw WalletException(WalletError.CallFailed)
        }
        override suspend fun microphone(on: Boolean) = state.emit(state.value.copy(isMicrophoneOn = on))
        override suspend fun camera(on: Boolean) {
            calls += "camera $on"
            if (refuses) throw WalletException(WalletError.MediaRefused)
            state.emit(state.value.copy(isCameraOn = on))
        }
        override suspend fun flipCamera() = Unit
        override fun hangUp() {
            calls += "hangUp"
        }
        override fun close() {
            calls += "close"
        }
    }

    private inner class Service : FakeWalletService() {
        val pages = ArrayDeque<() -> MeetingAnswers>()
        val cursors = mutableListOf<String?>()
        var found = meeting
        override suspend fun hostMeeting(session: WalletSession, plan: MeetingPlan) = HostedMeeting(invite, plan, 0, "public", "private")
        override suspend fun meeting(session: WalletSession, invite: MeetingInvite) = found
        override suspend fun meetingAnswers(session: WalletSession, meeting: HostedMeeting, cursor: String?): MeetingAnswers {
            cursors += cursor
            return pages.removeFirstOrNull()?.invoke() ?: MeetingAnswers(emptyList(), null)
        }
        override suspend fun prepare(session: WalletSession, action: WalletAction) = review(action = action)
        override suspend fun confirm(token: String) = ActionOutcome.Finalized(FinalizedAction("hash", 1, "block"))
        override suspend fun pending(session: WalletSession): PendingAction? = null
    }

    private val service = Service()
    private fun answer(id: String, answer: String) = MeetingAnswer(id, "testGuest", "Kenji", answer, 1)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun withModel(work: suspend kotlinx.coroutines.test.TestScope.(MeetingModel, ActionModel) -> Unit) = runTest(dispatcher) {
        val actions = ActionModel(service, TEST_SESSION)
        val model = MeetingModel(service, TEST_SESSION, actions, media, current) { 1_000 }
        runCurrent()
        work(model, actions)
        model.leave()
        actions.dismiss()
    }

    @Test
    fun `a host reviews the meeting before there is a link, then waits for the first answer that fits`() = withModel { model, actions ->
        service.pages += { MeetingAnswers(listOf(answer("a", "broken")), "next") }
        service.pages += { throw WalletException(WalletError.Offline) }
        service.pages += { MeetingAnswers(listOf(answer("a", "broken"), answer("b", "good")), null) }
        model.start(" Festival ", "Hanako", 5)
        runCurrent()
        assertEquals(Step.Preparing, model.state.value.step)
        val review = (actions.step.value as ActionStep.Reviewing).review
        assertEquals("Festival", (review.action as WalletAction.StartMeeting).meeting.plan.title)
        actions.confirm()
        runCurrent()
        assertEquals(null, (model.state.value.step as Step.Hosting).guest)
        assertEquals("the call opens by itself", ActionStep.Idle, actions.step.value)
        advanceTimeBy(5_001)
        assertTrue((model.state.value.step as Step.Hosting).isUnreachable)
        advanceTimeBy(5_001)
        assertEquals("Kenji", (model.state.value.step as Step.Hosting).guest)
        assertEquals(listOf(null, "next", null), service.cursors)
        assertEquals("an answer is tried once", 1, media.calls.count { it == "accept broken" })
        advanceTimeBy(20_000)
        assertEquals("nobody else is let in", 3, service.cursors.size)
    }

    @Test
    fun `a meeting nobody approved leaves nothing running`() = withModel { model, actions ->
        model.start("", "Hanako", 5)
        runCurrent()
        actions.dismiss()
        runCurrent()
        assertEquals(Step.Idle, model.state.value.step)
        assertEquals("hangUp", media.calls.last())
        assertTrue(service.cursors.isEmpty())
    }

    @Test
    fun `leaving as host lets go of the microphone and offers to end the meeting for everyone`() = withModel { model, actions ->
        model.start("Festival", "Hanako", 5)
        runCurrent()
        actions.confirm()
        runCurrent()
        model.leave()
        runCurrent()
        assertEquals("hangUp", media.calls.last())
        assertEquals(WalletAction.EndMeeting(invite.callId, "Festival"), (actions.step.value as ActionStep.Reviewing).review.action)
    }

    @Test
    fun `a guest opens the link, reviews and joins`() = withModel { model, actions ->
        model.open(invite.link)
        runCurrent()
        assertEquals(Step.Invited(invite, meeting), model.state.value.step)
        assertTrue("looking at a meeting opens no microphone", media.calls.isEmpty())
        model.join(" Kenji ")
        runCurrent()
        val action = (actions.step.value as ActionStep.Reviewing).review.action
        assertEquals(WalletAction.JoinMeeting(invite, meeting, "Kenji", "answer to their offer"), action)
        actions.confirm()
        runCurrent()
        assertEquals(Step.Joined(meeting, 1), model.state.value.step)
    }

    @Test
    fun `a guest who does not approve can still join later`() = withModel { model, actions ->
        model.open(invite.link)
        runCurrent()
        model.join("Kenji")
        runCurrent()
        actions.dismiss()
        runCurrent()
        assertEquals(Step.Invited(invite, meeting), model.state.value.step)
        assertEquals("hangUp", media.calls.last())
    }

    @Test
    fun `a wrong link, an ended meeting and a refused microphone are explained`() = withModel { model, _ ->
        model.open("https://example.com")
        runCurrent()
        assertEquals(WalletError.InvalidMeetingLink, model.state.value.error)
        service.found = meeting.copy(isLive = false)
        model.open(invite.link)
        runCurrent()
        assertEquals(MeetingModel.State(Step.Idle, WalletError.MeetingOver), model.state.value)
        media.refuses = true
        model.start("", "Hanako", 5)
        runCurrent()
        assertEquals(MeetingModel.State(Step.Idle, WalletError.MediaRefused), model.state.value)
    }

    @Test
    fun `a camera that is refused does not end the call`() = withModel { model, actions ->
        model.open(invite.link)
        runCurrent()
        model.join("Kenji")
        runCurrent()
        actions.confirm()
        runCurrent()
        model.setMicrophone(true)
        media.refuses = true
        model.setCamera(true)
        runCurrent()
        assertTrue(media.state.value.isMicrophoneOn)
        assertEquals(MeetingModel.State(Step.Joined(meeting, 1), WalletError.MediaRefused), model.state.value)
        assertFalse("hangUp" in media.calls)
    }

    @Test
    fun `choosing another wallet or network ends the call and asks nothing`() = withModel { model, actions ->
        model.start("Festival", "Hanako", 5)
        runCurrent()
        actions.confirm()
        runCurrent()
        current.value = false
        runCurrent()
        assertEquals(Step.Idle, model.state.value.step)
        assertEquals("hangUp", media.calls.last())
        assertEquals(ActionStep.Idle, actions.step.value)
    }

    private companion object {
        const val DAY = 86_400_000L
    }

    @Test
    fun `the camera is closed while nobody sees the app and opened again after`() = withModel { model, _ ->
        model.setVisible(false)
        model.setVisible(true)
        runCurrent()
        assertEquals("a camera that is off stays off", emptyList<String>(), media.calls)
        model.setCamera(true)
        runCurrent()
        model.setVisible(false)
        runCurrent()
        assertEquals(false, media.state.value.isCameraOn)
        model.setVisible(true)
        model.setVisible(true)
        runCurrent()
        assertEquals(listOf("camera true", "camera false", "camera true"), media.calls)
        model.setVisible(false)
        runCurrent()
        model.leave()
        model.setVisible(true)
        runCurrent()
        assertEquals("a call that ended opens nothing", "hangUp", media.calls.last())
    }
}
