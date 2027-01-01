package org.sora.irohawallet.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.CallConnection
import org.sora.irohawallet.core.MediaState
import org.sora.irohawallet.core.MeetingModel
import org.sora.irohawallet.core.MeetingModel.Step
import org.sora.irohawallet.core.WalletLink
import org.sora.irohawallet.core.atMost
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletRadius
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t
import java.util.Calendar

/** Meetings: starting one, joining one from its link, and the call itself. */
@Composable
fun KaigiScreen(screen: Screen) {
    val model = screen.meetings
    val state by model.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        state.error?.let { screen.ReadProblem(it, t("Connection error")) }
        when (val step = state.step) {
            Step.Idle -> {
                var link by rememberSaveable { mutableStateOf("") }
                val arrival = takeLink(screen, WalletLink.Kind.Meeting) { link = it }
                WriteGate(screen, Ability.Meet)
                if (arrival == LinkArrival.Unreadable) Notice(t("Invite link"), t("Meeting invite link is invalid."), Tone.Danger)
                // A link that was just opened is what the person came for.
                if (arrival == LinkArrival.FilledIn) LinkForm(screen, model, link) { link = it }
                StartForm(screen, model)
                if (arrival != LinkArrival.FilledIn) LinkForm(screen, model, link) { link = it }
            }
            Step.Preparing -> Panel { LoadingRow(t("Getting the call ready…")) }
            is Step.Invited -> JoinForm(screen, model, step)
            is Step.Hosting -> {
                // Until somebody joins, the link is what matters.
                if (step.guest == null) InviteLink(step)
                Call(screen, step.guest, isHost = true)
                if (step.guest != null) InviteLink(step)
            }
            is Step.Joined -> {
                Call(screen, step.meeting.hostName, isHost = false)
                HelperText(t("Recorded in block {height}.", "height" to numberText(step.blockHeight)))
            }
        }
    }
}

/** Asks for the microphone and the camera first. Without them the call itself says what is missing. */
@Composable
private fun rememberDevices(onAnswer: () -> Unit): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onAnswer() }
    return { ask.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)) }
}

@Composable
private fun StartForm(screen: Screen, model: MeetingModel) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf(screen.wallet.name) }
    // Zero means now.
    var startsAt by rememberSaveable { mutableLongStateOf(0L) }
    val start = rememberDevices { model.start(title, name, startsAt.coerceAtLeast(System.currentTimeMillis())) }
    Panel {
        HeadingText(t("Meet with anyone"))
        BodyText(t("Start a video call and share the link. Your guest joins with one click."))
        WalletField(t("Meeting title"), title, { title = it.atMost(MAX_TEXT) }, hint = t("Optional"))
        WalletField(t("Your name"), name, { name = it.atMost(MAX_TEXT) })
        Fact(t("Scheduled start"), if (startsAt == 0L) t("Now") else dateTimeText(startsAt))
        WalletButton(
            if (startsAt == 0L) t("Schedule for later") else t("Start now instead"),
            {
                if (startsAt != 0L) {
                    startsAt = 0L
                } else {
                    val now = Calendar.getInstance()
                    TimePickerDialog(
                        context,
                        { _, hour, minute -> startsAt = nextTime(hour, minute) },
                        now[Calendar.HOUR_OF_DAY], now[Calendar.MINUTE], DateFormat.is24HourFormat(context),
                    ).show()
                }
            },
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
        )
        WalletButton(
            t("Create meeting link"),
            start,
            Modifier.fillMaxWidth(),
            icon = WalletIcon.Kaigi,
            enabled = name.isNotBlank() && screen.canWrite(Ability.Meet),
        )
        HelperText(
            t("The meeting is written to the network, so it costs the network fee. Your name and the call stay between you and your guest."),
        )
    }
}

