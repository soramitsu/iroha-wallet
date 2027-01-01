package org.sora.irohawallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.CaseRole
import org.sora.irohawallet.core.CaseStatus
import org.sora.irohawallet.core.EscrowCase
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.asWalletError
import org.sora.irohawallet.core.splitForBuyer
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

@Composable
fun CourtsScreen(screen: Screen) =
    screen.Loaded(screen.load("courts") { screen.service.courts(screen.session) }) { overview ->
        WriteGate(screen, Ability.Escrow)
        overview.docket?.let { docket ->
            HeadingText(t("Cases waiting for you"))
            if (docket.isEmpty()) {
                Panel { EmptyNote(t("No open disputes"), t("A case appears here when a buyer or a seller goes to court."), WalletIcon.Courts) }
            } else {
                ListPanel(docket) { CaseEntry(screen, it) }
            }
        }
        HeadingText(t("Your cases"))
        if (overview.cases.isEmpty()) {
            Panel { EmptyNote(t("No cases yet"), t("Start a protected sale, or open a case code from a seller."), WalletIcon.Courts) }
        } else {
            ListPanel(overview.cases) { CaseEntry(screen, it) }
        }
        FindCase(screen)
        SaleForm(screen)
    }

@Composable
private fun CaseEntry(screen: Screen, case: EscrowCase) {
    var isOpen by rememberSaveable(case.id) { mutableStateOf(false) }
    Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
        val other = if (case.role == CaseRole.Buyer) case.seller else case.buyer
        AccountLine(other ?: case.seller, name = if (case.role == CaseRole.Buyer) t("Seller") else t("Buyer"))
        // The asset can be any, and its ID is long, so the amount has a line of its own.
        FactRow(t("Amount"), amountText(case.amount, case.assetId))
        StatusBadge(
            statusText(case.status),
            tone = when (case.status) {
                CaseStatus.Disputed -> Tone.Warning
                CaseStatus.Released, CaseStatus.Resolved -> Tone.Success
                else -> Tone.Neutral
            },
        )
        nextStepText(case)?.let { HelperText(it) }
        if (isOpen) CaseDetails(screen, case)
        WalletButton(
            if (isOpen) t("Show less") else t("Case details"),
            { isOpen = !isOpen },
            Modifier.fillMaxWidth(),
            if (isOpen) ButtonKind.Ghost else ButtonKind.Secondary,
        )
    }
}

@Composable
private fun CaseDetails(screen: Screen, case: EscrowCase) {
    var evidence by rememberSaveable(case.id) { mutableStateOf(emptyList<String>()) }
    FactRow(t("Date"), dateTimeText(case.createdAtMs))
    if (case.evidenceCount > 0) HelperText(t("Evidence files on record: {count}", "count" to case.evidenceCount))
    Fact(t("Case code"), case.id, isId = true)
    CopyButton(case.id, t("Copy case code"))
    case.ruling?.let {
        RowDivider()
        BodyText(t("Decision of the court"), color = WalletColor.textStrong.color, style = WalletType.strong.text)
        FactRow(t("Buyer receives"), amountText(it.buyerAmount, case.assetId))
        FactRow(t("Seller receives"), amountText(it.sellerAmount, case.assetId))
    }
    if (CaseMove.OpenDispute in case.moves || CaseMove.Rule in case.moves) {
        EvidencePicker(screen, t("Evidence (optional)"), evidence, { evidence = it })
    }
    case.moves.filterNot { it == CaseMove.Rule }.forEach { move ->
        ActionButton(
            screen,
            moveText(move),
            Ability.Escrow,
            WalletAction.MoveCase(case.id, move, if (move == CaseMove.OpenDispute) evidence else emptyList()),
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
        )
    }
    if (CaseMove.Rule in case.moves) RulingForm(screen, case, evidence)
}

@Composable
private fun RulingForm(screen: Screen, case: EscrowCase, evidence: List<String>) {
    var buyerAmount by rememberSaveable(case.id) { mutableStateOf("") }
    // Nothing at all is a fair answer for one side, so zero is allowed here.
    val split = Quantity.parseInput(buyerAmount, currentLocale)?.let { splitForBuyer(case.amount, it) }
    BodyText(t("Divide the locked funds between both sides. The two parts always add up to the total."))
    WalletField(
        t("Buyer receives"),
        buyerAmount,
        { buyerAmount = it },
        errorText = if (buyerAmount.isNotBlank() && split == null) t("Enter an amount up to the total.") else null,
    )
    split?.let { FactRow(t("Seller receives"), amountText(it.second, case.assetId)) }
    ActionButton(
        screen,
        t("Record decision"),
        Ability.Escrow,
        split?.let { WalletAction.MoveCase(case.id, CaseMove.Rule, evidence, it.first, it.second) },
        Modifier.fillMaxWidth(),
        ButtonKind.Secondary,
    )
}

