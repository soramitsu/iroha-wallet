import Foundation
import Observation

/// What a payment code says: an account, and perhaps an amount to pay to it.
public struct PaymentRequest: Hashable, Sendable {
  /// The most that the note of a code can hold, in bytes of UTF-8.
  public static let maximumNote = 128

  public let accountID: String
  public let assetID: String?
  public let amount: TokenAmount?
  public let note: String?

  public init(
    accountID: String, assetID: String? = nil, amount: TokenAmount? = nil, note: String? = nil
  ) {
    self.accountID = accountID
    self.assetID = assetID
    self.amount = amount
    self.note = note
  }

  /// An account ID alone needs no code of its own, so every wallet can read it.
  public var isAddressOnly: Bool { assetID == nil && amount == nil && note == nil }

  /// Only a code with an amount is digits from end to end. An account ID never is.
  public static func isCode(_ text: String) -> Bool {
    !text.isEmpty && text.utf8.allSatisfy { (48...57).contains($0) }
  }
}

/// What is wrong with a typed amount. The ledger still decides what is right.
public enum AmountProblem: Equatable, Sendable {
  case notANumber, zero, tooManyDecimals, moreThanBalance

  public static func of(_ text: String, assetID: String, balance: TokenAmount?) -> AmountProblem? {
    guard !text.isEmpty else { return nil }
    guard let amount = TokenAmount(typed: text) else { return .notANumber }
    if amount.isZero { return .zero }
    if assetID == AssetID.xor, amount.scale > AssetID.xorScale { return .tooManyDecimals }
    if let balance, amount > balance { return .moreThanBalance }
    return nil
  }
}

/// The code on the receive screen: the plain account ID, or a request for an amount in XOR.
@MainActor @Observable
public final class ReceiveModel {
  public var asksAmount = false
  public var amount = ""
  public var note = ""

  @ObservationIgnored private let wallet: WalletModel

  public init(wallet: WalletModel) { self.wallet = wallet }

  public var amountProblem: AmountProblem? {
    AmountProblem.of(amount, assetID: AssetID.xor, balance: nil)
  }

  private var cleanNote: String { note.trimmingCharacters(in: .whitespacesAndNewlines) }
  public var isNoteTooLong: Bool { cleanNote.utf8.count > PaymentRequest.maximumNote }

  /// The amount in the code. Until there is one, the code is the address alone.
  public var askedAmount: TokenAmount? {
    guard asksAmount, amountProblem == nil, !isNoteTooLong else { return nil }
    return TokenAmount(typed: amount)
  }

  public func code(_ context: WalletContext) -> Result<String, WalletError> {
    let request =
      askedAmount.map {
        PaymentRequest(
          accountID: context.accountID, assetID: AssetID.xor, amount: $0,
          note: cleanNote.isEmpty ? nil : cleanNote
        )
      } ?? PaymentRequest(accountID: context.accountID)
    do {
      return .success(try wallet.service.paymentCode(request, context))
    } catch {
      return .failure(WalletError(error))
    }
  }
}
