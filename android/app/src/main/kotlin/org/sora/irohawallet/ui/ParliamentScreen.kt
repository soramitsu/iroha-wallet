package org.sora.irohawallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.BallotAction
import org.sora.irohawallet.core.Duty
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.LedgerClock
import org.sora.irohawallet.core.ParliamentBody
import org.sora.irohawallet.core.ParliamentOverview
import org.sora.irohawallet.core.ProposalWindow
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.Referendum
import org.sora.irohawallet.core.VoteChoice
import org.sora.irohawallet.core.VoteStatus
import org.sora.irohawallet.core.Voting
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.SegmentedControl
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t
import java.math.BigDecimal
import java.math.MathContext
import org.sora.irohawallet.design.generated.WalletIcon

@Composable
fun ParliamentScreen(screen: Screen) =
    screen.Loaded(screen.load("parliament") { screen.service.parliament(screen.session) }) { overview ->
        var showsFinished by rememberSaveable { mutableStateOf(false) }
        CitizenshipPanel(screen, overview)
        WriteGate(screen, Ability.Civic)
        Duties(screen, overview)
        HeadingText(t("Public votes"))
        SegmentedControl(listOf(false to t("Current"), true to t("Finished")), showsFinished, { showsFinished = it })
        val shown = overview.referenda.filter { (it.status == VoteStatus.Closed) == showsFinished }
        if (shown.isEmpty()) {
            Panel {
                EmptyNote(
                    t("Nothing to vote on right now"),
                    t("New questions appear here as soon as a citizen proposes one."),
                    WalletIcon.Governance,
                )
            }
        } else {
            ListPanel(shown) { Question(screen, it, overview.clock) }
        }
        overview.proposal?.let { ProposeForm(screen, it, overview.clock) }
    }

@Composable
private fun CitizenshipPanel(screen: Screen, overview: ParliamentOverview) {
    val citizenship = overview.citizenship
    val current = citizenship.bonded ?: Quantity.ZERO
    val missing = citizenship.requiredBond - current
    Panel {
        HeadingText(if (citizenship.isCitizen) t("You have a voice in Parliament") else t("Become a citizen"))
        BodyText(
            if (citizenship.isCitizen) {
                t("You can vote, propose questions and be chosen by lot to serve on a body.")
            } else {
                t("Your bond stays yours. It is locked while you are a citizen and returned in full when you leave.")
            },
        )
        if (citizenship.bonded != null) FactRow(t("Your bond"), amountText(citizenship.bonded, citizenship.bondAssetId))
        FactRow(t("Required Bond"), amountText(citizenship.requiredBond, citizenship.bondAssetId))
        if (missing != null && !missing.isZero) {
            ActionButton(
                screen,
                if (citizenship.isCitizen) {
                    t("Add to your bond")
                } else {
                    t("Lock {amount}", "amount" to amountText(citizenship.requiredBond, citizenship.bondAssetId))
                },
                Ability.Civic,
                WalletAction.BondCitizenship(citizenship.bondAssetId, citizenship.requiredBond, current),
                Modifier.fillMaxWidth(),
            )
        } else if (citizenship.isCitizen) {
            ActionButton(
                screen,
                t("Leave and return my bond"),
                Ability.Civic,
                WalletAction.LeaveParliament.takeIf { citizenship.releasable },
                kind = ButtonKind.Ghost,
            )
            if (!citizenship.releasable) HelperText(t("Your bond cannot be released right now. Try again later."))
        }
    }
}

@Composable
private fun Duties(screen: Screen, overview: ParliamentOverview) {
    HeadingText(t("Your duties"))
    if (overview.duties.isEmpty()) {
        Panel {
            EmptyNote(
                t("No duties right now"),
                t("Parliament bodies are filled by lot from all citizens. If you are chosen, your invitation appears here."),
                WalletIcon.Governance,
            )
        }
    } else {
        ListPanel(overview.duties) { DutyRow(screen, it, overview.clock) }
    }
    if (overview.otherDecisions > 0) {
        HelperText(t("Other Parliament decisions ({count})", "count" to overview.otherDecisions))
    }
}

@Composable
private fun DutyRow(screen: Screen, duty: Duty, clock: LedgerClock) {
    Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
        BodyText(
            duty.body?.let { bodyText(it) } ?: t("Seat"),
            color = WalletColor.textStrong.color,
            style = WalletType.strong.text,
        )
        HelperText(
            when (duty.kind) {
                DutyKind.AnswerInvitation -> t("Serving is voluntary. Your bond stays locked while you serve.")
                DutyKind.RecordAbsence -> t("You did not take part. Record your absence to free the seat.")
                DutyKind.EndorseFinding -> t("This body finished its finding. Endorse it if you agree.")
                DutyKind.PrivateBallot -> t("This wallet cannot take part in private ballots yet, so you cannot do this here.")
            },
        )
        duty.deadlineHeight?.let { FactRow(t("Answer by"), dateTimeText(clock.timeOf(it))) }
        when (duty.kind) {
            DutyKind.AnswerInvitation -> ButtonRow {
                ActionButton(
                    screen, t("Decline seat"), Ability.Civic, WalletAction.AnswerDuty(duty, accept = false),
                    kind = ButtonKind.Secondary,
                )
                ActionButton(
                    screen, t("Accept seat"), Ability.Civic, WalletAction.AnswerDuty(duty, accept = true),
                    kind = ButtonKind.Secondary,
                )
            }
            DutyKind.RecordAbsence -> ActionButton(
                screen, t("Record my absence"), Ability.Civic, WalletAction.AnswerDuty(duty, accept = true),
                Modifier.fillMaxWidth(), ButtonKind.Secondary,
            )
            DutyKind.EndorseFinding -> Endorsement(screen, duty)
            // The ballot itself needs its own client, so it is only explained above.
            DutyKind.PrivateBallot -> Unit
        }
    }
}

