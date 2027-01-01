package org.sora.irohawallet.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.CloudLease
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.CloudPoolStatus
import org.sora.irohawallet.core.CloudStorage
import org.sora.irohawallet.core.VpnExit
import org.sora.irohawallet.core.VpnReceiptStatus
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.asWalletError
import org.sora.irohawallet.core.shortId
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.LabelText
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.SegmentedControl
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

private val REPOSITORY = Regex("[\\w.-]{1,96}/[\\w.-]{1,96}")
private val COMMIT = Regex("[0-9a-f]{40}")
private val SERVICE_NAME = Regex("[a-z0-9_-]{1,64}")

@Composable
fun CloudScreen(screen: Screen) {
    var repository by rememberSaveable { mutableStateOf("") }
    var revision by rememberSaveable { mutableStateOf("") }
    var storage by rememberSaveable { mutableStateOf(CloudStorage.Hot) }
    var hours by rememberSaveable { mutableStateOf("24") }
    var service by rememberSaveable { mutableStateOf("") }
    var isReading by remember { mutableStateOf(false) }
    var hasRead by remember { mutableStateOf(false) }
    var lease by remember { mutableStateOf<CloudLease?>(null) }
    var problem by remember { mutableStateOf<WalletError?>(null) }
    val scope = rememberCoroutineScope()
    val term = hours.toLongOrNull()?.takeIf { it in 1..8_760 }
    val query = if (REPOSITORY.matches(repository.trim()) && COMMIT.matches(revision.trim()) && term != null) {
        CloudLeaseQuery(repository.trim(), revision.trim(), storage, term)
    } else {
        null
    }

    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        BodyText(t("Join one immutable model source and inspect its authoritative lease state on Torii."))
        Panel {
            HeadingText(t("Hugging Face shared leases"))
            WalletField(
                t("Hugging Face repository"), repository, { repository = it },
                hint = "owner/model",
                errorText = if (repository.isNotBlank() && !REPOSITORY.matches(repository.trim())) t("Use the form owner/model.") else null,
            )
            WalletField(
                t("Pinned revision"), revision, { revision = it },
                hint = t("40-character lowercase commit OID"),
                errorText = if (revision.length >= 40 && !COMMIT.matches(revision.trim())) t("40-character lowercase commit OID") else null,
                singleLine = false,
            )
            LabelText(t("Storage class"))
            SegmentedControl(CloudStorage.entries.map { it to storageText(it) }, storage, { storage = it })
            WalletField(
                t("Lease term (hours)"), hours, { hours = it },
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            WalletButton(
                t("Show lease"),
                {
                    val asked = query ?: return@WalletButton
                    isReading = true
                    problem = null
                    scope.launch {
                        try {
                            lease = screen.service.cloudLease(screen.session, asked)
                            hasRead = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (cause: Exception) {
                            problem = cause.asWalletError()
                        } finally {
                            isReading = false
                        }
                    }
                },
                Modifier.fillMaxWidth(),
                enabled = query != null,
                busy = isReading,
            )
        }
        problem?.let { screen.ReadProblem(it) }
        val found = lease
        if (hasRead && problem == null) {
            if (found == null || found.poolStatus == null) {
                Panel { EmptyNote(t("No lease pool yet"), icon = WalletIcon.Cloud) }
            } else {
                LeasePanel(screen, found, query, service) { service = it }
            }
        }
    }
}

@Composable
private fun LeasePanel(screen: Screen, lease: CloudLease, query: CloudLeaseQuery?, service: String, onService: (String) -> Unit) {
    Panel {
        HeadingText(lease.repository)
        lease.poolStatus?.let {
            StatusBadge(poolText(it), tone = if (it == CloudPoolStatus.Active) Tone.Success else Tone.Neutral)
        }
        lease.poolFee?.let { FactRow(t("Fee"), amountText(it, lease.poolAssetId)) }
        lease.activeMembers?.let { FactRow(t("Members"), numberText(it.toLong())) }
        lease.windowEndsAtMs?.let { FactRow(t("Ends"), dateTimeText(it)) }
        lease.totalPaid?.let { FactRow(t("Paid"), amountText(it, lease.poolAssetId)) }
        Fact(t("Revision"), lease.revision, isId = true)
        if (lease.isMember) {
            Notice(t("You are a member"), t("Leaving and renewing are not available in this app yet."), Tone.Success)
        } else {
            val fee = lease.poolFee
            val assetId = lease.poolAssetId
            WalletField(
                t("Service name"), service, onService,
                errorText = if (service.isNotEmpty() && !SERVICE_NAME.matches(service)) {
                    t("Use lowercase letters, digits, dashes and underscores.")
                } else {
                    null
                },
            )
            WriteGate(screen, Ability.CloudLease)
            ActionButton(
                screen,
                t("Join shared lease"),
                Ability.CloudLease,
                if (query != null && fee != null && assetId != null && SERVICE_NAME.matches(service)) {
                    WalletAction.JoinCloudLease(query, service, assetId, fee)
                } else {
                    null
                },
                Modifier.fillMaxWidth(),
                ButtonKind.Secondary,
            )
        }
    }
}

@Composable
private fun storageText(storage: CloudStorage): String = when (storage) {
    CloudStorage.Hot -> t("Hot")
    CloudStorage.Warm -> t("Warm")
    CloudStorage.Cold -> t("Cold")
}

@Composable
private fun poolText(status: CloudPoolStatus): String = when (status) {
    CloudPoolStatus.Active -> t("Active")
    CloudPoolStatus.Draining -> t("Closing")
    CloudPoolStatus.Expired -> t("Expired")
    CloudPoolStatus.Retired -> t("Finished")
}

@Composable
fun VpnScreen(screen: Screen) =
    screen.Loaded(screen.load("vpn") { screen.service.vpn(screen.session) }) { overview ->
        val context = LocalContext.current
        Panel {
            HeadingText(if (overview.available) t("VPN ready") else t("VPN unavailable"))
            BodyText(
                if (overview.available) {
                    t("The network offers private connections.")
                } else {
                    t("The network does not offer private connections now.")
                },
            )
            if (overview.exits.isNotEmpty()) {
                val names = mutableListOf<String>()
                overview.exits.forEach { names += exitText(it) }
                Fact(t("Exits"), names.joinToString(" · "))
            }
            overview.leaseSeconds?.let { FactRow(t("Session length"), spanText(it * 1_000)) }
            overview.billingLabel?.let { FactRow(t("Fee"), it) }
            overview.relay?.let { Fact(t("Relay endpoint"), it, isId = true) }
        }
        // Iroha's own tunnel program (tools/sora-vpn-helper) runs only on Linux.
        Notice(
            t("Connecting works only on Linux for now"),
            t("Sora VPN connects only from the Linux wallet for now. This app shows the status and your receipts."),
            Tone.Neutral,
        )
        HeadingText(t("Recent VPN receipts"))
        val receipts = overview.receipts
        when {
            receipts == null -> Panel { EmptyNote(t("Your receipts could not be read.")) }
            receipts.isEmpty() -> Panel { EmptyNote(t("No VPN receipts yet.")) }
            else -> ListPanel(receipts) { receipt ->
                Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
                    Row {
                        BodyText(
                            dateTimeText(receipt.connectedAtMs),
                            Modifier.weight(1f),
                            WalletColor.textStrong.color,
                            WalletType.strong.text,
                        )
                        StatusBadge(receiptText(receipt.status))
                    }
                    FactRow(t("Duration"), spanText(receipt.durationMs))
                    FactRow(t("Data received"), Formatter.formatShortFileSize(context, receipt.bytesIn))
                    FactRow(t("Data sent"), Formatter.formatShortFileSize(context, receipt.bytesOut))
                    receipt.fee?.let { FactRow(t("Fee"), amountText(it, receipt.feeAssetId)) }
                    HelperText(shortId(receipt.sessionId), maxLines = 1)
                }
            }
        }
    }

@Composable
private fun exitText(exit: VpnExit): String = when (exit) {
    VpnExit.Standard -> t("Standard")
    VpnExit.LowLatency -> t("Low latency")
    VpnExit.HighSecurity -> t("High security")
}

@Composable
private fun receiptText(status: VpnReceiptStatus): String = when (status) {
    VpnReceiptStatus.Disconnected -> t("Disconnected")
    VpnReceiptStatus.Expired -> t("Expired")
    VpnReceiptStatus.Replaced -> t("Replaced")
    VpnReceiptStatus.SettlementPending -> t("VPN settlement pending")
    VpnReceiptStatus.Settled -> t("Settled")
    VpnReceiptStatus.Unknown -> t("Unknown")
}
