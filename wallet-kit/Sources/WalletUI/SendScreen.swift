import SwiftUI
import WalletCore
import WalletDesign

struct SendScreen: View {
  private enum Focus { case recipient, amount, memo }

  @State private var form: SendModel
  @FocusState private var focus: Focus?
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router

  init(wallet: WalletModel) { _form = State(initialValue: SendModel(wallet: wallet)) }

  var body: some View {
    Screen(.send) {
      ResourceContent(model.holdings, retry: model.refresh) { _ in
        if form.choices.isEmpty {
          EmptyMessage(.receive, t("No assets yet. Receive funds to get started.")) {
            Button(t("Receive funds")) { router.open(.receive) }.buttonStyle(PrimaryButtonStyle())
          }
          .panelBackground()
        } else {
          Panel { fields }.frame(maxWidth: 640)
        }
      }
    }
    .onAppear {
      if let asset = router.assetToSend { form.assetID = asset }
    }
    .onChange(of: model.action.phase) { _, phase in
      if case .finished(_, .finalized) = phase { form.clear() }
    }
  }

  @ViewBuilder private var fields: some View {
    if form.choices.count > 1 { AssetField(assetID: Bindable(form).assetID, choices: form.choices) }

    Field(
      t("Recipient"), help: t("Paste a wallet address or enter a registered alias."),
      error: form.recipientError.map(Wording.error)
    ) {
      TextField("", text: $form.recipient, axis: .vertical)
        .lineLimit(1...4)
        .focused($focus, equals: .recipient)
        .textFieldStyle(.plain)
        .autocorrectionDisabled()
        #if os(iOS)
          .textInputAutocapitalization(.never)
        #endif
    }
    ScanButtons(title: t("Scan payment QR"), detail: t("Scan a wallet address QR.")) {
      form.scanned($0)
    }
    if let error = form.scanError { Notice(Wording.error(error), tone: .danger) }

    VStack(alignment: .leading, spacing: 8) {
      Field(t("Amount"), error: form.amountProblem.map(Wording.problem)) {
        HStack(spacing: 10) {
          TextField(text: $form.amount, prompt: Text(verbatim: "0")) { Text(t("Amount")) }
            .textFieldStyle(.plain)
            .focused($focus, equals: .amount)
            .type(WalletType.heading.with(size: 24), WalletColor.textStrong)
            .monospacedDigit()
            #if os(iOS)
              .keyboardType(.decimalPad)
            #endif
          KamonCrest(id: form.assetID, size: .small)
          Text(AssetID.label(form.assetID)).type(WalletType.strong, WalletColor.textStrong).lineLimit(1)
        }
      }
      HStack {
        Text(t("Available balance")).type(WalletType.body.with(size: 14), WalletColor.textMuted)
        Spacer()
        Text(form.balance.map(Wording.amount) ?? "—")
          .type(WalletType.strong.with(size: 14), WalletColor.textStrong)
          .monospacedDigit()
      }
      .accessibilityElement(children: .combine)
      if form.balance == nil { Notice(t("This wallet holds none of this asset."), tone: .warning) }
    }

    Field(
      t("Memo (optional)"),
      error: form.isMemoTooLong
        ? t("Use at most {count} characters.", ["count": WalletAction.Transfer.maximumMemo]) : nil
    ) {
      TextField("", text: $form.memo, axis: .vertical)
        .lineLimit(1...4)
        .textFieldStyle(.plain)
        .focused($focus, equals: .memo)
    }

    AvailabilityNotice(.transfer)
    Button {
      focus = nil
      Task { await form.review() }
    } label: {
      ButtonLabel(t("Review payment"), isBusy: form.isResolving)
    }
    .buttonStyle(PrimaryButtonStyle(fills: true))
    .disabled(!form.isReady || model.availability(of: .transfer) != .available)
  }
}
