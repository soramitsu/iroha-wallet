package org.sora.irohawallet.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.sora.irohawallet.core.PaymentRequest
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.XOR_SCALE
import org.sora.irohawallet.core.atMost
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.ButtonRow
import org.sora.irohawallet.design.CrestSize
import org.sora.irohawallet.design.Disclosure
import org.sora.irohawallet.design.KamonCrest
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.SegmentedControl
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

@Composable
fun ReceiveScreen(screen: Screen) {
    val context = LocalContext.current
    val locale = currentLocale
    val accountId = screen.session.accountId
    var asksAmount by rememberSaveable { mutableStateOf(false) }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val quantity = Quantity.parseInput(amount, locale)
    val isAmountWrong = amount.isNotBlank() && (quantity == null || quantity.isZero || !quantity.fitsScale(XOR_SCALE))
    val request = if (asksAmount && quantity != null && !isAmountWrong) {
        PaymentRequest(accountId, XOR_ASSET_ID, quantity, note.trim().ifEmpty { null })
    } else {
        PaymentRequest(accountId)
    }
    val code by produceState<Result<String>>(Result.success(accountId), request) {
        value = try {
            Result.success(screen.service.paymentCode(screen.session, request))
        } catch (cause: WalletException) {
            Result.failure(cause)
        }
    }
    val text = code.getOrDefault(accountId)

    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        SegmentedControl(
            listOf(false to t("Account ID"), true to t("Ask for an amount")),
            asksAmount,
            { asksAmount = it },
        )
        Panel {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WalletSpace.x3),
            ) {
                QrCode(text, t("Wallet address QR code"), Modifier.widthIn(max = 280.dp).fillMaxWidth())
                request.amount?.let {
                    BodyText(amountText(it, XOR_ASSET_ID), color = WalletColor.textStrong.color, style = WalletType.heading.figures)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(WalletSpace.x3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KamonCrest(accountId, size = CrestSize.Medium)
                    Column {
                        BodyText(screen.wallet.name, color = WalletColor.textStrong.color, style = WalletType.strong.text)
                        BodyText(screen.session.network.label, color = WalletColor.textMuted.color)
                    }
                }
                Text(
                    accountId,
                    color = WalletColor.text.color,
                    style = monoStyle,
                    textAlign = TextAlign.Center,
                )
            }
            ButtonRow {
                CopyButton(accountId, t("Copy address"), kind = ButtonKind.Primary)
                WalletButton(
                    t("Share"),
                    {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        context.startActivity(Intent.createChooser(send, null))
                    },
                    kind = ButtonKind.Secondary,
                )
            }
        }
        if (asksAmount) {
            Panel {
                WalletField(
                    t("Amount (XOR)"),
                    amount,
                    { amount = it },
                    errorText = if (isAmountWrong) t("Enter an amount such as 150 or 150.5.") else null,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                WalletField(
                    t("Note (optional)"),
                    note,
                    { note = it.atMost(PaymentRequest.MAX_NOTE) },
                    hint = t("The payer sees this note before paying."),
                )
                code.exceptionOrNull()?.let {
                    ErrorNotice((it as? WalletException)?.error ?: WalletError.Unexpected, t("The code could not be made"))
                }
            }
        }
        BodyText(
            t("Share this address with the sender. Make sure they use the same network."),
            color = WalletColor.textMuted.color,
        )
        Disclosure(t("Technical details"), isOpen, { isOpen = !isOpen }) {
            Fact(t("I105 Account ID"), accountId, isId = true)
            screen.connection.status?.networkId?.let { Fact(t("Network ID"), it, isId = true) }
            Fact(t("Network prefix"), screen.session.network.addressPrefix.toString())
        }
    }
}

