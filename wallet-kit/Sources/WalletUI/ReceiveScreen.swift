import SwiftUI
import WalletCore
import WalletDesign

struct ReceiveScreen: View {
  @State private var isSaving = false
  @Environment(ReceiveModel.self) private var form
  @Environment(WalletModel.self) private var model

  var body: some View {
    @Bindable var form = form
    Screen(.receive) {
      if let context = model.context {
        let code = form.code(context)
        // The address stays in view when there is no code for the amount.
        let text = (try? code.get()) ?? context.accountID
        Columns {
          Segments(
            [(false, t("Account ID")), (true, t("Ask for an amount"))],
            selection: $form.asksAmount
          )
          address(context, code: text)
        } trailing: {
          if form.asksAmount { request(code) }
          Panel {
            AccountLabel(accountID: context.accountID, name: context.wallet.name, size: .large)
            Hairline()
            FactList([Fact(t("Network"), context.connection.network.name)])
            Text(t("Share this address with the sender. Make sure they use the same network."))
              .type(WalletType.body.with(size: 14), WalletColor.textMuted)
              .fixedSize(horizontal: false, vertical: true)
          }
        }
        .fileExporter(
          isPresented: $isSaving, document: QRCode.png(text).map(DataFile.init),
          contentType: .png,
          defaultFilename: text == context.accountID ? "iroha-account-qr" : "iroha-payment-qr"
        ) { _ in }
      }
    }
  }

  private func address(_ context: WalletContext, code: String) -> some View {
    Panel {
      QRCodeView(text: code)
        .frame(maxWidth: 300)
        .frame(maxWidth: .infinity)
      if let amount = form.askedAmount, code != context.accountID {
        Text(Wording.amount(AssetAmount(AssetID.xor, amount)))
          .type(WalletType.heading.with(size: 24), WalletColor.textStrong)
          .monospacedDigit()
          .multilineTextAlignment(.center)
          .frame(maxWidth: .infinity)
      }
      Text(context.accountID)
        .font(.system(.callout, design: .monospaced))
        .foregroundStyle(WalletColor.textStrong)
        .multilineTextAlignment(.center)
        .textSelection(.enabled)
        .frame(maxWidth: .infinity)
      HStack(spacing: 12) {
        CopyButton(t("Copy address"), context.accountID, fills: true)
        Button(t("Save QR")) { isSaving = true }
          .buttonStyle(PrimaryButtonStyle(fills: true))
      }
    }
  }

  private func request(_ code: Result<String, WalletError>) -> some View {
    @Bindable var form = form
    return Panel {
      Field(t("Amount (XOR)"), error: form.amountProblem.map(Wording.problem)) {
        TextField(text: $form.amount, prompt: Text(verbatim: "0")) { Text(t("Amount (XOR)")) }
          .textFieldStyle(.plain)
          .type(WalletType.heading.with(size: 24), WalletColor.textStrong)
          .monospacedDigit()
          #if os(iOS)
            .keyboardType(.decimalPad)
          #endif
      }
      Field(
        t("Note (optional)"), help: t("The payer sees this note before paying."),
        error: form.isNoteTooLong ? t("This note is too long. Shorten it.") : nil
      ) {
        TextField("", text: $form.note).textFieldStyle(.plain)
      }
      if case .failure(let error) = code {
        Notice(Wording.error(error), title: t("The code could not be made"), tone: .danger)
      }
    }
  }
}
