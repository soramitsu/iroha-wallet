import SwiftUI
import UniformTypeIdentifiers
import WalletCore
import WalletDesign

struct CourtsScreen: View {
  @State private var courts = Resource<CourtOverview>()
  @State private var code = ""
  @State private var amount = ""
  @State private var assetID = AssetID.xor
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router

  var body: some View {
    Screen(.courts, refresh: load) {
      AvailabilityNotice(.openEscrow)
      ResourceContent(courts, retry: load) { overview in
        Columns {
          if let docket = overview.docket {
            SectionTitle(t("Cases waiting for you"), detail: t("You are a court member and can decide disputes."))
            list(docket, empty: t("No open disputes"))
          }
          SectionTitle(t("Your cases"))
          list(overview.escrows, empty: t("No cases yet"))
        } trailing: {
          sale
          Panel(t("Have a case code?")) {
            Field(t("Case code")) {
              TextField("", text: $code).textFieldStyle(.plain).autocorrectionDisabled()
            }
            Button(t("Open case")) { router.push(.escrow(code)) }
              .buttonStyle(SecondaryButtonStyle(fills: true))
              .disabled(HashLiteral.hex(code) == nil)
          }
          Panel(t("How a protected sale works")) {
            Text(t("The ledger holds the goods until both sides are done. If you disagree, a court member decides from the evidence and the ledger pays out at once."))
              .type(WalletType.body.with(size: 14), WalletColor.text)
              .fixedSize(horizontal: false, vertical: true)
          }
        }
      }
    }
    .task(id: model.context) { await load() }
    .reloadsAfterAction(load)
  }

  private func load() async {
    guard let context = model.context else { return }
    await courts.load { [service = model.service] in try await service.courts(context) }
  }

  @ViewBuilder private func list(_ escrows: [Escrow], empty: String) -> some View {
    if escrows.isEmpty {
      EmptyMessage(.courts, empty).panelBackground()
    } else {
      VStack(spacing: 0) {
        ForEach(escrows) { escrow in
          if escrow != escrows.first { Hairline() }
          let status = Wording.escrow(escrow.status)
          LinkRow { router.push(.escrow(escrow.id)) } label: {
            KamonCrest(id: escrow.assetID)
            VStack(alignment: .leading, spacing: 3) {
              Text(Wording.amount(AssetAmount(escrow.assetID, escrow.amount)))
                .type(WalletType.strong, WalletColor.textStrong)
                .lineLimit(1)
              ViewThatFits(in: .horizontal) {
                Text("\(role(escrow)) · \(Wording.relative(escrow.createdAt))").lineLimit(1)
                VStack(alignment: .leading, spacing: 2) {
                  Text(role(escrow))
                  Text(Wording.relative(escrow.createdAt))
                }
              }
              .type(WalletType.body.with(size: 13), WalletColor.textMuted)
            }
            Spacer(minLength: 8)
            Pill(status.text, tone: status.tone)
          }
          .padding(.horizontal, 16)
          .padding(.vertical, 8)
          .accessibilityElement(children: .combine)
        }
      }
      .panelBackground()
    }
  }

  private func role(_ escrow: Escrow) -> String {
    switch escrow.role {
    case .seller: t("Seller")
    case .buyer: t("Buyer")
    case nil: t("Protected sale")
    }
  }

  private var sale: some View {
    let parsed = TokenAmount(typed: amount)
    let choices = model.holdings.value?.filter { $0.dataspace == nil } ?? []
    let problem = AmountProblem.of(amount, assetID: assetID, balance: model.balance(of: assetID))
    return Panel(t("Start a protected sale"), detail: t("Trade with someone you do not know yet")) {
      if choices.isEmpty {
        Text(t("This wallet has nothing to sell yet."))
          .type(WalletType.body.with(size: 14), WalletColor.textMuted)
      } else {
        AssetField(assetID: $assetID, choices: choices)
        Field(t("Amount"), error: problem.map(Wording.problem)) {
          TextField(text: $amount, prompt: Text(verbatim: "0")) { Text(t("Amount")) }
            .textFieldStyle(.plain)
            .monospacedDigit()
            #if os(iOS)
              .keyboardType(.decimalPad)
            #endif
        }
        Button(t("Review")) {
          guard let parsed, let context = model.context else { return }
          Task { await model.action.start(.openEscrow(assetID: assetID, amount: parsed), context) }
        }
        .buttonStyle(PrimaryButtonStyle(fills: true))
        .disabled(
          parsed == nil || problem != nil || model.availability(of: .openEscrow) != .available
        )
      }
    }
  }
}

