import Foundation
import WalletCore
import WalletDesign

/// How the wallet says things that more than one screen needs.
@MainActor
enum Wording {
  /// Set by the root view, so that messages can name the network in use.
  static var networkName = WalletNetwork.taira.shortName

  static func blocked(_ status: EndpointReport.Status) -> String {
    switch status {
    case .matched:
      t("This server is not an official one, so you can look but not send.")
    case .mismatched:
      t("The server belongs to a different network. Sending is paused.")
    case .blocked: t("The server runs a network version that is no longer in use. Sending is paused.")
    case .conflicting: t("The server gave two different answers about its network. Sending is paused.")
    case .unverified: t("Endpoint identity could not be verified. Reads remain available.")
    case .unreachable: t("The network did not answer. Check your connection and try again.")
    case .notSecured:
      t("A secure connection to the server could not be made. Check the date on this device and update its system, or try another internet connection.")
    }
  }

  static func network(_ report: EndpointReport?) -> (text: String, tone: Tone) {
    switch report?.access {
    case nil: (t("Checking the network…"), .neutral)
    case .readWrite: (t("Network ready"), .success)
    case .readOnly: (t("Read only"), .warning)
    case .offline: (t("Offline"), .danger)
    }
  }

  static func direction(_ item: ActivityItem) -> String {
    switch item.direction {
    case .incoming: t("Received")
    case .outgoing: t("Sent")
    case .own: t("Own account")
    }
  }

  static func status(_ status: ActivityItem.Status) -> (text: String, tone: Tone) {
    switch status {
    case .confirmed: (t("Confirmed by the network"), .success)
    case .pending: (t("Pending"), .warning)
    case .rejected: (t("Rejected"), .danger)
    }
  }

  static func validator(_ status: Validator.Status) -> (text: String, tone: Tone) {
    switch status {
    case .active: (t("Active"), .success)
    case .pendingActivation: (t("Pending activation"), .warning)
    case .awaitingReadiness: (t("Awaiting readiness"), .warning)
    case .exiting: (t("Exiting"), .warning)
    case .exited: (t("Exited"), .neutral)
    case .slashed: (t("Slashed"), .danger)
    }
  }

  static func subscription(_ status: Subscription.Status) -> (text: String, tone: Tone) {
    switch status {
    case .active: (t("Active"), .success)
    case .paused: (t("Paused"), .neutral)
    case .pastDue: (t("Past due"), .danger)
    case .canceled: (t("Canceled"), .neutral)
    case .suspended: (t("Suspended"), .warning)
    }
  }

  static func choice(_ choice: BallotChoice) -> (title: String, detail: String) {
    switch choice {
    case .aye: (t("Aye"), t("Support it"))
    case .nay: (t("Nay"), t("Oppose it"))
    case .abstain: (t("Abstain"), t("Count toward turnout only"))
    }
  }

  static func refusal(_ code: String?) -> String {
    switch code {
    case "NOT_OPEN_YET": t("Opens soon")
    case "CLOSED": t("Citizen voting is closed")
    case "CITIZENSHIP_REQUIRED":
      t("Only citizens can vote. Become a citizen before voting closes and this vote opens to you.")
    case "BALLOT_PERMISSION_REQUIRED":
      t("This vote is only for accounts that the network has invited. The people who run the network can add you.")
    case "BALLOT_SLASHED":
      t("Part of your lock was taken as a penalty, so this vote can no longer be changed. The rest returns when the lock ends.")
    default: t("This network does not offer this feature yet.")
    }
  }

  static func escrow(_ status: Escrow.Status) -> (text: String, tone: Tone) {
    switch status {
    case .open: (t("For sale"), .success)
    case .accepted: (t("Buyer joined"), .warning)
    case .paymentSent: (t("Payment sent"), .warning)
    case .disputed: (t("In court"), .danger)
    case .released: (t("Finished"), .neutral)
    case .cancelled: (t("Cancelled"), .neutral)
    case .resolved: (t("Decided"), .neutral)
    case .locked: (t("Locked"), .neutral)
    case .drawnDown: (t("Paid out"), .neutral)
    case .expired: (t("Expired"), .neutral)
    }
  }

  static func body(_ name: String) -> String {
    switch name {
    case "rules-committee": t("Rules Committee")
    case "agenda-council": t("Agenda Council")
    case "interest-panel": t("Interest Panel")
    case "review-panel": t("Review Panel")
    case "coordination-council": t("Coordination Council")
    case "mpc-committee": t("Key Committee")
    case "fma-committee": t("Finance Committee")
    case "oversight-committee": t("Oversight Committee")
    case "policy-jury": t("Policy Jury")
    case "confirmation-jury": t("Confirmation Jury")
    default: name
    }
  }

  static func proposal(_ kind: String) -> String {
    switch kind {
    case "DEPLOY_CONTRACT": t("New smart contract")
    case "RUNTIME_UPGRADE": t("Network upgrade")
    case "SCCP_ROUTE_GOVERNANCE": t("Bridge route change")
    case "VALIDATION_FEE_POLICY": t("Validator fee rules")
    case "VALIDATION_FEE_PAYOUT_LIFECYCLE": t("Validator fee payouts")
    case "MUSUBI_REGISTRY_GOVERNANCE": t("Software package registry")
    case "SORAFS_PROVIDER_GOVERNANCE": t("File storage providers")
    case "CONTRACT_LIFECYCLE_GOVERNANCE": t("Smart contract change")
    case "CONTRACT_EMERGENCY_HOLD": t("Emergency stop of a smart contract")
    case "GLOBAL_DATA_TRIGGER_PERMISSION_GOVERNANCE": t("Permission for automatic actions")
    default: kind.replacing("_", with: " ").capitalized(with: Locale(identifier: "en"))
    }
  }

  /// An estimate, in whole minutes unless it is less than one.
  static func roughly(_ seconds: TimeInterval) -> String {
    period(seconds < 60 ? seconds : (seconds / 60).rounded() * 60)
  }

  static func period(_ seconds: TimeInterval) -> String {
    Duration.seconds(seconds).formatted(
      .units(allowed: [.days, .hours, .minutes, .seconds], width: .wide, maximumUnitCount: 2)
        .locale(Localizer.shared.language.locale)
    )
  }

  static func date(_ date: Date) -> String {
    date.formatted(
      Date.FormatStyle(date: .abbreviated, time: .shortened, locale: Localizer.shared.language.locale)
    )
  }

  static func relative(_ date: Date) -> String {
    date.formatted(
      Date.RelativeFormatStyle(
        presentation: .named, unitsStyle: .abbreviated, locale: Localizer.shared.language.locale
      )
    )
  }

  static func list(_ items: [String]) -> String {
    items.formatted(.list(type: .and, width: .narrow).locale(Localizer.shared.language.locale))
  }

  static func number(_ value: Int) -> String {
    value.formatted(.number.locale(Localizer.shared.language.locale))
  }

  static func number(_ value: UInt64) -> String {
    value.formatted(.number.locale(Localizer.shared.language.locale))
  }

  static func amount(_ amount: TokenAmount) -> String {
    amount.formatted(locale: Localizer.shared.language.locale)
  }

  static func amount(_ amount: AssetAmount) -> String {
    "\(self.amount(amount.amount)) \(AssetID.label(amount.assetID))"
  }

  static func share(_ part: TokenAmount, of total: TokenAmount) -> Double {
    guard let part = Double(part.literal), let total = Double(total.literal), total > 0 else {
      return 0
    }
    return min(part / total, 1)
  }
}
