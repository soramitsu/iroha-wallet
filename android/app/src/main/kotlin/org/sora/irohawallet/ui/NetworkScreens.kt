package org.sora.irohawallet.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.sora.irohawallet.core.NetworkStats
import org.sora.irohawallet.core.OfflineEvidence
import org.sora.irohawallet.core.OfflineEvidenceKind
import org.sora.irohawallet.core.OfflineQuery
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.asWalletError
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

private const val UNKNOWN = "—"

@Composable
private fun Long?.shown(): String = this?.let { numberText(it) } ?: UNKNOWN

@Composable
private fun Long?.shownMs(): String = this?.let { t("{value} ms", "value" to numberText(it)) } ?: UNKNOWN

@Composable
fun StatsScreen(screen: Screen) =
    screen.Loaded(screen.load("stats") { screen.service.stats(screen.session) }) { stats ->
        // The explorer answers only accounts that the ledger holds. The lanes are public.
        val refusal = stats.refusal
        if (refusal != null) screen.ReadProblem(refusal) else ExplorerFigures(stats)
        if (stats.lanes.isNotEmpty()) {
            HeadingText(t("Lanes"))
            ListPanel(stats.lanes) { lane ->
                Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x1)) {
                    BodyText(lane.alias, color = WalletColor.textStrong.color, style = WalletType.strong.text)
                    HelperText(t("Lane") + " " + lane.id + " · " + if (lane.isPublic) t("Public") else t("Restricted"))
                }
            }
        }
    }

@Composable
private fun ExplorerFigures(stats: NetworkStats) {
    Panel {
        HeadingText(t("Latest block"))
        Figures(
            t("Block height") to stats.blockHeight.shown(),
            t("Finalized height") to stats.finalizedHeight.shown(),
        )
        stats.lastBlockAtMs?.let { FactRow(t("Last block"), ageText(it)) }
        FactRow(t("Avg Block Time"), stats.blockTimeMs.shownMs())
        FactRow(t("Avg Commit Time"), stats.commitTimeMs.shownMs())
    }
    Panel {
        HeadingText(t("Explorer Metrics"))
        FactRow(t("Accounts"), stats.accounts.shown())
        FactRow(t("Assets"), stats.assets.shown())
        FactRow(t("Domains"), stats.domains.shown())
        FactRow(t("Peers"), stats.peers.shown())
        FactRow(t("Accepted transactions"), stats.accepted.shown())
        FactRow(t("Rejected transactions"), stats.rejected.shown())
        stats.supply?.let { FactRow(t("XOR supply"), it.shown().text) }
        stats.holders?.let { FactRow(t("Holders"), numberText(it)) }
    }
}

@Composable
fun ExploreScreen(screen: Screen) {
    val connection = screen.connection
    val status = connection.status
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        Panel {
            HeadingText(t("Network"))
            BodyText(
                when {
                    connection.isChecking -> t("Checking…")
                    status != null -> identityText(status.identity)
                    else -> errorText(connection.error ?: WalletError.Offline)
                },
            )
            FactRow(t("Network"), screen.session.network.label)
            FactRow(t("Network prefix"), (status?.addressPrefix ?: screen.session.network.addressPrefix).toString())
            Fact(t("Server address"), screen.session.server.origin, isId = true)
            status?.networkId?.let { Fact(t("Network ID"), it, isId = true) }
            status?.let { FactRow(t("Last checked"), dateTimeText(it.checkedAtMs)) }
            WalletButton(
                t("Check again"),
                screen.app::checkConnection,
                Modifier.fillMaxWidth(),
                ButtonKind.Secondary,
                busy = connection.isChecking,
            )
        }
        Panel {
            HeadingText(t("Explorer account QR"))
            HelperText(t("Use this QR when another wallet or explorer needs this account."))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                QrCode(screen.session.accountId, t("Wallet address QR code"), Modifier.widthIn(max = 260.dp).fillMaxWidth())
            }
            Fact(t("Account ID"), screen.session.accountId, isId = true)
            CopyButton(screen.session.accountId, t("Copy address"), Modifier.fillMaxWidth())
            if (!screen.service.isSample) {
                val browser = LocalUriHandler.current
                WalletButton(
                    t("Open explorer"),
                    // A device without a browser throws, and there is nothing else to open it with.
                    { runCatching { browser.openUri(screen.session.network.explorer) } },
                    Modifier.fillMaxWidth(),
                    ButtonKind.Secondary,
                )
            }
        }
    }
}

/** The states a route can have in Iroha. A newer one shows as the server wrote it. */
@Composable
private fun routeText(activation: String): String = when (activation) {
    "staged" -> t("Prepared, not open yet")
    "bidirectional" -> t("Open in both directions")
    "inbound_only" -> t("Incoming only")
    "paused" -> t("Paused")
    "retired" -> t("Closed for good")
    else -> activation
}

