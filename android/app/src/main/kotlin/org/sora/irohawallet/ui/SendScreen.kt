package org.sora.irohawallet.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.Holding
import org.sora.irohawallet.core.SendForm
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.asWalletError
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

private val FormSaver = listSaver<SendForm, String?>(
    save = { listOf(it.recipient, it.assetId, it.amount, it.memo) },
    restore = { SendForm(it[0].orEmpty(), it[1], it[2].orEmpty(), it[3].orEmpty()) },
)

@Composable
fun SendScreen(screen: Screen) {
    val holdings = screen.load("holdings") { screen.service.holdings(screen.session) }
    val state by holdings.state.collectAsStateWithLifecycle()
    var form by rememberSaveable(stateSaver = FormSaver) { mutableStateOf(SendForm(assetId = XOR_ASSET_ID)) }
    var isScanning by rememberSaveable { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<WalletError?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(holdings) { holdings.refreshIfStale(screen.actions.lastWriteAtMs) }
    val locale = currentLocale
    val sendable = state.value.orEmpty().filter { it.isGlobal }
    val holding = sendable.firstOrNull { it.assetId == form.assetId }

    fun attempt(work: suspend () -> Unit) {
        if (isChecking) return
        isChecking = true
        problem = null
        scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (cause: Exception) {
                problem = cause.asWalletError()
            } finally {
                isChecking = false
            }
        }
    }

    if (isScanning) {
        QrScanner(
            title = t("Scan payment QR"),
            description = t("Scan a wallet address QR."),
            onClose = { isScanning = false },
        ) { text ->
            isScanning = false
            attempt { form = form.filledFrom(screen.service.readPaymentCode(screen.session, text)) }
        }
        return
    }

    if (state.error == WalletError.AccountNotOnLedger || (state.value != null && sendable.isEmpty())) {
        Panel {
            EmptyNote(t("No assets yet. Receive funds to get started."), icon = WalletIcon.Receive) {
                WalletButton(t("Receive funds"), { screen.navigator.select(Place.Feature(WalletFeature.Receive)) })
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        Panel {
            WalletField(
                t("Recipient"),
                form.recipient,
                {
                    form = form.copy(recipient = it)
                    problem = null
                },
                hint = t("Paste a wallet address or enter a registered alias."),
                keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                singleLine = false,
            )
            WalletButton(
                t("Scan payment QR"),
                { isScanning = true },
                Modifier.fillMaxWidth(),
                kind = ButtonKind.Secondary,
                icon = WalletIcon.Camera,
            )
            AssetPicker(sendable, form.assetId, state.isLoading) { form = form.copy(assetId = it) }
            WalletField(
                t("Amount"),
                form.amount,
                { form = form.copy(amount = it) },
                errorText = form.amountProblem(locale, holding?.quantity)?.let { problemText(it) },
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = WalletType.heading.figures.copy(fontSize = 24.sp),
                trailing = { BodyText(assetName(form.assetId, holding?.name), color = WalletColor.textMuted.color) },
            )
            WalletField(
                t("Memo (optional)"),
                form.memo,
                { form = form.copy(memo = it.take(SendForm.MAX_MEMO)) },
                hint = t("Everyone can read a memo on the ledger."),
                singleLine = false,
            )
        }
        state.error?.let { screen.ReadProblem(it, t("Balances unavailable"), holdings::refresh) }
        problem?.let { Notice(t("Check the recipient"), errorText(it), Tone.Danger) }
        WriteGate(screen, Ability.Transfer)
        HelperText(t("Your network fee and maximum total will appear before you send."))
        WalletButton(
            if (isChecking) t("Checking recipient and fee…") else t("Review payment"),
            {
                attempt {
                    val recipient = screen.service.resolveRecipient(screen.session, form.recipient)
                    val amount = requireNotNull(form.quantity(locale))
                    screen.actions.prepare(
                        WalletAction.Transfer(recipient, requireNotNull(form.assetId), amount, form.memo.trim()),
                    )
                }
            },
            Modifier.fillMaxWidth(),
            enabled = form.isReady(locale, holding?.quantity) && screen.canWrite(Ability.Transfer),
            busy = isChecking,
        )
    }
}

/** One choice from the assets this wallet holds, each with its balance. */
@Composable
fun AssetPicker(holdings: List<Holding>, selected: String?, isLoading: Boolean, onSelect: (String) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val current = holdings.firstOrNull { it.assetId == selected }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LabelText(t("Asset"))
        val state = if (isOpen) t("Show less") else t("Change")
        Panel(padding = PaddingValues(0.dp), spacing = 0.dp) {
            val rows = if (isOpen || current == null) holdings else listOf(current)
            if (rows.isEmpty()) {
                if (isLoading) LoadingRow() else EmptyNote(t("This wallet has nothing to send yet."))
            }
            rows.forEachIndexed { index, holding ->
                if (index > 0) RowDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.DropdownList) {
                            if (isOpen) onSelect(holding.assetId)
                            isOpen = !isOpen
                        }
                        .semantics { stateDescription = state }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = WalletSpace.x3, vertical = WalletSpace.x2),
                    horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KamonCrest(holding.assetId)
                    Column(Modifier.weight(1f)) {
                        BodyText(
                            assetName(holding.assetId, holding.name),
                            color = WalletColor.textStrong.color,
                            style = WalletType.strong.text,
                        )
                        HelperText(shortId(holding.assetId), maxLines = 1)
                    }
                    BodyText(holding.quantity.shown().text, style = WalletType.strong.figures)
                    if (holding.assetId == selected && isOpen) {
                        LineIcon(WalletIcon.Check, WalletColor.accentStrong.color, size = 18.dp)
                    }
                }
            }
        }
    }
}

/** Says why an action cannot be taken, or shows nothing when it can. */
@Composable
fun WriteGate(screen: Screen, ability: Ability) {
    val connection = screen.connection
    val status = connection.status
    val reason = when {
        ability !in screen.service.abilities -> t("This action is not available in this app yet.")
        connection.isChecking -> t("Wait for endpoint capability inspection to finish.")
        status == null -> errorText(connection.error ?: WalletError.Offline)
        status.identity != EndpointIdentity.Matched -> identityText(status.identity)
        !status.canWrite -> errorText(WalletError.ServerIsReadOnly)
        ability !in status.offered -> t("This network does not offer this yet.")
        else -> return
    }
    Notice(t("Not available now"), reason, Tone.Neutral)
}
