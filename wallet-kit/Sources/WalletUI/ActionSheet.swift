import SwiftUI
import WalletCore
import WalletDesign

extension View {
  /// The review of whatever write is under way, over any screen.
  func actionSheet(_ model: WalletModel) -> some View {
    sheet(
      isPresented: Binding(
        get: { model.action.phase != nil }, set: { if !$0 { model.action.close() } }
      )
    ) {
      ActionSheet().walletEnvironment(model)
    }
  }
}

/// Shows exactly what will be signed, asks once, and reports only what a block proves.
public struct ActionSheet: View {
  @Environment(WalletModel.self) private var model
  @ScaledMetric private var spacing: CGFloat = 18

  public init() {}

  public var body: some View {
    let flow = model.action
    VStack(spacing: 0) {
      ScrollView {
        VStack(alignment: .leading, spacing: spacing) {
          if model.service.isSample { Pill(t("Sample data"), tone: .warning) }
          switch flow.phase {
          case .terms(let action): TermsContent(action: action)
          case .preparing(let action): progress(action, t("Checking the details and network fee…"))
          case .review(let review, let previous): ReviewContent(review: review, previousFees: previous)
          case .confirming(let review):
            progress(review.action, t("Signing and waiting for the network to confirm…"))
          case .finished(let review, let outcome): OutcomeContent(review: review, outcome: outcome)
          case .failed(let action, let error): FailureContent(action: action, error: error)
          case nil: EmptyView()
          }
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
      }
      // The decision stays in sight, however long the details are.
      if case .review(let review, _) = flow.phase {
        Hairline()
        ReviewButtons(review: review).padding(20)
      }
    }
    .background { Rectangle().fill(WalletColor.surface).ignoresSafeArea() }
    .interactiveDismissDisabled(flow.isBusy)
    #if os(macOS)
      .frame(width: 520, height: 680)
    #else
      .presentationDetents([.large])
      .presentationDragIndicator(.visible)
    #endif
  }

  private func progress(_ action: WalletAction, _ text: String) -> some View {
    VStack(alignment: .leading, spacing: spacing) {
      Text(ActionWording.title(action)).type(WalletType.title, WalletColor.textStrong)
      HStack(spacing: 12) {
        ProgressView().controlSize(.small)
        Text(text).type(WalletType.body, WalletColor.text)
      }
      .frame(minHeight: 60)
      .accessibilityElement(children: .combine)
    }
  }
}

/// A shared lease asks for a signature on its terms before there is a transaction.
private struct TermsContent: View {
  let action: WalletAction
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(alignment: .leading, spacing: 18) {
      VStack(alignment: .leading, spacing: 6) {
        Text(t("Check before you sign")).type(WalletType.body.with(size: 14), WalletColor.textMuted)
        Text(ActionWording.title(action)).type(WalletType.title, WalletColor.textStrong)
          .accessibilityAddTraits(.isHeader)
      }
      Notice(
        t("You sign these terms first. Then you see the network fee and decide about the payment.")
      )
      Panel { FactList(ActionWording.facts(action)) }
      VStack(spacing: 10) {
        Button(t("Sign the terms")) { Task { await model.action.agree() } }
          .buttonStyle(PrimaryButtonStyle(fills: true))
        Button(t("Cancel")) { model.action.close() }
          .buttonStyle(SecondaryButtonStyle(fills: true))
          .keyboardShortcut(.cancelAction)
      }
    }
  }
}

private struct ReviewContent: View {
  let review: ActionReview
  let previousFees: [ActionReview.Fee]?
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(alignment: .leading, spacing: 18) {
      VStack(alignment: .leading, spacing: 6) {
        Text(t("Check before you sign")).type(WalletType.body.with(size: 14), WalletColor.textMuted)
        Text(ActionWording.title(review.action)).type(WalletType.title, WalletColor.textStrong)
          .accessibilityAddTraits(.isHeader)
      }
      if previousFees != nil {
        Notice(
          t("Review the updated maximum amounts before confirming again."),
          title: t("Network fee updated"), tone: .warning
        )
      }
      if case .transfer(let transfer) = review.action {
        BalanceText(amount: transfer.amount, style: WalletType.display.with(size: 40))
        HStack(spacing: 8) {
          KamonCrest(id: transfer.assetID, size: .small)
          Text(AssetID.label(transfer.assetID)).type(WalletType.strong, WalletColor.textStrong)
        }
        party(t("Recipient"), transfer.recipient)
      }
      if let note = ActionWording.consequence(review.action) { Notice(note) }
      Panel { FactList(ActionWording.facts(review.action) + created + costs) }
      MoreDetails(t("Payment details")) {
        FactList([
          Fact(t("From"), review.accountID, isCode: true),
          Fact(t("Network"), model.connection.network.name),
          Fact(t("Network ID"), review.network.networkID, isCode: true),
        ])
      }
      ExpiryLabel(date: review.expiresAt)
    }
  }

  private func party(_ title: String, _ accountID: String) -> some View {
    VStack(alignment: .leading, spacing: 8) {
      Text(title).type(WalletType.label, WalletColor.textMuted)
      HStack(alignment: .top, spacing: 12) {
        KamonCrest(id: accountID)
        Text(accountID)
          .font(.system(.callout, design: .monospaced))
          .foregroundStyle(WalletColor.textStrong)
          .textSelection(.enabled)
          .fixedSize(horizontal: false, vertical: true)
      }
      .accessibilityElement(children: .combine)
    }
  }

  private var created: [Fact] {
    review.createdID.map { [Fact(t("Reference"), $0, isCode: true)] } ?? []
  }

  private var costs: [Fact] {
    var facts = review.fees.map {
      Fact(
        $0.kind == .network ? t("Maximum network fee") : "\(t("Maximum network fee")) · \(t("Execution"))",
        Wording.amount($0.maximum)
      )
    }
    for debit in review.maximumDebits {
      facts.append(Fact(t("Maximum total debit"), Wording.amount(debit)))
      if let balance = model.balance(of: debit.assetID) {
        let left = balance.subtracting(debit.amount)
        facts.append(
          Fact(
            t("Estimated balance after maximum debit"),
            left.map { Wording.amount(AssetAmount(debit.assetID, $0)) } ?? t("Not enough")
          )
        )
      }
    }
    return facts
  }
}