@Composable
fun BridgeScreen(screen: Screen) =
    screen.Loaded(screen.load("bridge") { screen.service.bridge(screen.session) }) { overview ->
        Notice(
            t("Read only"),
            t("This is what the server reports. It is not proof that a bridge transfer happened, and nothing can be sent from here."),
            Tone.Neutral,
        )
        HeadingText(t("Routes"))
        if (overview.routes.isEmpty()) {
            Panel { EmptyNote(t("This network publishes no bridge routes.")) }
        } else {
            ListPanel(overview.routes) { route ->
                Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
                    BodyText(route.id, color = WalletColor.textStrong.color, style = WalletType.strong.text)
                    route.version?.let { FactRow(t("Version"), it) }
                    route.activation?.let { FactRow(t("Status"), routeText(it)) }
                }
            }
        }
        HeadingText(t("Recent SCCP messages from Torii"))
        if (overview.messages.isEmpty()) {
            Panel { EmptyNote(t("No recent SCCP messages found.")) }
        } else {
            ListPanel(overview.messages) { message ->
                Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
                    BodyText(message.network, color = WalletColor.textStrong.color, style = WalletType.strong.text)
                    FactRow(t("Block height"), numberText(message.height))
                    MonoText(message.id)
                }
            }
        }
        Panel { Fact(t("Network ID"), overview.networkId, isId = true) }
    }

@Composable
fun OfflineScreen(screen: Screen) {
    var kind by rememberSaveable { mutableStateOf(OfflineEvidenceKind.LoadReceipt) }
    var scheme by rememberSaveable { mutableStateOf("") }
    var walletId by rememberSaveable { mutableStateOf("") }
    var reference by rememberSaveable { mutableStateOf("") }
    var boundary by rememberSaveable { mutableStateOf("") }
    var evidence by remember { mutableStateOf<OfflineEvidence?>(null) }
    var problem by remember { mutableStateOf<WalletError?>(null) }
    var isReading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val isLoad = kind.name.startsWith("Load")
    val hasBoundary = kind == OfflineEvidenceKind.LoadEpoch || kind == OfflineEvidenceKind.LedgerEpoch

    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        Notice(
            t("Unverified evidence"),
            t("These are the original records as the server sent them. They are not a balance and do not prove a payment."),
            Tone.Warning,
        )
        Panel(padding = PaddingValues(0.dp), spacing = 0.dp) {
            HeadingText(t("Record"), Modifier.padding(start = WalletSpace.x4, top = WalletSpace.x4, bottom = WalletSpace.x2))
            OfflineEvidenceKind.entries.forEach { choice ->
                ChoiceRow(kindText(choice), null, choice == kind) {
                    kind = choice
                    evidence = null
                }
            }
        }
        Panel {
            WalletField(t("Scheme ID"), scheme, { scheme = it }, singleLine = false)
            if (isLoad) WalletField(t("Offline wallet ID"), walletId, { walletId = it }, singleLine = false)
            WalletField(
                if (isLoad) t("Request ID") else t("Entrypoint hash"), reference, { reference = it }, singleLine = false,
            )
            if (hasBoundary) WalletField(t("Epoch boundary"), boundary, { boundary = it }, singleLine = false)
            WalletButton(
                t("Read record"),
                {
                    isReading = true
                    problem = null
                    evidence = null
                    scope.launch {
                        try {
                            evidence = screen.service.offlineEvidence(
                                screen.session,
                                OfflineQuery(kind, scheme.trim(), walletId.trim(), reference.trim(), boundary.trim()),
                            )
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
                enabled = scheme.isNotBlank() && reference.isNotBlank() && (!isLoad || walletId.isNotBlank()) &&
                    (!hasBoundary || boundary.isNotBlank()),
                busy = isReading,
            )
        }
        problem?.let { screen.ReadProblem(it) }
        evidence?.let {
            Panel(Modifier.heightIn(min = 80.dp)) {
                HeadingText(t("Original record"))
                FactRow(t("Size"), t("{count} bytes", "count" to numberText(it.bytes.size.toLong())))
                Fact("SHA-256", it.sha256Hex, isId = true)
                CopyButton(it.sha256Hex, t("Copy fingerprint"), Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun kindText(kind: OfflineEvidenceKind): String = when (kind) {
    OfflineEvidenceKind.LoadReceipt -> t("Load receipt")
    OfflineEvidenceKind.LoadFinality -> t("Load finality")
    OfflineEvidenceKind.LoadEpoch -> t("Load epoch")
    OfflineEvidenceKind.LedgerFinality -> t("Ledger finality")
    OfflineEvidenceKind.LedgerEpoch -> t("Ledger epoch")
}
