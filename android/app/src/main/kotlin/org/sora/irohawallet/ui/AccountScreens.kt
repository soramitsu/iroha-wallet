package org.sora.irohawallet.ui

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.sora.irohawallet.core.AppModel
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.Connection
import org.sora.irohawallet.core.SavedWallet
import org.sora.irohawallet.core.SetupModel
import org.sora.irohawallet.core.SetupStep
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.DawnStage
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.LineIcon
import org.sora.irohawallet.design.Notice
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.StatusBadge
import org.sora.irohawallet.design.Tone
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.statusBand
import org.sora.irohawallet.design.generated.WalletColor
import org.sora.irohawallet.design.generated.WalletIcon
import org.sora.irohawallet.design.generated.WalletSpace
import org.sora.irohawallet.design.generated.WalletType
import org.sora.irohawallet.design.t

/** The first screen of a new installation. */
@Composable
fun WelcomeScreen(app: AppModel, bip39: Bip39, connection: Connection) {
    val setup = setupModel(app, bip39)
    val step by setup.step.collectAsStateWithLifecycle()
    Column(
        Modifier
            .fillMaxSize()
            .statusBand(WindowInsets.statusBars, WalletColor.background.color)
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .windowInsetsPadding(WindowInsets.ime)
            .padding(WalletSpace.x4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
            if (app.service.isSample) StatusBadge(t("Sample data"), tone = Tone.Warning)
            if (step == SetupStep.Choose) {
                DawnStage(Modifier.fillMaxWidth().heightIn(min = 420.dp)) {
                    Column(
                        Modifier.align(Alignment.TopStart).padding(WalletSpace.x5),
                        verticalArrangement = Arrangement.spacedBy(WalletSpace.x2),
                    ) {
                        BodyText(
                            "Iroha Wallet",
                            color = WalletColor.textStrong.color,
                            style = WalletType.title.text,
                        )
                        BodyText(
                            t("Your key stays on this device."),
                            Modifier.widthIn(max = 300.dp),
                            style = WalletType.body.text,
                        )
                    }
                }
                SetupChoices(setup)
                if (connection.error != null) ErrorNotice(connection.error, t("Endpoint offline"), app::checkConnection)
            } else {
                val saved by app.saved.collectAsStateWithLifecycle()
                SetupSteps(setup, step, saved.server.network)
            }
        }
    }
}

@Composable
private fun setupModel(app: AppModel, bip39: Bip39): SetupModel =
    viewModel(key = "setup") { SetupModel(app.service, bip39, app::add) }

@Composable
private fun SetupChoices(setup: SetupModel) {
    WalletButton(t("Create wallet"), { setup.create() }, Modifier.fillMaxWidth(), onStage = true)
    WalletButton(
        t("Restore from recovery phrase"),
        setup::startRestore,
        Modifier.fillMaxWidth(),
        ButtonKind.Secondary,
        onStage = true,
    )
}

/** Every wallet on this device, and adding another. */
@Composable
fun AccountsScreen(screen: Screen, bip39: Bip39) {
    val setup = setupModel(screen.app, bip39)
    val step by setup.step.collectAsStateWithLifecycle()
    val saved by screen.app.saved.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(WalletSpace.x4)) {
        if (step != SetupStep.Choose) {
            SetupSteps(setup, step, saved.server.network)
        } else {
            ListPanel(saved.wallets) { wallet -> WalletRow(screen, wallet) }
            HeadingText(t("Add a wallet"))
            SetupChoices(setup)
        }
    }
}

@Composable
private fun WalletRow(screen: Screen, wallet: SavedWallet) {
    val isActive = wallet.publicKeyHex == screen.wallet.publicKeyHex
    val accountId = wallet.accountIds[screen.session.network].orEmpty()
    Column(Modifier.padding(WalletSpace.x4), verticalArrangement = Arrangement.spacedBy(WalletSpace.x3)) {
        AccountLine(accountId, name = wallet.name) {
            if (isActive) {
                StatusBadge(t("In use"), tone = Tone.Success)
            } else {
                WalletButton(t("Use"), { screen.app.activate(wallet) }, kind = ButtonKind.Secondary)
            }
        }
        if (!screen.app.hasKey(wallet)) {
            Notice(
                t("Read only"),
                t("The key of this wallet is not on this device. Restore the wallet from its recovery phrase."),
                Tone.Warning,
            )
        }
        Row { CopyButton(accountId, t("Copy address"), kind = ButtonKind.Ghost) }
    }
}

@Composable
private fun SetupSteps(setup: SetupModel, step: SetupStep, network: WalletNetwork) {
    var name by rememberSaveable { mutableStateOf("") }
    val fallback = t("My wallet")
    BackHandler(enabled = step !is SetupStep.Saving, onBack = setup::back)
    when (step) {
        SetupStep.Choose -> Unit
        is SetupStep.ShowPhrase -> PhraseStep(setup, step.words)
        is SetupStep.CheckPhrase -> CheckStep(setup, step, name, { name = it }) { setup.checkWords(it, name.ifBlank { fallback }) }
        is SetupStep.Restore -> RestoreStep(setup, step, name, { name = it }) { setup.restore(it, name.ifBlank { fallback }) }
        is SetupStep.SaveBackup -> SaveBackupStep(setup, step, name, { name = it }) { name.ifBlank { fallback } }
        is SetupStep.OpenBackup -> OpenBackupStep(setup, step)
        is SetupStep.Found -> FoundStep(setup, step, network, fallback)
        is SetupStep.Saving -> Panel { LoadingRow(if (step.restoring) t("Restoring your wallet…") else t("Saving your wallet…")) }
        is SetupStep.Failed -> {
            ErrorNotice(step.error, t("The wallet was not saved"))
            WalletButton(t("Back"), setup::back, Modifier.fillMaxWidth(), ButtonKind.Secondary)
        }
        SetupStep.Done -> LaunchedEffect(Unit) { setup.reset() }
    }
}