@Composable
private fun FindCase(screen: Screen) {
    var code by rememberSaveable { mutableStateOf("") }
    var isLooking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<EscrowCase?>(null) }
    var problem by remember { mutableStateOf<WalletError?>(null) }
    var isMissing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    HeadingText(t("Have a case code?"))
    Panel {
        WalletField(
            t("Case code"),
            code,
            {
                code = it
                found = null
                isMissing = false
            },
            hint = t("Paste the code the seller sent you. It starts with {start}", "start" to "hash:"),
            singleLine = false,
        )
        WalletButton(
            t("Open case"),
            {
                isLooking = true
                problem = null
                scope.launch {
                    try {
                        found = screen.service.courtCase(screen.session, code.trim())
                        isMissing = found == null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (cause: Exception) {
                        problem = cause.asWalletError()
                    } finally {
                        isLooking = false
                    }
                }
            },
            Modifier.fillMaxWidth(),
            ButtonKind.Secondary,
            enabled = code.isNotBlank(),
            busy = isLooking,
        )
        if (isMissing) HelperText(t("No open case has this code. It may be taken or finished."))
        problem?.let { screen.ReadProblem(it) }
    }
    found?.let { case -> ListPanel(listOf(case)) { CaseEntry(screen, it) } }
}

@Composable
private fun SaleForm(screen: Screen) {
    val holdings by screen.load("holdings") { screen.service.holdings(screen.session) }.state.collectAsStateWithLifecycle()
    var amount by rememberSaveable { mutableStateOf("") }
    var assetId by rememberSaveable { mutableStateOf(XOR_ASSET_ID) }
    val sendable = holdings.value.orEmpty().filter { it.isGlobal }
    val balance = sendable.firstOrNull { it.assetId == assetId }?.quantity
    val quantity = usableAmount(amount, balance, assetId)
    HeadingText(t("Start a protected sale"))
    Panel {
        BodyText(t("You lock what you are selling. The buyer pays you directly, and you release it when the money arrives."))
        AssetPicker(sendable, assetId, holdings.isLoading) { assetId = it }
        AmountField(t("For sale"), amount, { amount = it }, balance = balance, assetId = assetId)
        ActionButton(
            screen,
            t("Lock funds"),
            Ability.Escrow,
            quantity?.let { WalletAction.OpenSale(assetId, it) },
            Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun statusText(status: CaseStatus): String = when (status) {
    CaseStatus.Open -> t("Waiting for buyer")
    CaseStatus.Accepted -> t("Buyer joined")
    CaseStatus.PaymentSent -> t("Payment sent")
    CaseStatus.Disputed -> t("In court")
    CaseStatus.Released -> t("Funds released")
    CaseStatus.Cancelled -> t("Canceled")
    CaseStatus.Resolved -> t("Decision")
    CaseStatus.Locked, CaseStatus.DrawnDown -> t("Locked")
    CaseStatus.Expired -> t("Expired")
}

@Composable
private fun nextStepText(case: EscrowCase): String? = when (case.status) {
    CaseStatus.Open -> if (case.role == CaseRole.Seller) {
        t("Send the case code to your buyer. You can cancel until they pay.")
    } else {
        t("Accept to become the buyer. The funds are already locked for you.")
    }
    CaseStatus.Accepted -> if (case.role == CaseRole.Buyer) {
        t("Pay the seller as you agreed, then mark the payment as sent.")
    } else {
        t("The buyer now pays you directly, outside this wallet.")
    }
    CaseStatus.PaymentSent -> if (case.role == CaseRole.Seller) {
        t("Check that the payment arrived, then release the funds.")
    } else {
        t("The seller checks your payment. If nothing happens, you can go to court.")
    }
    CaseStatus.Disputed -> t("The funds are frozen until a court member decides.")
    CaseStatus.Locked, CaseStatus.DrawnDown ->
        t("These funds are locked under a separate agreement. This wallet shows the lock but cannot change it.")
    else -> null
}
