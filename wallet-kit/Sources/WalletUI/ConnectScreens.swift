import SwiftUI
import WalletCore
import WalletDesign

/// Pairs the wallet with one app. Its requests open over any screen, see `RequestSheet`.
struct ConnectScreen: View {
  @Environment(ConnectModel.self) private var connect
  @Environment(WalletModel.self) private var model
  @State private var link = ""

  var body: some View {
    Screen(.connect) {
      VStack(alignment: .leading, spacing: 18) {
        if let problem = connect.problem { Notice(Wording.connect(problem), tone: .danger) }
        if let error = connect.error { Notice(Wording.error(error), tone: .danger) }
        switch connect.phase {
        case .idle: pairing
        case .linked(let link): review(link, isBusy: false)
        case .connecting(let link): review(link, isBusy: true)
        case .offered(let offer): approval(offer, isBusy: false)
        case .approving(let offer): approval(offer, isBusy: true)
        case .connected(let offer): connected(offer)
        }
      }
      .frame(maxWidth: 640)
    }
  }

  // MARK: Pairing

  private var pairing: some View {
    Panel(
      t("Connect an app"),
      detail: t("Scan a wallet-role QR from an app to connect it to this wallet. Every signing request still requires your approval.")
    ) {
      ScanButtons(
        title: t("Scan QR Code"),
        detail: t("Connect an app to this wallet. You approve every request here."), found: open
      )
      Field(t("IrohaConnect link")) {
        TextField("iroha://connect?…", text: $link)
          .textFieldStyle(.plain)
          .autocorrectionDisabled()
          #if os(iOS)
            .textInputAutocapitalization(.never)
            .keyboardType(.URL)
          #endif
          .onSubmit { open(link) }
      }
      Button(t("Continue")) { open(link) }
        .buttonStyle(PrimaryButtonStyle(fills: true))
        .disabled(link.isEmpty || model.context == nil)
    }
  }

  private func open(_ text: String) {
    guard let context = model.context else { return }
    connect.open(text, context)
    link = ""
  }

  private func review(_ link: ConnectLink, isBusy: Bool) -> some View {
    Panel(
      t("Approve connection?"), detail: t("Review connection details before approving.")
    ) {
      FactList([
        Fact(t("Active account"), model.context?.accountID ?? "—", isCode: true),
        Fact(t("Endpoint"), link.node, isCode: true),
        Fact(t("Network ID"), link.networkID, isCode: true),
        Fact(t("Session ID"), link.sessionID, isCode: true),
      ])
      Button {
        Task { if let context = model.context { await connect.connect(context) } }
      } label: {
        ButtonLabel(isBusy ? t("Waiting for wallet request...") : t("Continue"), isBusy: isBusy)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(isBusy || connect.problem != nil)
      Button(t("Cancel")) { connect.close() }.buttonStyle(SecondaryButtonStyle(fills: true))
    }
  }

  private func approval(_ offer: ConnectOffer, isBusy: Bool) -> some View {
    Panel(
      t("Approve connection?"),
      detail: t("Review the requesting app details before allowing it to send wallet requests.")
    ) {
      appName(offer)
      permissions(offer)
      Notice(t("The app learns your account ID. It cannot take anything by itself: you decide about every request."))
      Button { Task { await connect.approve() } } label: {
        ButtonLabel(t("Approve connection"), isBusy: isBusy)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(isBusy)
      Button(t("Reject")) { connect.close() }
        .buttonStyle(SecondaryButtonStyle(fills: true))
    }
  }

  private func appName(_ offer: ConnectOffer) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(offer.appName ?? t("An app without a name"))
        .type(WalletType.title.with(size: 22), WalletColor.textStrong)
      Text(t("This is the name the app gives itself. The wallet cannot check it."))
        .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        .fixedSize(horizontal: false, vertical: true)
    }
  }

  private func permissions(_ offer: ConnectOffer) -> some View {
    var facts: [Fact] = []
    if offer.canRequestTransactions {
      facts.append(Fact(t("May ask for"), t("Transaction signature")))
    }
    for domain in offer.messageDomains {
      facts.append(Fact(t("Raw message signature"), domain, isCode: true))
    }
    if facts.isEmpty { facts = [Fact(t("May ask for"), t("None"))] }
    return FactList(facts)
  }

  // MARK: Connected

  private func connected(_ offer: ConnectOffer) -> some View {
    Panel {
      Pill(t("Connected"), tone: .success)
      appName(offer)
      permissions(offer)
      AccountLabel(accountID: offer.accountID, name: t("Active account"))
      switch connect.lastAnswer {
      case .signed: Notice(t("Signed and sent to the app."), tone: .success)
      case .declined: Notice(t("You declined the last request."))
      case .expired: Notice(t("The last request timed out. Nothing was signed."), tone: .warning)
      case .refused(let refusal): Notice(Wording.refusal(refusal), tone: .warning)
      case nil:
        Text(t("Keep this app open. Requests appear here by themselves."))
          .type(WalletType.body, WalletColor.textMuted)
          .fixedSize(horizontal: false, vertical: true)
      }
      Button(t("Disconnect")) { connect.close() }
        .buttonStyle(SecondaryButtonStyle(.danger, fills: true))
    }
  }
}