/** The finding is named by the fingerprint of its document, or by the reference the body gave. */
@Composable
private fun Endorsement(screen: Screen, duty: Duty) {
    var files by rememberSaveable(duty.bodyInstanceId) { mutableStateOf(emptyList<String>()) }
    var reference by rememberSaveable(duty.bodyInstanceId) { mutableStateOf("") }
    val root = files.firstOrNull()?.let(::hashHex) ?: reference.trim().lowercase()
    val isUsable = RESULT_ROOT.matches(root) && root.any { it != '0' }
    EvidencePicker(screen, t("Finding file"), files, { files = it }, limit = 1)
    if (files.isEmpty()) {
        WalletField(
            t("Or paste the result reference"),
            reference,
            { reference = it },
            singleLine = false,
            errorText = if (reference.isNotBlank() && !isUsable) t("This needs 64 characters from 0 to 9 and a to f.") else null,
        )
    }
    ActionButton(
        screen, t("Endorse finding"), Ability.Civic,
        if (isUsable) WalletAction.AnswerDuty(duty, accept = true, resultRoot = root) else null,
        kind = ButtonKind.Secondary,
    )
}

/** The plain digits inside "hash:…#CRC". */
private fun hashHex(literal: String): String = literal.substringAfter(':').substringBefore('#').lowercase()

private val RESULT_ROOT = Regex("[0-9a-f]{64}")

@Composable
private fun Question(screen: Screen, referendum: Referendum, clock: LedgerClock) {
    var isOpen by rememberSaveable(referendum.id) { mutableStateOf(false) }
    Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
        BodyText(
            referendum.title ?: t("Vote reference") + " " + referendum.id,
            color = WalletColor.textStrong.color,
            style = WalletType.strong.text,
        )
        when (referendum.status) {
            VoteStatus.Proposed -> HelperText(t("Voting opens") + ": " + dateTimeText(clock.timeOf(referendum.startHeight)))
            VoteStatus.Open -> HelperText(t("Voting closes") + ": " + dateTimeText(clock.timeOf(referendum.endHeight)))
            VoteStatus.Closed -> StatusBadge(
                if (referendum.approved == true) t("Approved") else t("Not approved"),
                tone = if (referendum.approved == true) Tone.Success else Tone.Neutral,
            )
        }
        Tally(referendum)
        referendum.ownBallot?.let {
            StatusBadge(t("Your vote") + ": " + choiceText(it.choice), tone = Tone.Success)
        }
        if (isOpen) {
            referendum.question?.let { BodyText(it) }
            referendum.proposer?.let { AccountLine(it, name = t("Asked by")) }
            FactRow(t("Ballots"), numberText(referendum.ballots))
            Fact(t("Vote reference"), referendum.id, isId = true)
            if (referendum.isPrivate) {
                HelperText(t("This referendum uses private ballots. This wallet can show it but cannot vote in it."))
            } else if (referendum.ballotAction != null) {
                VoteForm(screen, referendum)
            }
        }
        WalletButton(
            if (isOpen) t("Show less") else t("Show this vote"),
            { isOpen = !isOpen },
            Modifier.fillMaxWidth(),
            if (isOpen) ButtonKind.Ghost else ButtonKind.Secondary,
        )
    }
}

