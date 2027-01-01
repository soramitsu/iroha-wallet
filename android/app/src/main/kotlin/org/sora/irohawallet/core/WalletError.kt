package org.sora.irohawallet.core

/**
 * Everything that can go wrong, by what a person can do about it. The words are in ui/Errors.kt.
 * No case ever holds a recovery phrase or key.
 */
sealed interface WalletError {
    data object Offline : WalletError
    data object TimedOut : WalletError

    /** The server was reached, but no secure connection to it could be made. */
    data object NotSecured : WalletError

    /** The server answered, but not in the form this app understands. */
    data class InvalidResponse(val what: String) : WalletError

    /** The server refused the request. */
    data class Refused(val status: Int, val code: String?, val message: String?) : WalletError

    /** The ledger does not hold this account until it receives its first funds. */
    data object AccountNotOnLedger : WalletError

    data class EndpointNotVerified(val status: EndpointIdentity) : WalletError
    data class OperationNotOffered(val operation: String?) : WalletError
    data object NotInThisApp : WalletError

    /** Only a network's own server may take a write. */
    data object ServerIsReadOnly : WalletError

    data object BackupPasswordWeak : WalletError
    data object BackupPasswordsDiffer : WalletError
    data object BackupBusy : WalletError
    data object BackupNeedsMemory : WalletError
    data object BackupNotSaved : WalletError
    data object BackupNotOpened : WalletError

    /** A wrong password and a damaged file look the same from outside. */
    data object BackupLocked : WalletError
    data object BackupOfAnotherWallet : WalletError
    data object BackupKeyTypeUnknown : WalletError
    data object BackupTimedOut : WalletError

    data object KeyMissing : WalletError
    data object VaultUnavailable : WalletError

    data object InvalidRecipient : WalletError
    data class AliasNotFound(val alias: String) : WalletError
    data class WrongNetwork(val expected: WalletNetwork) : WalletError
    data object UnreadableCode : WalletError
    data object NotEnoughFunds : WalletError

    /** The node works out times that this device cannot follow. */
    data object WrongClock : WalletError
    data object InvalidMeetingLink : WalletError
    data object MeetingOver : WalletError

    /** The person or the system keeps the microphone or the camera from this app. */
    data object MediaRefused : WalletError
    data object MediaMissing : WalletError
    data object CallFailed : WalletError

    data object ReviewExpired : WalletError
    data object ReviewMissing : WalletError
    data object ContextChanged : WalletError
    data object FeePayerChanged : WalletError
    data object ValidatorUnavailable : WalletError
    data object ValidatorTermsChanged : WalletError
    data object WithdrawalUnavailable : WalletError
    data object TooManyPending : WalletError
    data class Rejected(val reason: String?) : WalletError
    data object Unexpected : WalletError
}

class WalletException(val error: WalletError, cause: Throwable? = null) :
    Exception(error::class.simpleName, cause)

/**
 * No agreement on the encryption, or a certificate that does not prove the server. A connection
 * that breaks later is an ordinary loss of connection. When a server has more addresses, OkHttp
 * reports the last one and keeps the refusals before it as suppressed.
 */
val Throwable.isRefusedHandshake: Boolean
    get() = this is javax.net.ssl.SSLHandshakeException || this is javax.net.ssl.SSLPeerUnverifiedException ||
        suppressed.any { it.isRefusedHandshake }

fun Throwable.asWalletError(): WalletError = when {
    this is WalletException -> error
    isRefusedHandshake -> WalletError.NotSecured
    this is java.net.SocketTimeoutException -> WalletError.TimedOut
    this is java.io.IOException -> WalletError.Offline
    else -> WalletError.Unexpected
}
