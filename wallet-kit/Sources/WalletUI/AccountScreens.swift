import SwiftUI
import WalletCore
import WalletDesign

struct AccountScreen: View {
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router

  var body: some View {
    if model.wallets.isEmpty {
      SetupScreen()
    } else {
      Screen(.account) {
        VStack(spacing: 0) {
          ForEach(model.wallets) { wallet in
            if wallet != model.wallets.first { Hairline() }
            row(wallet)
          }
        }
        .panelBackground()
      } trailing: {
        Button(t("Add another wallet")) { router.push(.setup) }.buttonStyle(SecondaryButtonStyle())
      }
    }
  }

  private func row(_ wallet: SavedWallet) -> some View {
    let isActive = wallet == model.activeWallet
    return ViewThatFits(in: .horizontal) {
      HStack(spacing: 12) {
        AccountLabel(accountID: model.accountID(of: wallet) ?? "", name: wallet.name)
        Spacer(minLength: 8)
        state(wallet, isActive)
      }
      VStack(alignment: .leading, spacing: 10) {
        AccountLabel(accountID: model.accountID(of: wallet) ?? "", name: wallet.name)
        state(wallet, isActive)
      }
      .frame(maxWidth: .infinity, alignment: .leading)
    }
    .padding(16)
  }

  @ViewBuilder private func state(_ wallet: SavedWallet, _ isActive: Bool) -> some View {
    if isActive {
      Pill(t("Active"), tone: .success)
    } else {
      Button(t("Switch to this account")) { model.activate(wallet) }
        .buttonStyle(SecondaryButtonStyle())
    }
  }
}

public struct SettingsScreen: View {
  @Environment(WalletModel.self) private var model
  @State private var server = ""
  @State private var serverIsWrong = false

  public init() {}

  public var body: some View {
    Screen(.settings, refresh: model.checkNetwork) {
      network
      display
      advanced
    }
    .onAppear { server = model.connection.server.absoluteString }
    .onChange(of: model.connection) { server = model.connection.server.absoluteString }
  }

  private var network: some View {
    let status = Wording.network(model.report)
    return Panel(t("Network")) {
      HStack {
        Text(model.connection.network.name).type(WalletType.strong, WalletColor.textStrong)
        Spacer(minLength: 8)
        Pill(status.text, tone: status.tone)
      }
      if let report = model.report, report.access != .readWrite {
        Notice(Wording.blocked(report.status), tone: .warning) {
          if model.identityAwaitingApproval != nil {
            Text(t("If you know that this network was restarted, you can accept its new identity."))
              .type(WalletType.body.with(size: 14), WalletColor.text)
              .fixedSize(horizontal: false, vertical: true)
            Button(t("Accept the new network identity")) { model.approveIdentity() }
              .buttonStyle(SecondaryButtonStyle(.danger))
          }
        }
      }
      Segments(
        WalletNetwork.allCases.map { ($0, $0.name) },
        selection: Binding(
          get: { model.connection.network },
          set: { model.connect(to: WalletConnection(network: $0)) }
        )
      )
      Button { Task { await model.checkNetwork() } } label: {
        ButtonLabel(t("Check again"), isBusy: model.isCheckingNetwork)
      }
      .buttonStyle(SecondaryButtonStyle())
      .disabled(model.isCheckingNetwork)
    }
    .frame(maxWidth: 640)
  }

  private var display: some View {
    Panel(t("Appearance")) {
      Segments(
        [(Appearance.system, t("System")), (.light, t("Light")), (.dark, t("Dark"))],
        selection: Binding(get: { model.preferences.appearance }, set: { model.choose($0) })
      )
      Field(t("Language")) {
        Menu {
          ForEach(WalletLanguage.all) { language in
            Button(language.name) { model.choose(language) }
          }
        } label: {
          HStack(spacing: 10) {
            IconView(.language, size: 18).foregroundStyle(WalletColor.textMuted)
            Text(model.language.name)
            Spacer()
            IconView(.chevron, size: 16).rotationEffect(.degrees(90))
              .foregroundStyle(WalletColor.textMuted)
          }
          .contentShape(Rectangle())
        }
        .menuStyle(.button)
        .buttonStyle(.plain)
        .menuIndicator(.hidden)
      }
    }
    .frame(maxWidth: 640)
  }

  private var advanced: some View {
    Panel {
      MoreDetails(t("Advanced")) {
        VStack(alignment: .leading, spacing: 16) {
          Field(
            t("Server address"),
            help: t("Choose the server used to connect your wallet to the network."),
            error: serverIsWrong ? t("Enter a valid Torii endpoint URL.") : nil
          ) {
            TextField("", text: $server)
              .textFieldStyle(.plain)
              .autocorrectionDisabled()
              #if os(iOS)
                .textInputAutocapitalization(.never)
                .keyboardType(.URL)
              #endif
              .onSubmit(save)
          }
          HStack(spacing: 10) {
            Button(t("Check & Save"), action: save).buttonStyle(SecondaryButtonStyle())
            Button(t("Reset to default")) {
              serverIsWrong = false
              model.connect(to: WalletConnection(network: model.connection.network))
            }
            .buttonStyle(SecondaryButtonStyle(.quiet))
            .disabled(model.connection.isOfficial)
          }
          FactList(facts)
        }
      }
    }
    .frame(maxWidth: 640)
  }

  private var facts: [Fact] {
    let network = model.connection.network
    let access =
      switch model.report?.access {
      case .readWrite: t("Read and write")
      case .readOnly: t("Read only")
      case .offline: t("Offline")
      case nil: t("Not checked")
      }
    return [
      Fact(t("Chain ID"), network.chainID, isCode: true),
      Fact(t("Network ID"), model.report?.observed?.networkID ?? t("Not checked"), isCode: true),
      Fact(t("Network prefix"), String(network.prefix)),
      Fact(t("Access mode"), access),
    ]
  }

  private func save() {
    guard let url = WalletConnection.server(from: server) else {
      serverIsWrong = true
      return
    }
    serverIsWrong = false
    model.connect(to: WalletConnection(network: model.connection.network, server: url))
  }
}
