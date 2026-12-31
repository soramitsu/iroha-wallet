package org.sora.irohawallet.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import org.sora.irohawallet.core.ActionReview
import org.sora.irohawallet.core.ActionStep
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.SubscriptionChange
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.Disclosure
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

/** The review, approval and result of any write. It fills the page until it is answered. */
@Composable
fun ActionPage(screen: Screen, step: ActionStep) {
    val actions = screen.actions
    val title = when (step) {
        is ActionStep.Waiting -> t("Not confirmed yet")
        is ActionStep.Finished -> t("Done")
        is ActionStep.Rejected -> t("Rejected")
        is ActionStep.Failed -> t("Nothing was signed")
        else -> t("Check before you sign")
    }
    Page(title, screen) {
        when (step) {
            ActionStep.Idle -> Unit
            is ActionStep.Preparing -> {
                ActionSummary(step.action)
                Panel { LoadingRow(t("Checking the details and network fee…")) }
                WalletButton(t("Cancel"), actions::dismiss, Modifier.fillMaxWidth(), ButtonKind.Secondary)
            }
            is ActionStep.Reviewing -> Review(screen, step.review, step.feeChanged, isBusy = false)
            is ActionStep.Confirming -> Review(screen, step.review, feeChanged = false, isBusy = true)
            is ActionStep.Waiting -> {
                ActionSummary(step.review.action)
                Notice(
                    t("Waiting for the network"),
                    t("It was sent, but the network has not confirmed it yet. Checking again will not send it twice."),
                    Tone.Warning,
                )
                Panel { Fact(t("Transaction ID"), step.hash, isId = true) }
                WalletButton(t("Check again"), actions::confirm, Modifier.fillMaxWidth(), busy = step.isChecking)
                WalletButton(t("Close"), actions::dismiss, Modifier.fillMaxWidth(), ButtonKind.Secondary)
            }
            is ActionStep.Finished -> {
                ActionSummary(step.review.action)
                Notice(
                    t("Recorded in block {height}.", "height" to numberText(step.result.blockHeight)),
                    t("The block is final, so this cannot be undone."),
                    Tone.Success,
                )
                Panel {
                    Fact(t("Transaction ID"), step.result.hash, isId = true)
                    Fact(t("Block hash"), step.result.blockHash, isId = true)
                    CopyButton(step.result.hash, t("Copy transaction ID"))
                }
                val isPayment = step.review.action is WalletAction.Transfer
                WalletButton(
                    t("Done"),
                    {
                        actions.dismiss()
                        if (isPayment) screen.navigator.select(Navigator.HOME)
                    },
                    Modifier.fillMaxWidth(),
                )
                WalletButton(
                    t("View all activity"),
                    {
                        actions.dismiss()
                        screen.navigator.open(WalletFeature.Activity)
                    },
                    Modifier.fillMaxWidth(),
                    ButtonKind.Secondary,
                )
            }
            is ActionStep.Rejected -> {
                ActionSummary(step.review.action)
                Notice(
                    t("The network did not accept it."),
                    step.reason ?: t("Nothing moved. Only the network fee may have been charged."),
                    Tone.Danger,
                )
                Panel { Fact(t("Transaction ID"), step.hash, isId = true) }
                WalletButton(t("Close"), actions::dismiss, Modifier.fillMaxWidth())
            }
            is ActionStep.Failed -> {
                ActionSummary(step.action)
                Notice(t("Nothing was signed"), errorText(step.error), Tone.Danger)
                ButtonRow {
                    WalletButton(t("Back"), actions::dismiss, kind = ButtonKind.Secondary)
                    WalletButton(t("Try again"), { actions.prepare(step.action) })
                }
            }
        }
    }
}

