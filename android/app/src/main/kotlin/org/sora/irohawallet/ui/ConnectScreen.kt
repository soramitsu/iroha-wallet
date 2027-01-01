package org.sora.irohawallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.ConnectContent
import org.sora.irohawallet.core.ConnectModel
import org.sora.irohawallet.core.ConnectOffer
import org.sora.irohawallet.core.ConnectState
import org.sora.irohawallet.core.WalletLink
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.t

@Composable
fun ConnectScreen(screen: Screen) {
    val model = screen.connect
    val state by model.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        state.error?.let { screen.ReadProblem(it, t("Connection error")) }
        when (val connect = state.connect) {
            null -> PairForm(screen, model, state.isBusy)
            is ConnectState.Offered -> {
                Panel {
                    HeadingText(t("Approve connection?"))
                    OfferFacts(connect.offer)
                    HelperText(t("The app sees your account ID. It cannot sign anything without your approval."))
                }
                Answer(t("Reject"), t("Approve connection"), state.isBusy) { model.answerOffer(it) }
            }
            is ConnectState.Waiting -> {
                Panel {
                    HeadingText(t("Connected"))
                    OfferFacts(connect.offer)
                    LoadingRow(t("Waiting for a request from the app…"))
                }
                WalletButton(t("Disconnect"), model::close, Modifier.fillMaxWidth(), ButtonKind.Secondary)
            }
            is ConnectState.Asked -> {
                Panel {
                    val content = connect.request.content
                    HeadingText(if (content is ConnectContent.Transaction) t("Sign a transaction?") else t("Sign a message?"))
                    BodyText(t("Review the exact request before allowing the connected app to use this wallet."))
                    Fact(t("App"), connect.offer.appName ?: t("Unknown"))
                    when (content) {
                        is ConnectContent.Transaction -> TransactionFacts(content)
                        is ConnectContent.Message -> MessageFacts(content)
                    }
                    Fact(t("Size"), t("{count} bytes", "count" to numberText(connect.request.payloadBytes.toLong())))
                    Fact(t("Fingerprint"), connect.request.payloadHashHex, isId = true)
                }
                Answer(t("Reject"), t("Approve and sign"), state.isBusy) { model.answerRequest(connect.request.id, it) }
            }
            is ConnectState.Closed -> {
                Notice(
                    if (connect.rejected) t("IrohaConnect connection rejected.") else t("Disconnected"),
                    connect.error?.let { errorText(it) } ?: t("Nothing more can be asked through this connection."),
                    Tone.Neutral,
                )
                WalletButton(t("Pair again"), model::close, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PairForm(screen: Screen, model: ConnectModel, isBusy: Boolean) {
    var link by rememberSaveable { mutableStateOf("") }
    var isScanning by rememberSaveable { mutableStateOf(false) }
    val arrival = takeLink(screen, WalletLink.Kind.Pairing) { link = it }
    if (isScanning) {
        QrScanner(t("IrohaConnect Pairing"), t("Scan the code that the app shows."), { isScanning = false }) {
            isScanning = false
            link = it
            model.open(it)
        }
        return
    }
    WriteGate(screen, Ability.Connect)
    if (arrival == LinkArrival.Unreadable) Notice(t("Pairing link"), t("This is not an IrohaConnect link or code."), Tone.Danger)
    Panel {
        HeadingText(t("IrohaConnect Pairing"))
        BodyText(t("Connect an app to this wallet. You approve every request here."))
        WalletButton(
            t("Scan pairing QR"),
            { isScanning = true },
            Modifier.fillMaxWidth(),
            icon = WalletIcon.Camera,
            enabled = screen.canWrite(Ability.Connect),
        )
        WalletField(t("Pairing link"), link, { link = it }, singleLine = false)
        WalletButton(
            t("Open link"),
            { model.open(link) },
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
            enabled = link.isNotBlank() && screen.canWrite(Ability.Connect),
            busy = isBusy,
        )
    }
}

@Composable
private fun OfferFacts(offer: ConnectOffer) {
    Fact(t("App"), offer.appName ?: t("Unknown"))
    offer.appUrl?.let { Fact(t("Website"), it) }
    Fact(t("Relay"), offer.relay, isId = true)
    Fact(t("Network ID"), offer.networkId, isId = true)
    Fact(t("Pairing code"), offer.pairingDigest, isId = true)
    val wishes = mutableListOf<String>()
    if (offer.mayAskTransactions) wishes += t("Transactions")
    offer.messagePurposes.forEach { wishes += t("Messages for {purpose}", "purpose" to it) }
    Fact(t("The app may ask you to sign"), wishes.joinToString("\n").ifEmpty { t("Nothing") })
}

/** Every part of the transaction. The wallet refuses one that it could not show here. */
@Composable
private fun TransactionFacts(transaction: ConnectContent.Transaction) {
    transaction.instructions.forEachIndexed { index, instruction ->
        Fact(t("Instruction {number}", "number" to numberText(index + 1L)), instruction.name)
        instruction.fields.forEach { (name, value) -> Fact(name, value, isId = true) }
    }
    transaction.fees.forEach { FeeRow(it) }
    Fact(t("Fee payer"), transaction.sponsor ?: t("This account"), isId = transaction.sponsor != null)
    transaction.gasLimit?.let { FactRow(t("Execution limit"), numberText(it)) }
    transaction.metadata?.let { Fact(t("Attached data"), it, isId = true) }
    transaction.expiresAtMs?.let { FactRow(t("Expires at"), dateTimeText(it)) }
}

@Composable
private fun MessageFacts(message: ConnectContent.Message) {
    Fact(t("Purpose"), message.purpose)
    message.text?.let { Fact(t("Message"), it) } ?: HelperText(t("This message is not text. Here is how it begins."))
    if (message.text == null) MonoText(message.previewHex)
    HelperText(t("This signature uses a separate key and cannot move your assets."))
}

@Composable
private fun Answer(no: String, yes: String, isBusy: Boolean, onAnswer: (Boolean) -> Unit) {
    ButtonRow {
        WalletButton(no, { onAnswer(false) }, kind = ButtonKind.Secondary, enabled = !isBusy)
        WalletButton(yes, { onAnswer(true) }, busy = isBusy)
    }
}