// MARK: Requests

extension View {
  /// The open request of the connected app, over any screen but another review.
  func connectSheet(_ parts: WalletParts) -> some View {
    sheet(
      isPresented: Binding(
        get: { parts.connect.request != nil && parts.model.action.phase == nil }, set: { _ in }
      )
    ) {
      RequestSheet()
        .environment(parts.connect)
        .walletEnvironment(parts.model)
    }
  }
}

private struct RequestSheet: View {
  @Environment(ConnectModel.self) private var connect
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(spacing: 0) {
      ScrollView {
        VStack(alignment: .leading, spacing: 18) {
          if model.service.isSample { Pill(t("Sample data"), tone: .warning) }
          if let request = connect.request { details(request) }
        }
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
      }
      Hairline()
      buttons.padding(20)
    }
    .background { Rectangle().fill(WalletColor.surface).ignoresSafeArea() }
    .interactiveDismissDisabled()
    #if os(macOS)
      .frame(width: 560, height: 680)
    #else
      .presentationDetents([.large])
    #endif
  }

  @ViewBuilder private func details(_ request: ConnectRequest) -> some View {
    VStack(alignment: .leading, spacing: 6) {
      Text(appName).type(WalletType.body.with(size: 14), WalletColor.textMuted)
      Text(title(request)).type(WalletType.title, WalletColor.textStrong)
        .accessibilityAddTraits(.isHeader)
    }
    Notice(t("This request will not be signed or answered unless you approve it here."))
    switch request.content {
    case .transaction(let transaction): TransactionDetails(transaction: transaction)
    case .message(let message): MessageDetails(message: message)
    }
    ExpiryLabel(date: request.expiresAt)
  }

  private var appName: String {
    guard case .connected(let offer) = connect.phase else { return "" }
    return offer.appName ?? t("An app without a name")
  }

  private func title(_ request: ConnectRequest) -> String {
    switch request.content {
    case .transaction: t("Approve transaction signature?")
    case .message: t("Sign this message?")
    }
  }

  private var buttons: some View {
    HStack(spacing: 10) {
      Button(t("Reject")) { Task { await connect.answer(approves: false) } }
        .buttonStyle(SecondaryButtonStyle(fills: true))
        .keyboardShortcut(.cancelAction)
      Button { Task { await connect.answer(approves: true) } } label: {
        ButtonLabel(t("Approve and sign"), isBusy: connect.isAnswering)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
    }
    .disabled(connect.isAnswering)
  }
}

/// Every field of the transaction, by the ledger's own names. Nothing is left out.
private struct TransactionDetails: View {
  let transaction: ConnectRequest.Transaction

  var body: some View {
    ForEach(Array(transaction.instructions.enumerated()), id: \.offset) { index, instruction in
      let (name, fields) = instruction.namedFields
      Panel("\(index + 1). \(name)") { FactList(facts(fields)) }
    }
    Panel(t("Transaction details")) {
      FactList(facts(transaction.payload))
      FactList([
        Fact(t("Transaction hash to sign"), transaction.hash, isCode: true),
        Fact(t("Signing payload bytes"), Wording.number(UInt64(transaction.size))),
      ])
    }
  }

  private func facts(_ value: JSONValue) -> [Fact] {
    value.leaves.map { Fact($0.path, $0.text, isCode: true) }
  }
}

private struct MessageDetails: View {
  let message: ConnectRequest.Message

  var body: some View {
    Panel(t("Message")) {
      Text(text)
        .font(.system(.callout, design: .monospaced))
        .foregroundStyle(WalletColor.textStrong)
        .textSelection(.enabled)
        .fixedSize(horizontal: false, vertical: true)
      FactList([
        Fact(t("Domain"), message.domain, isCode: true),
        Fact(t("Signing payload bytes"), Wording.number(UInt64(message.bytes.count))),
        Fact("SHA-256", message.digest, isCode: true),
        Fact(t("Key for messages"), message.signingKey, isCode: true),
      ])
    }
    Notice(t("The wallet signs messages with a key of their own. It cannot move funds."))
  }

  /// Only a text without hidden characters is shown as one.
  private var text: String {
    if message.bytes.isEmpty { return t("None") }
    if let text = message.readableText { return text }
    let start = message.bytes.prefix(96).hexText
    return "0x" + start + (message.bytes.count > 96 ? "…" : "")
  }
}