struct EscrowScreen: View {
  let id: String
  @State private var escrow = Resource<Escrow>()
  @State private var evidence: [String] = []
  @State private var isChoosing = false
  @State private var buyerShare = ""
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(t("Case details"), subtitle: t(WalletFeature.courts.titleKey), refresh: load) {
      AvailabilityNotice(.updateEscrow)
      ResourceContent(escrow, retry: load) { escrow in
        Columns {
          Panel {
            HStack {
              BalanceText(amount: escrow.amount, style: WalletType.display.with(size: 36))
              Spacer(minLength: 12)
              let status = Wording.escrow(escrow.status)
              Pill(status.text, tone: status.tone)
            }
            HStack(spacing: 8) {
              KamonCrest(id: escrow.assetID, size: .small)
              Text(AssetID.label(escrow.assetID)).type(WalletType.strong, WalletColor.textStrong)
            }
            Hairline()
            AccountLabel(accountID: escrow.seller, name: t("Seller"))
            if let buyer = escrow.buyer { AccountLabel(accountID: buyer, name: t("Buyer")) }
            FactList([Fact(t("Case code"), escrow.id, isCode: true)])
            CopyButton(t("Copy case code"), escrow.id)
          }
          if let ruling = escrow.ruling {
            Panel(t("Decision of the court")) {
              FactList([
                Fact(t("Paid to buyer"), Wording.amount(AssetAmount(escrow.assetID, ruling.buyerAmount))),
                Fact(t("Seller receives"), Wording.amount(AssetAmount(escrow.assetID, ruling.sellerAmount))),
              ])
            }
          }
        } trailing: {
          Panel(t("How far this sale is")) { StageTrack(steps(escrow)) }
          actions(escrow)
        }
      }
    }
    .task(id: model.context) { await load() }
    .reloadsAfterAction(load)
    .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.item], allowsMultipleSelection: true) {
      if case .success(let urls) = $0 { add(urls) }
    }
  }

  private func load() async {
    guard let context = model.context else { return }
    await escrow.load { [service = model.service, id] in try await service.escrow(id, context) }
  }

  private func steps(_ escrow: Escrow) -> [StageTrack.Step] {
    let titles = [
      t("Seller locks the funds"), t("Buyer joined"), t("Payment sent"),
      escrow.status == .disputed || escrow.status == .resolved ? t("Court decides") : t("Funds released"),
    ]
    let current =
      switch escrow.status {
      case .open: 0
      case .accepted: 1
      case .paymentSent: 2
      case .disputed: 3
      default: 4
      }
    return titles.enumerated().map { index, title in
      .init(title, index < current || current == 4 ? .done : index == current ? .current : .upcoming)
    }
  }

  @ViewBuilder private func actions(_ escrow: Escrow) -> some View {
    let simple = escrow.actions.filter { $0 != .dispute && $0 != .rule }
    if !simple.isEmpty {
      Panel(t("Available actions")) {
        ForEach(simple, id: \.self) { action in
          Button(ActionWording.escrow(action)) { start(.updateEscrow(escrow, action)) }
            .buttonStyle(SecondaryButtonStyle(action == .cancel ? .danger : .plain, fills: true))
            .disabled(model.availability(of: .updateEscrow) != .available)
        }
      }
    }
    if escrow.actions.contains(.dispute) {
      Panel(t("Go to court"), detail: t("The funds are frozen until a court member decides. Add anything that shows what happened.")) {
        evidencePicker
        Button(t("Go to court")) { start(.openDispute(escrow, evidence: evidence)) }
          .buttonStyle(SecondaryButtonStyle(.danger, fills: true))
          .disabled(model.availability(of: .openDispute) != .available)
      }
    }
    if escrow.actions.contains(.rule) { ruling(escrow) }
  }

  private func ruling(_ escrow: Escrow) -> some View {
    let buyer = TokenAmount(typed: buyerShare)
    // A ruling divides exactly the locked amount.
    let seller = buyer.flatMap { escrow.amount.subtracting($0) }
    return Panel(t("Decide this case")) {
      HStack(spacing: 8) {
        Button(t("All to the buyer")) { buyerShare = escrow.amount.literal }
        Button(t("All to the seller")) { buyerShare = "0" }
      }
      .buttonStyle(SecondaryButtonStyle())
      Field(
        t("Buyer receives"),
        error: !buyerShare.isEmpty && seller == nil ? t("Enter an amount from zero to the full total.") : nil
      ) {
        TextField("", text: $buyerShare).textFieldStyle(.plain).monospacedDigit()
          #if os(iOS)
            .keyboardType(.decimalPad)
          #endif
      }
      FactList([Fact(t("Seller receives"), seller.map(Wording.amount) ?? "—")])
      evidencePicker
      Button(t("Review")) {
        guard let buyer, let seller else { return }
        start(.ruleDispute(escrow, .init(buyerAmount: buyer, sellerAmount: seller), evidence: evidence))
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(seller == nil || model.availability(of: .ruleDispute) != .available)
    }
  }

  @ViewBuilder private var evidencePicker: some View {
    Button(t("Add files")) { isChoosing = true }.buttonStyle(SecondaryButtonStyle())
    Text(t("Files stay on this device. Only a fingerprint of each file goes on the ledger, so keep the originals."))
      .type(WalletType.body.with(size: 13), WalletColor.textMuted)
      .fixedSize(horizontal: false, vertical: true)
    ForEach(evidence, id: \.self) { FactList([Fact(t("Evidence files"), $0, isCode: true)]) }
  }

  private func add(_ urls: [URL]) {
    for url in urls where url.startAccessingSecurityScopedResource() {
      defer { url.stopAccessingSecurityScopedResource() }
      if let data = try? Data(contentsOf: url), let hash = try? model.service.fingerprint(data),
        !evidence.contains(hash)
      {
        evidence.append(hash)
      }
    }
  }

  private func start(_ action: WalletAction) {
    guard let context = model.context else { return }
    Task { await model.action.start(action, context) }
  }
}