@Composable
private fun Review(screen: Screen, review: ActionReview, feeChanged: Boolean, isBusy: Boolean) {
    var isExpired by remember(review.token) { mutableStateOf(System.currentTimeMillis() >= review.expiresAtMs) }
    LaunchedEffect(review.token) {
        delay((review.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0))
        isExpired = true
    }
    var isOpen by rememberSaveable { mutableStateOf(false) }
    if (feeChanged) {
        Notice(
            t("Network fee updated"),
            t("The network fee changed. Check the new total before signing."),
            Tone.Warning,
        )
    }
    ActionSummary(review.action)
    Panel {
        LabelText(t("Most that can leave this wallet"))
        review.maximumDebits.forEach {
            BodyText(amountText(it.amount, it.assetId), color = WalletColor.textStrong.color, style = WalletType.heading.figures)
        }
        RowDivider()
        review.action.debit?.let { FactRow(t("Amount"), amountText(it.amount, it.assetId)) }
        review.fees.forEach { FeeRow(it) }
        HelperText(t("These are the maximum amounts you authorize. The final fee may be lower."))
        review.facts.forEach { FactLine(it) }
    }
    Disclosure(t("Technical details"), isOpen, { isOpen = !isOpen }) {
        Fact(t("Signer"), review.session.accountId, isId = true)
        Fact(t("Network ID"), review.networkId, isId = true)
        Fact(t("Torii endpoint"), review.session.server.origin, isId = true)
        review.maximumDebits.forEach { Fact(t("Asset ID"), it.assetId, isId = true) }
    }
    if (isExpired && !isBusy) {
        Notice(t("Review timed out"), t("This review timed out. Go back and check it again."), Tone.Warning)
    }
    if (isBusy) HelperText(t("Signing and waiting for the network to confirm…"))
    ButtonRow {
        WalletButton(t("Back"), screen.actions::dismiss, kind = ButtonKind.Secondary, enabled = !isBusy)
        if (isExpired && !isBusy) {
            WalletButton(
                t("Check again"),
                {
                    screen.actions.dismiss()
                    screen.actions.prepare(review.action)
                },
            )
        } else {
            WalletButton(confirmLabel(review.action), screen.actions::confirm, busy = isBusy)
        }
    }
}

@Composable
private fun confirmLabel(action: WalletAction): String = when (action) {
    is WalletAction.Transfer -> t("Confirm and send")
    else -> t("Approve and sign")
}

@Composable
private fun FactLine(fact: ReviewFact) = when (fact) {
    is ReviewFact.CreatedId -> Fact(t("New ID"), fact.id, isId = true)
    is ReviewFact.Receives -> FactRow(t("You will receive"), amountText(fact.amount.amount, fact.amount.assetId))
    is ReviewFact.NextCharge -> FactRow(t("Next charge"), dateTimeText(fact.atMs))
    is ReviewFact.LastBlock -> FactRow(t("Expires at"), t("Block height") + " " + numberText(fact.height))
}

/** What will happen, first in one line and then with every ID and number that is signed. */
@Composable
private fun ActionSummary(action: WalletAction) {
    Panel {
        HeadingText(actionTitle(action))
        when (action) {
            is WalletAction.Transfer -> {
                AccountLine(action.recipient, name = t("Recipient"))
                MonoText(action.recipient)
                if (action.memo.isNotEmpty()) Fact(t("Memo"), action.memo)
            }
            is WalletAction.Stake -> {
                Fact(t("Validator"), action.validator, isId = true)
                Fact(t("Peer ID"), action.peerId, isId = true)
                action.commissionBasisPoints?.let { FactRow(t("Commission"), commissionText(it)) }
                FactRow(t("Lane"), action.laneId.toString())
            }
            is WalletAction.ClaimRewards -> Fact(t("Lane"), action.laneId.toString())
            is WalletAction.WithdrawStake -> {
                Fact(t("Validator"), action.validator, isId = true)
                Fact(t("Unstake request"), action.requestId, isId = true)
            }
            is WalletAction.Subscribe -> {
                Fact(t("Plan ID"), action.plan.id, isId = true)
                Fact(t("Provider"), action.plan.provider, isId = true)
                Fact(t("Price"), planPrice(action.plan))
            }
            is WalletAction.ChangeSubscription -> Fact(t("Subscription NFT ID"), action.subscriptionId, isId = true)
            is WalletAction.BondCitizenship -> Fact(t("Your bond"), amountText(action.amount, action.assetId))
            WalletAction.LeaveParliament -> BodyText(t("Your whole bond comes back"))
            is WalletAction.ProposeQuestion -> {
                Fact(t("Title"), action.title)
                Fact(t("Question"), action.question)
                Fact(t("Voting blocks"), t("{start} to {end}", "start" to numberText(action.startHeight), "end" to numberText(action.endHeight)))
            }
            is WalletAction.CastBallot -> {
                Fact(t("Question"), action.title ?: action.referendumId)
                Fact(t("Your vote"), choiceText(action.choice))
                Fact(t("Vote reference"), action.referendumId, isId = true)
                Fact(t("How long to lock it"), t("{count} blocks", "count" to numberText(action.durationBlocks)))
                HelperText(t("You get the full amount back"))
            }
            is WalletAction.StrengthenBallot -> {
                Fact(t("Question"), action.title ?: action.referendumId)
                BodyText(t("Your side stays the same."))
                Fact(t("Vote reference"), action.referendumId, isId = true)
                Fact(t("How long to lock it"), t("{count} blocks", "count" to numberText(action.durationBlocks)))
            }
            is WalletAction.AnswerDuty -> {
                action.duty.body?.let { Fact(t("Body"), bodyText(it)) }
                Fact(t("Reference"), action.duty.attemptId, isId = true)
                action.resultRoot?.let { Fact(t("Result reference"), it, isId = true) }
            }
            is WalletAction.OpenSale -> Fact(t("For sale"), amountText(action.amount, action.assetId))
            is WalletAction.MoveCase -> {
                Fact(t("Case code"), action.caseId, isId = true)
                action.buyerAmount?.let { Fact(t("Buyer receives"), it.shown().text) }
                action.sellerAmount?.let { Fact(t("Seller receives"), it.shown().text) }
                action.evidence.forEach { Fact(t("Evidence files"), it, isId = true) }
            }
            is WalletAction.StartMeeting -> {
                val plan = action.meeting.plan
                Fact(t("Meeting title"), plan.title.ifEmpty { t("Untitled meeting") })
                Fact(t("Scheduled start"), dateTimeText(plan.startsAtMs))
                Fact(t("Meeting code"), action.meeting.invite.callId, isId = true)
            }
            is WalletAction.JoinMeeting -> {
                Fact(t("Meeting title"), action.meeting.title ?: t("Untitled meeting"))
                Fact(t("Host wallet"), action.meeting.hostAccountId, isId = true)
                Fact(t("Meeting code"), action.meeting.callId, isId = true)
            }
            is WalletAction.EndMeeting -> {
                Fact(t("Meeting title"), action.title.ifEmpty { t("Untitled meeting") })
                Fact(t("Meeting code"), action.callId, isId = true)
                HelperText(t("This ends the meeting for everyone."))
            }
            is WalletAction.JoinCloudLease -> {
                Fact(t("Repository"), action.query.repository)
                Fact(t("Revision"), action.query.revision, isId = true)
                Fact(t("Service name"), action.serviceName)
            }
        }
    }
}

