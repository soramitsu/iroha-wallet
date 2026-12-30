import Foundation
import WalletCore
import WalletDesign

@MainActor
enum ActionWording {
  static func title(_ action: WalletAction) -> String {
    switch action {
    case .transfer: t("Review payment")
    case .stake: t("Stake XOR")
    case .claimRewards: t("Claim Rewards")
    case .finalizeUnbond: t("Finalize Unbond")
    case .bondCitizenship(_, _, let current):
      current.isZero ? t("Become a citizen") : t("Add to your bond")
    case .releaseCitizenship: t("Leave Parliament")
    case .createReferendum: t("Publish question")
    case .castBallot: t("Cast my vote")
    case .raiseBallot: t("Strengthen my vote")
    case .respondToInvitation(_, let accepts): accepts ? t("Accept seat") : t("Decline seat")
    case .recordAbsence: t("Record my absence")
    case .endorseFinding: t("Endorse finding")
    case .openEscrow: t("Start a protected sale")
    case .updateEscrow(_, let change): escrow(change)
    case .openDispute: t("Go to court")
    case .ruleDispute: t("Record decision")
    case .subscribe: t("Subscribe to plan")
    case .changeSubscription(_, let change): subscription(change)
    case .joinLease: t("Join shared lease")
    case .createCall: t("New meeting")
    case .joinCall: t("Join meeting")
    case .endCall: t("End meeting")
    }
  }

  static func escrow(_ action: Escrow.Action) -> String {
    switch action {
    case .accept: t("Accept as buyer")
    case .markPaid: t("I have paid")
    case .release: t("Release funds to buyer")
    case .cancel: t("Cancel sale")
    case .dispute: t("Go to court")
    case .rule: t("Decide this case")
    }
  }

  static func subscription(_ change: WalletAction.SubscriptionChange) -> String {
    switch change {
    case .pause: t("Pause")
    case .resume: t("Resume")
    case .cancelAfterPeriod: t("Cancel at period end")
    case .keep: t("Keep subscription")
    case .chargeNow: t("Charge now")
    }
  }

  static func done(_ action: WalletAction) -> String {
    if case .transfer = action { t("Payment sent") } else { t("Finished") }
  }

  /// What the person should know before signing, beyond the amounts.
  static func consequence(_ action: WalletAction) -> String? {
    switch action {
    case .createReferendum:
      t("The question and its dates cannot be changed after this. Your bond stays locked until voting closes, so you cannot leave Parliament or publish another question before that.")
    case .castBallot, .raiseBallot: t("A vote can only get stronger, not weaker.")
    case .updateEscrow(_, .release):
      t("The locked funds go to the buyer right away. Do this only after the payment has arrived.")
    case .openDispute:
      t("The funds stay locked until a court decides. Nobody can release or cancel them before that.")
    case .bondCitizenship: t("The bond stays yours. Only the network fee is spent.")
    case .createCall:
      t("Anyone with the link can join. The title is public on the ledger; your name is not.")
    case .joinCall: t("Your account ID becomes part of the public record of this meeting.")
    case .endCall: t("This ends the meeting for everyone.")
    default: nil
    }
  }

  /// Every term that the wallet signs.
  private static func lease(_ query: LeaseQuery, _ baseFee: AssetAmount) -> [Fact] {
    let storage =
      switch query.storage {
      case .hot: t("Hot")
      case .warm: t("Warm")
      case .cold: t("Cold")
      }
    return [
      Fact(t("Repository"), query.repository), Fact(t("Pinned revision"), query.revision, isCode: true),
      Fact(t("Service name"), query.serviceName),
      Fact(t("Apartment name"), query.apartmentName.isEmpty ? t("None") : query.apartmentName),
      Fact(t("Storage class"), storage),
      Fact(t("Lease term"), Wording.period(Double(query.hours) * 3600)),
      Fact(t("Base fee"), Wording.amount(baseFee)),
    ]
  }

  private static func meeting(_ room: KaigiRoom) -> [Fact] {
    [
      Fact(t("Meeting title"), room.title ?? t("Untitled meeting")),
      Fact(t("Scheduled start"), Wording.date(Date(milliseconds: room.startsAt))),
      Fact(t("Meeting code"), room.code, isCode: true),
    ]
  }

