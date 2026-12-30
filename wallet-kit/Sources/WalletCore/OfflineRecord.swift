import Foundation

/// One record of an offline wallet, as the network keeps it. Reading it proves nothing:
/// a record has to be checked elsewhere before anyone relies on it.
public struct OfflineRecordQuery: Hashable, Sendable {
  public enum Kind: String, CaseIterable, Sendable {
    case loadIssuance = "load-issuance"
    case loadFinality = "load-finality"
    case loadEpoch = "load-epoch"
    case ledgerFinality = "ledger-finality"
    case ledgerEpoch = "ledger-epoch"

    public var isLedger: Bool { self == .ledgerFinality || self == .ledgerEpoch }
    public var isEpoch: Bool { self == .loadEpoch || self == .ledgerEpoch }

    /// The largest answer that Iroha gives, in bytes.
    public var maximumBytes: Int {
      switch self {
      case .loadIssuance: 512
      case .loadFinality: 1_064_960
      case .loadEpoch, .ledgerEpoch: 1_048_576
      case .ledgerFinality: 2_113_536
      }
    }
  }

  public var kind: Kind
  public var schemeID: String
  public var walletID: String
  /// The request of a load, or the hash of a ledger entry.
  public var reference: String
  public var boundary: String

  public init(
    kind: Kind = .loadIssuance, schemeID: String = "", walletID: String = "",
    reference: String = "", boundary: String = "2"
  ) {
    self.kind = kind
    self.schemeID = schemeID
    self.walletID = walletID
    self.reference = reference
    self.boundary = boundary
  }

  /// The way to the record. Nothing unless every part is written exactly as Iroha does.
  public var path: [String]? {
    let ids = [schemeID, walletID, reference]
    guard ids.allSatisfy(Self.isID) else { return nil }
    if kind.isLedger, let last = reference.last?.hexDigitValue, last & 1 == 0 { return nil }
    let root = [
      "v1", "kagemusha", schemeID, "wallets", walletID, kind.isLedger ? "ledger" : "loads", reference,
    ]
    switch kind {
    case .loadIssuance: return root
    case .loadFinality, .ledgerFinality: return root + ["finality"]
    case .loadEpoch, .ledgerEpoch:
      guard let number = UInt64(boundary), number >= 2, String(number) == boundary else { return nil }
      return root + ["epochs", boundary]
    }
  }

  private static func isID(_ text: String) -> Bool {
    text.wholeMatch(of: /[0-9a-f]{64}/) != nil && text.contains { $0 != "0" }
  }
}
