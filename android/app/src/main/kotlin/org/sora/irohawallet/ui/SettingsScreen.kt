package org.sora.irohawallet.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.sora.irohawallet.BuildConfig
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.ServerCheck
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.Disclosure
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.LocalCopy
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.SegmentedControl
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.ThemeChoice
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.WalletLanguage
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletNavGroup
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

/** Everything that is not in the bottom bar, in the groups of the desktop sidebar. */
@Composable
fun MoreScreen(screen: Screen) {
    val inBar = setOf(WalletFeature.Wallet, WalletFeature.Send, WalletFeature.Receive)
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        Panel(padding = PaddingValues(0.dp), spacing = 0.dp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { screen.navigator.open(WalletFeature.Account) }
                    .padding(WalletSpace.x4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountLine(screen.session.accountId, name = screen.wallet.name) {
                    LineIcon(WalletIcon.Chevron, WalletColor.textMuted.color, size = 16.dp)
                }
            }
        }
        WalletNavGroup.entries.forEach { group ->
            val features = group.features.filterNot { it in inBar } +
                if (group == WalletNavGroup.Daily) listOf(WalletFeature.Activity) else emptyList()
            FeatureGroup(t(group.labelKey), features, screen)
        }
        FeatureGroup(t("Wallet"), listOf(WalletFeature.Connect, WalletFeature.Settings), screen)
    }
}

@Composable
private fun FeatureGroup(label: String, features: List<WalletFeature>, screen: Screen) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
        HeadingText(label)
        ListPanel(features) { feature ->
            LinkRow(t(feature.navKey), t(feature.subtitleKey), feature.icon, { screen.navigator.open(feature) })
        }
    }
}

@Composable
fun SettingsScreen(screen: Screen) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        AppearancePanel(screen)
        NetworkPanel(screen)
        ServerPanel(screen)
        LanguagePanel(screen)
        HelperText(t("Iroha Wallet {version}", "version" to BuildConfig.VERSION_NAME))
    }
}

@Composable
private fun AppearancePanel(screen: Screen) {
    val saved by screen.app.saved.collectAsStateWithLifecycle()
    Panel {
        HeadingText(t("Appearance"))
        SegmentedControl(
            listOf(
                ThemeChoice.System to t("System"),
                ThemeChoice.Light to t("Light"),
                ThemeChoice.Dark to t("Dark"),
            ),
            ThemeChoice.entries.firstOrNull { it.name.equals(saved.theme, ignoreCase = true) } ?: ThemeChoice.System,
            { choice -> screen.app.chooseTheme(choice.name.lowercase().takeUnless { choice == ThemeChoice.System }) },
        )
    }
}

@Composable
private fun NetworkPanel(screen: Screen) {
    val connection = screen.connection
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
        Panel(padding = PaddingValues(0.dp), spacing = 0.dp) {
            HeadingText(t("Network"), Modifier.padding(start = WalletSpace.x4, top = WalletSpace.x4, bottom = WalletSpace.x2))
            Column(Modifier.selectableGroup()) {
                WalletNetwork.entries.forEach { network ->
                    val label = when (network) {
                        WalletNetwork.Taira -> t("Test network. Nothing here has a value.")
                        WalletNetwork.Minamoto -> t("Main network. Everything here is real.")
                    }
                    ChoiceRow(network.label, label, network == screen.session.network) { screen.app.chooseNetwork(network) }
                }
            }
        }
        val status = connection.status
        if (status?.identity == EndpointIdentity.Replaced) NewIdentity(status.networkId, screen.app::acceptIdentity)
        Disclosure(t("Network details"), isOpen, { isOpen = !isOpen }) {
            BodyText(
                when {
                    connection.isChecking -> t("Checking…")
                    status != null -> identityText(status.identity)
                    else -> connection.error?.let { errorText(it) }.orEmpty()
                },
                style = WalletType.strong.text,
            )
            Fact(t("Server address"), screen.session.server.origin, isId = true)
            if (status != null) {
                Fact(t("Access mode"), if (status.canWrite) t("Read and write") else t("Read only"))
                status.networkId?.let { Fact(t("Network ID"), it, isId = true) }
                Fact(t("Observed network prefix"), status.addressPrefix?.toString() ?: t("Not observed"))
                Fact(t("Last checked"), dateTimeText(status.checkedAtMs))
                if (status.identity == EndpointIdentity.Matched) {
                    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
                        BodyText(t("Endpoint write features"), color = WalletColor.textStrong.color, style = WalletType.strong.text)
                        // Only what this app can do; two abilities under one name are one row.
                        screen.service.abilities.groupBy { abilityText(it) }.forEach { (label, abilities) ->
                            AbilityRow(label, abilities.all { it in status.offered })
                        }
                    }
                }
            }
            WalletButton(t("Check again"), screen.app::checkConnection, kind = ButtonKind.Secondary, busy = connection.isChecking)
        }
    }
}