/** Keeps a recovery phrase out of screenshots, recordings and the app switcher. */
@Composable
internal fun SecureScreen() {
    val activity: Activity? = LocalActivity.current
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
private fun PhraseStep(setup: SetupModel, words: List<String>) {
    SecureScreen()
    HeadingText(t("Recovery phrase"))
    BodyText(t("Write these words down in order. They restore your wallet."))
    Panel(padding = PaddingValues(WalletSpace.x3), spacing = WalletSpace.x2) {
        val half = (words.size + 1) / 2
        // Two columns read downwards, as people write lists.
        repeat(half) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2)) {
                listOf(row, row + half).forEach { at ->
                    if (at < words.size) PhraseWord(at + 1, words[at], Modifier.weight(1f))
                }
            }
        }
    }
    Notice(
        t("Anyone with these words can take everything"),
        t("Keep them on paper, away from photos, messages and the cloud. This app shows them only now."),
        Tone.Warning,
    )
    WalletButton(t("I wrote them down"), setup::phraseWritten, Modifier.fillMaxWidth())
    WalletButton(t("Save encrypted backup"), setup::startBackup, Modifier.fillMaxWidth(), ButtonKind.Secondary)
    WalletButton(t("Cancel"), setup::reset, Modifier.fillMaxWidth(), ButtonKind.Ghost)
}

@Composable
private fun PhraseWord(number: Int, word: String, modifier: Modifier) {
    Row(
        modifier
            .border(1.dp, WalletColor.border.color, RoundedCornerShape(10.dp))
            .padding(horizontal = WalletSpace.x3, vertical = WalletSpace.x2),
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BodyText("$number", Modifier.widthIn(min = 20.dp), WalletColor.textMuted.color, WalletType.label.figures)
        BodyText(word, color = WalletColor.textStrong.color, style = WalletType.strong.text)
    }
}

internal val wordKeyboard = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    // Keeps the words out of the keyboard's learning and suggestions.
    keyboardType = KeyboardType.Password,
)

@Composable
private fun CheckStep(
    setup: SetupModel,
    step: SetupStep.CheckPhrase,
    name: String,
    onName: (String) -> Unit,
    onCheck: (List<String>) -> Unit,
) {
    SecureScreen()
    val answers = remember(step.positions) { mutableStateListOf(*Array(step.positions.size) { "" }) }
    HeadingText(t("Check written backup"))
    BodyText(t("Enter the requested words from your written backup."))
    Panel {
        step.positions.forEachIndexed { index, position ->
            WalletField(
                t("Word {number}", "number" to position + 1),
                answers[index],
                { answers[index] = it },
                keyboard = wordKeyboard,
            )
        }
        WalletField(t("Wallet name"), name, onName, hint = t("Only you see this name."))
    }
    if (step.isWrong) {
        Notice(
            t("Check the words"),
            t("These words do not match. Check your written backup and try again."),
            Tone.Danger,
        )
    }
    WalletButton(
        t("Save wallet"),
        { onCheck(answers.toList()) },
        Modifier.fillMaxWidth(),
        enabled = answers.all { it.isNotBlank() },
    )
    WalletButton(t("Show recovery words"), setup::showPhraseAgain, Modifier.fillMaxWidth(), ButtonKind.Secondary)
}

@Composable
private fun RestoreStep(
    setup: SetupModel,
    step: SetupStep.Restore,
    name: String,
    onName: (String) -> Unit,
    onRestore: (String) -> Unit,
) {
    SecureScreen()
    // Not saveable: a phrase must never reach the saved instance state.
    var phrase by remember { mutableStateOf("") }
    HeadingText(t("Restore from recovery phrase"))
    Panel {
        WalletField(
            t("Recovery phrase"),
            phrase,
            { phrase = it },
            hint = t("12 or 24 words with spaces between them."),
            errorText = step.problem?.let { problemText(it) },
            singleLine = false,
            minLines = 4,
            keyboard = wordKeyboard,
            textStyle = WalletType.body.text.copy(lineHeight = 26.sp),
        )
        WalletField(t("Wallet name"), name, onName, hint = t("Only you see this name."))
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(WalletSpace.x2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(WalletIcon.Check, WalletColor.success.color, size = 18.dp)
        BodyText(t("The key stays on this device."), color = WalletColor.textMuted.color)
    }
    WalletButton(t("Restore wallet"), { onRestore(phrase) }, Modifier.fillMaxWidth(), enabled = phrase.isNotBlank())
    WalletButton(t("Open encrypted backup"), setup::startOpenBackup, Modifier.fillMaxWidth(), ButtonKind.Secondary)
    WalletButton(t("Cancel"), setup::reset, Modifier.fillMaxWidth(), ButtonKind.Ghost)
}