private struct ReviewButtons: View {
  let review: ActionReview
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(spacing: 10) {
      if !isAffordable { Notice(Wording.error(.insufficientFunds), tone: .danger) }
      HStack(spacing: 10) {
        Button(review.action.kind == .transfer ? t("Edit payment") : t("Cancel")) {
          model.action.close()
        }
        .buttonStyle(SecondaryButtonStyle(fills: true))
        .keyboardShortcut(.cancelAction)
        Button { Task { await model.action.confirm() } } label: {
          ButtonLabel(
            review.action.kind == .transfer ? t("Confirm and send") : t("Approve and sign")
          )
        }
        .buttonStyle(PrimaryButtonStyle(fills: true))
        .disabled(!isAffordable)
      }
    }
  }

  private var isAffordable: Bool {
    review.maximumDebits.allSatisfy { debit in
      model.balance(of: debit.assetID).map { $0 >= debit.amount } ?? true
    }
  }
}

/// Counts down the two minutes in which a review can be confirmed.
struct ExpiryLabel: View {
  let date: Date

  var body: some View {
    TimelineView(.periodic(from: .now, by: 1)) { timeline in
      let left = max(0, date.timeIntervalSince(timeline.date))
      Text("\(t("Review expires")) · \(Wording.period(left.rounded(.up)))")
        .type(WalletType.body.with(size: 13), left < 20 ? WalletColor.warning : WalletColor.textMuted)
        .monospacedDigit()
    }
    .accessibilityElement(children: .combine)
  }
}

private struct OutcomeContent: View {
  let review: ActionReview
  let outcome: ActionOutcome
  @Environment(WalletModel.self) private var model
  @State private var isChecking = false

  var body: some View {
    VStack(alignment: .leading, spacing: 18) {
      switch outcome {
      case .finalized(let hash, let height):
        Text(ActionWording.done(review.action)).type(WalletType.title, WalletColor.textStrong)
          .accessibilityAddTraits(.isHeader)
        Notice(
          t("Finalized in block {block}.", ["block": Wording.number(height)]),
          title: t("Confirmed by the network"), tone: .success
        )
        if let id = review.createdID {
          VStack(alignment: .leading, spacing: 10) {
            FactList([Fact(t("Reference"), id, isCode: true)])
            CopyButton(t("Copy reference"), id)
          }
        }
        reference(hash)
      case .pending(let hash):
        Text(t("Payment confirmation unavailable")).type(WalletType.title, WalletColor.textStrong)
          .accessibilityAddTraits(.isHeader)
        Notice(
          t("It was sent, but the network has not confirmed it yet. Checking again will not send it twice."),
          tone: .warning
        )
        reference(hash)
        Button {
          Task {
            isChecking = true
            await model.action.checkAgain()
            isChecking = false
          }
        } label: {
          ButtonLabel(t("Check payment status"), isBusy: isChecking)
        }
        .buttonStyle(PrimaryButtonStyle(fills: true))
        .disabled(isChecking)
      case .rejected(let hash, let reason):
        Text(t("The network rejected this")).type(WalletType.title, WalletColor.textStrong)
          .accessibilityAddTraits(.isHeader)
        Notice(
          t("The network checked this and refused it. Nothing you asked for was changed."),
          tone: .danger
        )
        FactList([Fact(t("Rejection reason"), reason)])
        if let hash { reference(hash) }
      case .reviewChanged: EmptyView()
      }
      Button(t("Done")) { model.action.close() }
        .buttonStyle(SecondaryButtonStyle(fills: true))
        .keyboardShortcut(.defaultAction)
    }
  }

  private func reference(_ hash: String) -> some View {
    VStack(alignment: .leading, spacing: 10) {
      FactList([Fact(t("Transaction ID"), hash, isCode: true)])
      CopyButton(t("Copy transaction ID"), hash)
    }
  }
}

private struct FailureContent: View {
  let action: WalletAction
  let error: WalletError
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(alignment: .leading, spacing: 18) {
      Text(t("Nothing was sent")).type(WalletType.title, WalletColor.textStrong)
        .accessibilityAddTraits(.isHeader)
      Notice(Wording.error(error), title: ActionWording.title(action), tone: .danger)
      Button(t("Review again")) { Task { await model.action.reviewAgain() } }
        .buttonStyle(PrimaryButtonStyle(fills: true))
      Button(t("Close")) { model.action.close() }
        .buttonStyle(SecondaryButtonStyle(fills: true))
        .keyboardShortcut(.cancelAction)
    }
  }
}