/** Nothing is sent to a network with another identity until its owner accepts it here. */
@Composable
private fun NewIdentity(networkId: String?, onAccept: () -> Unit) {
    Notice(
        identityText(EndpointIdentity.Replaced),
        t("If you know that this network was restarted, you can accept its new identity."),
        Tone.Warning,
    ) {
        Column(Modifier.padding(top = WalletSpace.x2), verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
            networkId?.let { Fact(t("Network ID"), it, isId = true) }
            WalletButton(t("Accept the new network identity"), onAccept, Modifier.fillMaxWidth(), ButtonKind.Secondary)
        }
    }
}

/** Another server for the chosen network. It is used only after it has proven to be that network. */
@Composable
private fun ServerPanel(screen: Screen) {
    val current = screen.session.server
    val check by screen.app.serverCheck.collectAsStateWithLifecycle()
    var isOpen by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable(current.origin) { mutableStateOf(current.origin) }
    val problem = when (val result = check) {
        ServerCheck.NotAnAddress -> t("Enter a valid Torii endpoint URL.")
        is ServerCheck.Refused -> identityText(result.identity)
        is ServerCheck.Failed -> errorText(result.error)
        else -> null
    }
    Disclosure(t("Advanced"), isOpen, { isOpen = !isOpen }) {
        WalletField(
            t("Server address"),
            address,
            { address = it },
            hint = t("Choose the server used to connect your wallet to the network."),
            errorText = problem,
            keyboard = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        if (!current.isOfficial) HelperText(errorText(WalletError.ServerIsReadOnly))
        WalletButton(
            t("Check & Save"),
            { screen.app.checkServer(address) },
            kind = ButtonKind.Secondary,
            enabled = address.isNotBlank(),
            busy = check == ServerCheck.Checking,
        )
        if (!current.isOfficial) WalletButton(t("Reset to default"), screen.app::useOfficialServer, kind = ButtonKind.Ghost)
    }
}

@Composable
private fun AbilityRow(label: String, isOffered: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        BodyText(label, Modifier.weight(1f), color = WalletColor.textMuted.color)
        StatusBadge(if (isOffered) t("Supported") else t("Unavailable"), tone = if (isOffered) Tone.Success else Tone.Neutral)
    }
}

@Composable
private fun abilityText(ability: Ability): String = when (ability) {
    Ability.Transfer, Ability.Alias -> t("Asset transfers")
    Ability.Stake -> t("Staking writes")
    Ability.Subscribe -> t("Subscription writes")
    Ability.Civic, Ability.Vote -> t("Governance writes")
    Ability.StrengthenVote -> t("Strengthen your vote")
    Ability.Escrow -> t("Courts")
    Ability.Meet -> t("Kaigi meetings")
    Ability.CloudLease -> t("SoraCloud leases")
    Ability.Vpn -> t("VPN sessions")
    Ability.Connect -> t("IrohaConnect sessions")
}

@Composable
private fun LanguagePanel(screen: Screen) {
    val saved by screen.app.saved.collectAsStateWithLifecycle()
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val current = LocalCopy.current.language
    Panel(padding = PaddingValues(0.dp), spacing = 0.dp) {
        LinkRow(t("Language"), current.label, WalletIcon.Language, { isOpen = !isOpen })
        if (isOpen) {
            Column(Modifier.selectableGroup()) {
                ChoiceRow(t("Same as the device"), null, saved.language == null) { screen.app.chooseLanguage(null) }
                WalletLanguage.entries.forEach { language ->
                    ChoiceRow(language.label, null, saved.language == language.tag) { screen.app.chooseLanguage(language.tag) }
                }
            }
        }
    }
}

@Composable
fun ChoiceRow(title: String, detail: String?, isSelected: Boolean, onSelect: () -> Unit) {
    Column {
        RowDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
                .heightIn(min = 52.dp)
                .padding(horizontal = WalletSpace.x4, vertical = WalletSpace.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BodyText(title, color = WalletColor.textStrong.color, style = WalletType.strong.text)
                if (detail != null) HelperText(detail)
            }
            if (isSelected) LineIcon(WalletIcon.Check, WalletColor.accentStrong.color, size = 20.dp)
        }
    }
}
