package org.sora.irohawallet.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import org.sora.irohawallet.core.AmountProblem
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.PhraseProblem
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.design.t

/** What happened, in words a person can act on. */
@Composable
@ReadOnlyComposable
fun errorText(error: WalletError): String = when (error) {
    WalletError.Offline -> t("Check your internet connection and try again.")
    WalletError.TimedOut -> t("The network did not answer. Check your connection and try again.")
    WalletError.NotSecured -> notSecuredText()
    is WalletError.InvalidResponse -> t("The server sent an answer this app cannot read. Try again later.")
    is WalletError.Refused -> error.message?.takeIf { it.isNotBlank() }
        ?: t("The server refused the request ({status}).", "status" to error.status)
    WalletError.AccountNotOnLedger ->
        t("It joins when this wallet receives its first funds. Until then the network does not answer this wallet or accept its signature.")
    is WalletError.EndpointNotVerified -> identityText(error.status)
    is WalletError.OperationNotOffered -> t("This network does not offer this yet.")
    WalletError.NotInThisApp -> t("This action is not available in this app yet.")
    WalletError.ServerIsReadOnly -> t("This server is not an official one, so you can look but not send.")
    WalletError.BackupPasswordWeak -> t("Use a password with at least 12 characters and at most 1024 UTF-8 bytes.")
    WalletError.BackupPasswordsDiffer -> t("Passwords do not match.")
    WalletError.BackupBusy -> t("A backup operation is still finishing. Please wait and try again.")
    WalletError.BackupNeedsMemory -> t("This device does not have enough free memory for the backup. Close other apps and try again.")
    WalletError.BackupNotSaved -> t("Unable to save backup.")
    WalletError.BackupNotOpened -> t("Unable to open backup.")
    WalletError.BackupLocked -> t("Unable to unlock this backup. Check the password and that the file is intact.")
    WalletError.BackupOfAnotherWallet -> t("This backup belongs to a different wallet.")
    WalletError.BackupKeyTypeUnknown -> t("This backup holds a type of key that this app does not use. Open it in the desktop wallet.")
    WalletError.BackupTimedOut -> t("Backup preview timed out. Unlock the backup again.")
    WalletError.KeyMissing -> t("The key of this wallet is not on this device. Restore the wallet from its recovery phrase.")
    WalletError.VaultUnavailable -> t("The secure storage of this device could not be used. Unlock the device and try again.")
    WalletError.InvalidRecipient -> t("This is not an account ID or name on this network.")
    is WalletError.AliasNotFound -> t("No account has the name {name}.", "name" to error.alias)
    is WalletError.WrongNetwork -> when (error.expected) {
        WalletNetwork.Taira -> t("This code is not for TAIRA.")
        WalletNetwork.Minamoto -> t("This code is not for MINAMOTO.")
    }
    WalletError.UnreadableCode -> t("This code is not one the wallet can read.")
    WalletError.NotEnoughFunds -> t("This wallet does not have enough for this and the network fee. Add funds, then try again.")
    WalletError.WrongClock -> t("The time on this device does not match the network. Turn on automatic date and time, then try again.")
    WalletError.InvalidMeetingLink -> t("The details of this meeting cannot be opened. Ask the host for a new link.")
    WalletError.MeetingOver -> t("This meeting has already ended.")
    WalletError.MediaRefused -> t("Allow the camera and the microphone for this app in the system settings, then try again.")
    WalletError.MediaMissing -> t("No camera or microphone device is available.")
    WalletError.CallFailed -> t("The call could not be set up on this device. Update Android System WebView, then try again.")
    WalletError.ReviewExpired -> t("This review timed out. Go back and check it again.")
    WalletError.ReviewMissing -> t("Nothing was signed. Go back, check the details and try again.")
    WalletError.ContextChanged -> t("The wallet or network changed. Check this action again.")
    WalletError.FeePayerChanged -> t("The network offered a fee this wallet does not accept. Nothing was signed.")
    WalletError.ValidatorUnavailable -> t("This validator does not take new stake now.")
    WalletError.ValidatorTermsChanged -> t("Validator terms changed. Refresh and review the new terms.")
    WalletError.WithdrawalUnavailable -> t("This stake cannot be withdrawn yet. Refresh and check the date.")
    WalletError.TooManyPending -> t("Check pending actions before starting another one.")
    is WalletError.Rejected -> error.reason ?: t("The network did not accept it.")
    WalletError.Unexpected -> t("Something went wrong. Try again.")
}

@Composable
@ReadOnlyComposable
fun identityText(identity: EndpointIdentity): String = when (identity) {
    EndpointIdentity.Matched -> t("The server is the network it says it is.")
    EndpointIdentity.Replaced -> t("This network has a new identity. Sending is paused until you accept it in Settings.")
    EndpointIdentity.Mismatched -> t("The server belongs to a different network. Sending is paused.")
    EndpointIdentity.Blocked -> t("The server runs a network version that is no longer in use. Sending is paused.")
    EndpointIdentity.Conflicting -> t("The server gave two different answers about its network. Sending is paused.")
    EndpointIdentity.Unverified -> t("Endpoint identity could not be verified. Reads remain available.")
    EndpointIdentity.Unreachable -> t("The network did not answer. Check your connection and try again.")
    EndpointIdentity.NotSecured -> notSecuredText()
}

@Composable
@ReadOnlyComposable
private fun notSecuredText(): String =
    t("A secure connection to the server could not be made. Check the date on this device and update its system, or try another internet connection.")

@Composable
@ReadOnlyComposable
fun problemText(problem: AmountProblem): String = when (problem) {
    AmountProblem.NotAnAmount -> t("Enter an amount such as 150 or 150.5.")
    AmountProblem.Zero -> t("Enter an amount above zero.")
    AmountProblem.TooManyDecimals -> t("Use up to 9 decimal places.")
    AmountProblem.MoreThanBalance -> t("This is more than your balance.")
}

@Composable
@ReadOnlyComposable
fun problemText(problem: PhraseProblem): String = when (problem) {
    PhraseProblem.WordCount -> t("Recovery phrase must contain 12 or 24 words.")
    PhraseProblem.UnknownWord -> t("One of the words is not in the recovery word list. Check the spelling.")
    PhraseProblem.Checksum -> t("The words do not fit together. Check their order and spelling.")
}