/** Shares of all votes so far: a bar, with the same numbers written under it. */
@Composable
private fun Tally(referendum: Referendum) {
    val total = referendum.aye + referendum.nay + referendum.abstain
    val shares = listOf(
        Triple(VoteChoice.Aye, referendum.aye, WalletColor.success.color),
        Triple(VoteChoice.Nay, referendum.nay, WalletColor.danger.color),
        Triple(VoteChoice.Abstain, referendum.abstain, WalletColor.textMuted.color),
    ).map { (choice, amount, color) -> Triple(choice, share(amount, total), color) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(WalletColor.surfaceSoft.color)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        shares.filter { it.second > 0 }.forEach { (_, part, color) ->
            Box(Modifier.weight(part.toFloat()).fillMaxHeight().background(color))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        shares.forEach { (choice, part, _) -> HelperText(choiceText(choice) + " " + percentText(part)) }
    }
}

/** A share for a bar and a percentage only; the exact weights stay whole numbers. */
private fun share(part: Quantity, total: Quantity): Double =
    if (total.isZero) 0.0 else part.value.divide(total.value, MathContext.DECIMAL64).max(BigDecimal.ZERO).toDouble()

@Composable
private fun VoteForm(screen: Screen, referendum: Referendum) {
    val assetId = referendum.assetId ?: return
    val minimum = referendum.minimumAmount ?: return
    val shortest = referendum.minimumDurationBlocks ?: return
    var choice by rememberSaveable { mutableStateOf<VoteChoice?>(null) }
    var amount by rememberSaveable { mutableStateOf("") }
    var duration by rememberSaveable(shortest) { mutableLongStateOf(shortest) }
    val quantity = usableAmount(amount, assetId = assetId)?.takeIf { it >= minimum }
    val own = referendum.ownBallot
    if (referendum.ballotAction == BallotAction.Cast) {
        LabelText(t("Your vote"))
        SegmentedControl(VoteChoice.entries.map { it to choiceText(it) }, choice, { choice = it })
    } else {
        HelperText(t("Your choice stays the same. Your vote gets stronger and cannot be reduced later."))
    }
    AmountField(
        if (own == null) t("Amount to lock") else t("New total lock"),
        amount,
        { amount = it },
        assetId = assetId,
        hint = t("Lock at least {minimum}.", "minimum" to amountText(minimum, assetId)),
    )
    LabelText(t("How long to lock it"))
    SegmentedControl(
        Voting.lockChoices(shortest).map { it to t("{count} blocks", "count" to numberText(it)) },
        duration,
        { duration = it },
    )
    HelperText(t("A longer lock makes the same amount count for more."))
    val action = when {
        quantity == null -> null
        own != null ->
            WalletAction.StrengthenBallot(referendum.id, referendum.title, assetId, quantity, own.amount, duration)
                .takeIf { quantity >= own.amount }
        else -> choice?.let { WalletAction.CastBallot(referendum.id, referendum.title, it, assetId, quantity, duration) }
    }
    val ability = if (own == null) Ability.Vote else Ability.StrengthenVote
    WriteGate(screen, ability)
    ActionButton(
        screen,
        if (own == null) t("Cast your vote") else t("Strengthen your vote"),
        ability,
        action,
        Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ProposeForm(screen: Screen, window: ProposalWindow, clock: LedgerClock) {
    var title by rememberSaveable { mutableStateOf("") }
    var question by rememberSaveable { mutableStateOf("") }
    val lengths = Voting.lengthChoices(window, clock)
    var length by rememberSaveable(lengths.first()) { mutableLongStateOf(lengths.first()) }
    val start = Voting.startHeight(window, clock)
    val end = Voting.closingHeight(start, length)
    val titleProblem = Voting.textProblem(title, window.titleMaxBytes, isMultiline = false)
    val questionProblem = Voting.textProblem(question, window.questionMaxBytes, isMultiline = true)
    HeadingText(t("Propose a question"))
    Panel {
        BodyText(t("Every citizen can vote on it. The result is recorded on the ledger."))
        WalletField(t("Title"), title, { title = it }, errorText = problemText(titleProblem))
        WalletField(
            t("Question"), question, { question = it }, errorText = problemText(questionProblem), singleLine = false, minLines = 3,
        )
        if (lengths.size > 1) {
            LabelText(t("Voting time"))
            SegmentedControl(lengths.takeLast(3).map { it to spanText(it * clock.blockTimeMs) }, length, { length = it })
        }
        FactRow(t("Voting opens"), dateTimeText(clock.timeOf(start)))
        FactRow(t("Voting closes"), dateTimeText(clock.timeOf(end)))
        ActionButton(
            screen,
            t("Review question"),
            Ability.Civic,
            if (titleProblem == null && questionProblem == null) {
                WalletAction.ProposeQuestion(title, question, start, end)
            } else {
                null
            },
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
        )
    }
}

@Composable
@ReadOnlyComposable
private fun problemText(problem: Voting.TextProblem?): String? = when (problem) {
    null, Voting.TextProblem.Empty -> null
    Voting.TextProblem.TooLong -> t("This text is too long.")
    Voting.TextProblem.Characters -> t("Remove hidden or control characters.")
}

@Composable
@ReadOnlyComposable
fun choiceText(choice: VoteChoice): String = when (choice) {
    VoteChoice.Aye -> t("Aye")
    VoteChoice.Nay -> t("Nay")
    VoteChoice.Abstain -> t("Abstain")
}

@Composable
@ReadOnlyComposable
fun bodyText(body: ParliamentBody): String = when (body) {
    ParliamentBody.RulesCommittee -> t("Rules Committee")
    ParliamentBody.AgendaCouncil -> t("Agenda Council")
    ParliamentBody.InterestPanel -> t("Interest Panel")
    ParliamentBody.ReviewPanel -> t("Review Panel")
    ParliamentBody.CoordinationCouncil -> t("Coordination Council")
    ParliamentBody.MpcCommittee -> t("Key Committee")
    ParliamentBody.FmaCommittee -> t("Finance Committee")
    ParliamentBody.OversightCommittee -> t("Oversight Committee")
    ParliamentBody.PolicyJury -> t("Policy Jury")
    ParliamentBody.ConfirmationJury -> t("Confirmation Jury")
}