@Composable
private fun actionTitle(action: WalletAction): String = when (action) {
    is WalletAction.Transfer -> t("Send {amount}", "amount" to amountText(action.amount, action.assetId))
    is WalletAction.Stake -> t("Stake {amount}", "amount" to amountText(action.amount, XOR_ASSET_ID))
    is WalletAction.ClaimRewards -> t("Claim Rewards")
    is WalletAction.WithdrawStake -> t("Withdraw unstaked XOR")
    is WalletAction.Subscribe -> t("Subscribe to plan")
    is WalletAction.ChangeSubscription -> changeText(action.change)
    is WalletAction.BondCitizenship ->
        if (action.current.isZero) t("Lock the bond and become a citizen") else t("Add to your bond")
    WalletAction.LeaveParliament -> t("Leave Parliament")
    is WalletAction.ProposeQuestion -> t("Propose a question")
    is WalletAction.CastBallot -> t("Vote")
    is WalletAction.StrengthenBallot -> t("Strengthen your vote")
    is WalletAction.AnswerDuty -> when (action.duty.kind) {
        DutyKind.AnswerInvitation -> if (action.accept) t("Accept seat") else t("Decline seat")
        DutyKind.RecordAbsence -> t("Record my absence")
        DutyKind.EndorseFinding -> t("Endorse finding")
        DutyKind.PrivateBallot -> t("Seat")
    }
    is WalletAction.OpenSale -> t("Start a protected sale")
    is WalletAction.MoveCase -> moveText(action.move)
    is WalletAction.StartMeeting -> t("New meeting")
    is WalletAction.JoinMeeting -> t("Join meeting")
    is WalletAction.EndMeeting -> t("End meeting")
    is WalletAction.JoinCloudLease -> t("Join shared lease")
}

@Composable
fun changeText(change: SubscriptionChange): String = when (change) {
    SubscriptionChange.Pause -> t("Pause")
    SubscriptionChange.Resume -> t("Resume")
    SubscriptionChange.CancelAtPeriodEnd -> t("Cancel at period end")
    SubscriptionChange.Keep -> t("Keep subscription")
    SubscriptionChange.ChargeNow -> t("Charge now")
}

@Composable
fun moveText(move: CaseMove): String = when (move) {
    CaseMove.Accept -> t("Accept as buyer")
    CaseMove.MarkPaid -> t("Mark payment as sent")
    CaseMove.Release -> t("Release funds to buyer")
    CaseMove.Cancel -> t("Cancel sale")
    CaseMove.OpenDispute -> t("Go to court")
    CaseMove.Rule -> t("Record decision")
}
