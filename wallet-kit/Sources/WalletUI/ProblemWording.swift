import WalletCore
import WalletDesign

/// What went wrong, and what the person can do about it.
@MainActor
extension Wording {
  static func error(_ error: WalletError) -> String {
    switch error {
    case .offline: t("The network did not answer. Check your connection and try again.")
    case .notSecured: blocked(.notSecured)
    case .unreadableAnswer: t("The server sent an answer this app cannot read. Try again later.")
    case .accountNotOnLedger:
      t("It joins when this wallet receives its first funds. Until then the network does not answer this wallet or accept its signature.")
    case .permissionRequired:
      t("This wallet does not have permission for this. Ask the people who run the network.")
    case .notOffered: t("This network does not offer this feature yet.")
    case .notFound: t("The ledger has no record under this code.")
    case .notInThisApp: t("This action is not available in this app yet.")
    case .server(let status, _): t("The server refused the request ({status}).", ["status": status])
    case .writesBlocked(let status): blocked(status)
    case .invalidAccountID: t("Enter an exact account ID for {network}.", ["network": "\(networkName)"])
    case .unreadableCode: t("This code is not one the wallet can read.")
    case .codeNotFor(.taira): t("This code is not for TAIRA.")
    case .codeNotFor(.minamoto): t("This code is not for MINAMOTO.")
    case .aliasNotFound: t("This is not an account ID or name on this network.")
    case .insufficientFunds:
      t("This wallet does not have enough for this and the network fee. Add funds, then try again.")
    case .reviewExpired: t("Review timed out")
    case .contextChanged: t("The wallet or network changed. Check this action again.")
    case .walletAlreadySaved: t("This wallet is already saved on this device.")
    case .vault(let problem): vault(problem)
    }
  }

  static func problem(_ problem: AmountProblem) -> String {
    switch problem {
    case .notANumber: t("Enter an amount such as 150 or 150.5.")
    case .zero: t("Enter an amount above zero.")
    case .tooManyDecimals: t("Use up to 9 decimal places.")
    case .moreThanBalance: t("This is more than your balance.")
    }
  }

  static func problem(_ problem: RecoveryPhrase.Problem) -> String {
    switch problem {
    case .wrongLength: t("Recovery phrase must contain 12 or 24 words.")
    case .unknownWord(let word): t("“{word}” is not a recovery word.", ["word": word])
    case .wrongChecksum: t("The words do not fit together. Check their order and spelling.")
    }
  }

  static func kaigi(_ problem: KaigiProblem) -> String {
    switch problem {
    case .invalidInvite: t("Meeting invite link is invalid.")
    case .ended: t("This meeting has already ended.")
    case .unreadable: t("The details of this meeting cannot be opened. Ask the host for a new link.")
    case .media("NotAllowedError"):
      t("Allow the camera and the microphone for this app in the system settings, then try again.")
    case .media("NotFoundError"), .media("NotReadableError"), .media("OverconstrainedError"):
      t("No camera or microphone device is available.")
    case .media("TimeoutError"), .media("Error"):
      t("The call could not be set up on this device. Close the call and try again.")
    case .media(let reason): t("Unable to start Kaigi media: {message}", ["message": reason])
    }
  }

  static func connect(_ problem: ConnectProblem) -> String {
    switch problem {
    case .invalidLink: t("This is not an IrohaConnect link or code.")
    case .otherNetwork:
      t("This app uses another network or server than your wallet. Change the network in Settings, or use the app that belongs to this network.")
    case .lost: t("The connection to the app was lost. Ask the app for a new code.")
    case .broken: t("The app sent something out of order, so the wallet ended the connection.")
    case .expired: t("The time to approve this connection has passed. Ask the app for a new code.")
    }
  }

  static func refusal(_ refusal: ConnectRefusal) -> String {
    switch refusal {
    case .busy: t("The app sent another request while one was open. The wallet refused it.")
    case .notAllowed: t("The app asked for something you did not allow. The wallet refused it.")
    case .unreadableTransaction:
      t("The app sent a transaction this wallet cannot read in full. The wallet refused it.")
    case .unsupportedDomain:
      t("The app asked to sign a kind of message this wallet never signs. The wallet refused it.")
    case .noSigningKey:
      t("This account has no key for signing messages on the network, so the wallet refused the message.")
    case .otherSigningKey, .signingKeyChanged:
      t("The key for signing messages on the network is not the one of this wallet, so the wallet refused the message.")
    case .signingKeyUnavailable:
      t("The network did not say which key signs messages for this account. The wallet refused the message.")
    case .failed: t("Nothing was signed. The details changed or the key could not be used.")
    }
  }

  static func vault(_ problem: VaultProblem) -> String {
    switch problem {
    case .missingKey: t("The key of this wallet is not on this device. Restore the wallet from its recovery phrase.")
    case .unavailable: t("Secure OS-backed key storage is unavailable on this device.")
    case .failed: t("The secure storage of this device could not be used. Unlock the device and try again.")
    }
  }

  static func backup(_ problem: BackupProblem) -> String {
    switch problem {
    case .weakPassword: t("Use a password with at least 12 characters and at most 1024 UTF-8 bytes.")
    case .passwordsDiffer: t("Passwords do not match.")
    case .unreadableFile: t("Unable to open backup.")
    case .notVerified: t("Unable to verify backup.")
    case .locked: t("Unable to unlock this backup. Check the password and that the file is intact.")
    case .otherWallet: t("This backup belongs to a different wallet.")
    case .otherKey: t("This backup holds a type of key that this app does not use. Open it in the desktop wallet.")
    case .timedOut: t("Backup preview timed out. Unlock the backup again.")
    }
  }
}