  private static func meeting(_ meeting: KaigiMeeting) -> [Fact] {
    [
      Fact(t("Meeting title"), meeting.title ?? t("Untitled meeting")),
      Fact(t("Host wallet"), meeting.hostID, isCode: true),
      Fact(t("Meeting code"), meeting.invite.code, isCode: true),
    ]
  }

  static func facts(_ action: WalletAction) -> [Fact] {
    switch action {
    case .transfer(let transfer):
      transfer.memo.map { [Fact(t("Note"), $0)] } ?? []
    case .stake(let validator, _, let amount):
      [
        Fact(t("Validator"), validator.id, isCode: true),
        Fact(t("Amount"), Wording.amount(AssetAmount(AssetID.xor, amount))),
      ]
    case .claimRewards(_, let amount):
      [Fact(t("Claimable amount"), Wording.amount(AssetAmount(AssetID.xor, amount)))]
    case .finalizeUnbond(let validatorID, _, let unbond):
      [
        Fact(t("Validator"), validatorID, isCode: true),
        Fact(t("Returned to you"), Wording.amount(AssetAmount(AssetID.xor, unbond.amount))),
      ]
    case .bondCitizenship(let assetID, let amount, _):
      [Fact(t("Citizenship bond"), Wording.amount(AssetAmount(assetID, amount)))]
    case .releaseCitizenship(let assetID, let amount):
      [Fact(t("Returned to you"), Wording.amount(AssetAmount(assetID, amount)))]
    case .createReferendum(let title, let question, let start, let end):
      [
        Fact(t("Title"), title), Fact(t("Question"), question),
        Fact(t("Referendum start height"), Wording.number(start)),
        Fact(t("Referendum end height"), Wording.number(end)),
      ]
    case .castBallot(let referendum, let ballot), .raiseBallot(let referendum, let ballot):
      [
        Fact(t("Question"), referendum.title),
        Fact(t("Your vote"), Wording.choice(ballot.choice).title),
        Fact(
          t("Locked with your vote"),
          Wording.amount(AssetAmount(referendum.rules?.assetID ?? AssetID.xor, ballot.amount))
        ),
        Fact(t("Lock duration (blocks)"), Wording.number(ballot.blocks)),
      ]
    case .respondToInvitation(let duty, _), .recordAbsence(let duty):
      [Fact(t("Seat"), Wording.body(duty.body)), Fact(t("Proposal kind"), Wording.proposal(duty.proposalKind))]
    case .endorseFinding(let duty, let root):
      [Fact(t("Seat"), Wording.body(duty.body)), Fact(t("Result reference"), root, isCode: true)]
    case .openEscrow(let assetID, let amount):
      [Fact(t("For sale"), Wording.amount(AssetAmount(assetID, amount)))]
    case .updateEscrow(let escrow, _), .openDispute(let escrow, _):
      [
        Fact(t("Case code"), escrow.id, isCode: true),
        Fact(t("Locked amount"), Wording.amount(AssetAmount(escrow.assetID, escrow.amount))),
      ]
    case .ruleDispute(let escrow, let ruling, _):
      [
        Fact(t("Case code"), escrow.id, isCode: true),
        Fact(t("Buyer receives"), Wording.amount(AssetAmount(escrow.assetID, ruling.buyerAmount))),
        Fact(t("Seller receives"), Wording.amount(AssetAmount(escrow.assetID, ruling.sellerAmount))),
      ]
    case .subscribe(let plan):
      [Fact(t("Plan ID"), plan.id), Fact(t("Provider"), plan.provider, isCode: true)]
    case .changeSubscription(let subscription, _):
      [Fact(t("Subscription NFT ID"), subscription.id, isCode: true)]
    case .joinLease(let query, let baseFee): lease(query, baseFee)
    case .createCall(let room): meeting(room)
    case .joinCall(let answer): meeting(answer.meeting)
    case .endCall(let id): [Fact(t("Call"), id, isCode: true)]
    }
  }
}
