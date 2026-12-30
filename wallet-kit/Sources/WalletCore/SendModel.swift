import Foundation
import Observation

/// The payment form. It only says what is wrong; the ledger decides what is right.
@MainActor @Observable
public final class SendModel {
  public var assetID = AssetID.xor
  public var recipient = "" {
    didSet {
      recipientError = nil
      scanError = nil
    }
  }
  public var amount = ""
  public var memo = ""
  public private(set) var recipientError: WalletError?
  /// Why the last code filled nothing in.
  public private(set) var scanError: WalletError?
  public private(set) var isResolving = false

  @ObservationIgnored private let wallet: WalletModel

  public init(wallet: WalletModel, assetID: String? = nil) {
    self.wallet = wallet
    if let assetID { self.assetID = assetID }
  }

  /// Balances that can be sent from here: those that hold across the network.
  public var choices: [Holding] { wallet.holdings.value?.filter { $0.dataspace == nil } ?? [] }
  public var balance: TokenAmount? { wallet.balance(of: assetID) }
  public var parsedAmount: TokenAmount? { TokenAmount(typed: amount) }

  public var amountProblem: AmountProblem? {
    AmountProblem.of(amount, assetID: assetID, balance: balance)
  }

  public var isMemoTooLong: Bool { memo.count > WalletAction.Transfer.maximumMemo }

  public var isReady: Bool {
    parsedAmount != nil && amountProblem == nil && !isMemoTooLong && !isResolving
      && balance != nil && !recipient.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
  }

  /// Fills the form from a scanned code. The person still reviews all of it. A code that
  /// is damaged or belongs to another network changes nothing.
  public func scanned(_ text: String) {
    guard let context = wallet.context else { return }
    do {
      let request = try wallet.service.readPaymentCode(text, context)
      recipient = request.accountID
      if let asset = request.assetID { assetID = asset }
      if let asked = request.amount { amount = asked.literal }
      if let note = request.note { memo = note }
    } catch {
      scanError = WalletError(error)
    }
  }

  public func review() async {
    guard isReady, let amount = parsedAmount, let context = wallet.context else { return }
    isResolving = true
    defer { isResolving = false }
    let typed = recipient.trimmingCharacters(in: .whitespacesAndNewlines)
    do {
      let accountID: String
      if typed.contains("@") {
        accountID = try await wallet.service.resolveAlias(typed, context)
      } else {
        accountID = typed
      }
      try wallet.service.checkAccountID(accountID, on: context.connection.network)
      let note = memo.trimmingCharacters(in: .whitespacesAndNewlines)
      let transfer = WalletAction.Transfer(
        assetID: assetID, recipient: accountID, amount: amount, memo: note.isEmpty ? nil : note
      )
      await wallet.action.start(.transfer(transfer), context)
    } catch {
      recipientError = WalletError(error)
    }
  }

  public func clear() {
    recipient = ""
    amount = ""
    memo = ""
  }
}