/** The next moment the clock shows this time: the network ends a meeting after a day. */
private fun nextTime(hour: Int, minute: Int): Long = Calendar.getInstance().run {
    set(Calendar.HOUR_OF_DAY, hour)
    set(Calendar.MINUTE, minute)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    if (timeInMillis < System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
    timeInMillis
}

@Composable
private fun LinkForm(screen: Screen, model: MeetingModel, link: String, onLink: (String) -> Unit) {
    Panel {
        HeadingText(t("Join with an invite link"))
        WalletField(t("Invite link"), link, onLink, singleLine = false)
        WalletButton(
            t("Open link"),
            { model.open(link) },
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
            enabled = link.isNotBlank() && screen.canWrite(Ability.Meet),
        )
    }
}

@Composable
private fun JoinForm(screen: Screen, model: MeetingModel, invited: Step.Invited) {
    var name by rememberSaveable { mutableStateOf(screen.wallet.name) }
    val join = rememberDevices { model.join(name) }
    Panel {
        HeadingText(invited.meeting.title ?: t("Untitled meeting"))
        BodyText(t("Hosted by {name}", "name" to invited.meeting.hostName))
        Fact(t("Host wallet"), invited.meeting.hostAccountId, isId = true)
        FactRow(t("Scheduled start"), dateTimeText(invited.meeting.startsAtMs))
        FactRow(t("Expires"), dateTimeText(invited.meeting.expiresAtMs))
        WalletField(t("Your name"), name, { name = it.atMost(MAX_TEXT) })
        HelperText(t("Your account ID becomes part of the public record of this meeting."))
    }
    ButtonRow {
        WalletButton(t("Cancel"), model::leave, kind = ButtonKind.Secondary)
        WalletButton(t("Join now"), join, enabled = name.isNotBlank() && screen.canWrite(Ability.Meet))
    }
}

@Composable
private fun InviteLink(hosting: Step.Hosting) {
    val context = LocalContext.current
    val link = hosting.meeting.invite.link
    Panel {
        HeadingText(t("Your meeting is ready"))
        BodyText(t("Anyone with the link can join. The title is public on the ledger; your name is not."))
        FactRow(t("Expires"), dateTimeText(hosting.meeting.expiresAtMs))
        HelperText(t("Recorded in block {height}.", "height" to numberText(hosting.blockHeight)))
        if (hosting.isUnreachable) HelperText(t("The network did not answer. The wallet keeps trying."))
        WalletButton(
            t("Share invite link"),
            {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                context.startActivity(Intent.createChooser(send, null))
            },
            Modifier.fillMaxWidth(),
        )
        CopyButton(link, t("Copy invite link"))
    }
}

/** The picture with the controls below it, so nothing ever covers a face. */
@Composable
private fun Call(screen: Screen, other: String?, isHost: Boolean) {
    val model = screen.meetings
    val picture by model.media.view.collectAsStateWithLifecycle()
    val media by model.media.state.collectAsStateWithLifecycle()
    val hasPicture = media.hasRemoteVideo || media.isCameraOn
    Box(
        Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .aspectRatio(if (hasPicture) CALL_RATIO else QUIET_RATIO)
            .clip(RoundedCornerShape(WalletRadius.panel))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        picture?.let { key(it) { CallPicture(it, screen.callPlace, Modifier.fillMaxSize()) } }
        if (!hasPicture) Initials(other)
    }
    Panel {
        BodyText(callText(media, other), style = WalletType.strong.text)
        ButtonRow {
            WalletButton(
                if (media.isMicrophoneOn) t("Mute") else t("Unmute"),
                { model.setMicrophone(!media.isMicrophoneOn) },
                kind = ButtonKind.Secondary,
                icon = if (media.isMicrophoneOn) WalletIcon.Mic else WalletIcon.MicOff,
            )
            WalletButton(
                if (media.isCameraOn) t("Stop video") else t("Start video"),
                { model.setCamera(!media.isCameraOn) },
                kind = ButtonKind.Secondary,
                icon = if (media.isCameraOn) WalletIcon.Camera else WalletIcon.CameraOff,
            )
        }
        if (media.isCameraOn) WalletButton(t("Flip camera"), model::flipCamera, Modifier.fillMaxWidth(), ButtonKind.Secondary)
        WalletButton(if (isHost) t("End meeting") else t("Leave"), model::leave, Modifier.fillMaxWidth(), icon = WalletIcon.Phone)
        HelperText(t("Keep this app open during the call. Android turns the microphone off in the background."))
    }
}

/** Stands for a picture, on the black of the call in either theme. */
@Composable
private fun Initials(name: String?) {
    val letters = name.orEmpty().split(' ').filter(String::isNotBlank).take(2).joinToString("") { word ->
        word.substring(0, word.offsetByCodePoints(0, 1)).uppercase()
    }
    Box(
        Modifier.size(112.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        if (letters.isEmpty()) {
            LineIcon(WalletIcon.Kaigi, Color.White, size = 40.dp)
        } else {
            BodyText(letters, color = Color.White, style = WalletType.heading.text)
        }
    }
}

@Composable
private fun callText(media: MediaState, other: String?): String = when {
    media.connection == CallConnection.Failed || media.connection == CallConnection.Closed ->
        t("The connection was lost. Leave the meeting and try again.")
    other == null -> t("Waiting for your guest…")
    media.connection == CallConnection.Connected -> t("Connected to {name}.", "name" to other)
    media.connection == CallConnection.Disconnected -> t("Reconnecting…")
    else -> t("Connecting to {name}…", "name" to other)
}

private const val MAX_TEXT = 80
private const val CALL_RATIO = 0.8f

/** A call without pictures needs less room. */
private const val QUIET_RATIO = 1.8f
