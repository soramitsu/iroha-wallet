package org.sora.irohawallet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.sora.irohawallet.core.EncryptedBackup
import org.sora.irohawallet.core.SetupModel
import org.sora.irohawallet.core.SetupStep
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.design.BodyText
import org.sora.irohawallet.design.ButtonKind
import org.sora.irohawallet.design.HeadingText
import org.sora.irohawallet.design.HelperText
import org.sora.irohawallet.design.Panel
import org.sora.irohawallet.design.WalletButton
import org.sora.irohawallet.design.WalletField
import org.sora.irohawallet.design.t

/** A password that is never kept with the state of the screen. */
@Composable
private fun PasswordField(label: String, value: String, onValue: (String) -> Unit, isEnabled: Boolean, hint: String? = null) =
    WalletField(label, value, onValue, hint = hint, enabled = isEnabled, keyboard = wordKeyboard, isSecret = true)

@Composable
internal fun SaveBackupStep(setup: SetupModel, step: SetupStep.SaveBackup, name: String, onName: (String) -> Unit, walletName: () -> String) {
    SecureScreen()
    val context = LocalContext.current.applicationContext
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val choosePlace = rememberLauncherForActivityResult(CreateDocument("application/json")) { place ->
        setup.saveBackup(place?.let { DocumentFile(context, it) })
    }
    HeadingText(t("Save encrypted backup"))
    BodyText(t("Choose where to save your file. A lost backup password cannot be recovered."))
    Panel {
        PasswordField(
            t("Backup password"), password, { password = it }, !step.isBusy,
            t("Use at least 12 characters. Spaces and pasted passwords are supported."),
        )
        PasswordField(t("Confirm password"), confirmation, { confirmation = it }, !step.isBusy)
        WalletField(t("Wallet name"), name, onName, hint = t("Only you see this name."), enabled = !step.isBusy)
    }
    step.error?.let { ErrorNotice(it, t("The backup was not saved")) }
    if (step.isBusy) LoadingRow(t("Protecting your wallet…"))
    WalletButton(
        t("Save encrypted backup"),
        {
            if (setup.planBackup(password, confirmation, walletName())) {
                password = ""
                confirmation = ""
                choosePlace.launch(EncryptedBackup.FILE_NAME)
            }
        },
        Modifier.fillMaxWidth(),
        enabled = password.isNotEmpty() && confirmation.isNotEmpty(),
        busy = step.isBusy,
    )
    WalletButton(t("Show recovery words"), setup::showPhraseAgain, Modifier.fillMaxWidth(), ButtonKind.Secondary)
}

@Composable
internal fun OpenBackupStep(setup: SetupModel, step: SetupStep.OpenBackup) {
    SecureScreen()
    val context = LocalContext.current.applicationContext
    var password by remember { mutableStateOf("") }
    val chooseFile = rememberLauncherForActivityResult(OpenDocument()) { file ->
        setup.chooseBackup(file?.let { DocumentFile(context, it) })
    }
    HeadingText(t("Restore encrypted backup"))
    val name = step.fileName
    if (name != null) {
        Panel {
            HelperText(name)
            PasswordField(t("Backup password"), password, { password = it }, !step.isBusy)
        }
    }
    step.error?.let { ErrorNotice(it, t("The backup was not opened")) }
    if (step.isBusy) LoadingRow(t("Please wait…"))
    if (name != null) {
        WalletButton(
            t("Verify backup"),
            {
                setup.unlockBackup(password)
                password = ""
            },
            Modifier.fillMaxWidth(),
            enabled = password.isNotEmpty(),
            busy = step.isBusy,
        )
    }
    // Places name the type of such a file in different ways, so none is left out.
    WalletButton(
        t("Open encrypted backup"),
        { chooseFile.launch(arrayOf("*/*")) },
        Modifier.fillMaxWidth(),
        if (name == null) ButtonKind.Primary else ButtonKind.Secondary,
        enabled = !step.isBusy,
    )
    WalletButton(t("Back"), setup::back, Modifier.fillMaxWidth(), ButtonKind.Ghost)
}

/** The wallet in the backup, before it is saved on this device. */
@Composable
internal fun FoundStep(setup: SetupModel, step: SetupStep.Found, network: WalletNetwork, fallback: String) {
    var name by rememberSaveable { mutableStateOf(step.name.orEmpty()) }
    HeadingText(t("Restore wallet"))
    Panel {
        AccountLine(step.wallet.accountIds.getValue(network), name = name.ifBlank { fallback })
        WalletField(t("Wallet name"), name, { name = it }, hint = t("Only you see this name."))
    }
    BodyText(t("The key stays on this device."))
    WalletButton(t("Restore wallet"), { setup.restoreFound(name.ifBlank { fallback }) }, Modifier.fillMaxWidth())
    WalletButton(t("Back"), setup::back, Modifier.fillMaxWidth(), ButtonKind.Ghost)
}
