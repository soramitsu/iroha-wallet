import SwiftUI
import WalletCore
import WalletDesign

struct StatsScreen: View {
  @State private var network = Resource<NetworkOverview>()
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.stats, refresh: load) {
      ResourceContent(network, retry: load) { value in
        ExplorerFigures(network: value, retry: load) { counts in
          Columns {
            Panel(t("Activity totals")) {
              FactList([
                Fact(t("Accepted tx"), Wording.number(counts.accepted)),
                Fact(t("Rejected tx"), Wording.number(counts.rejected)),
                Fact(t("Accounts"), Wording.number(counts.accounts)),
                Fact(t("Domains"), Wording.number(counts.domains)),
              ])
            }
          } trailing: {
            Panel(verbatim: "XOR") {
              FactList([
                Fact(t("Observed supply"), value.xorSupply.map(Wording.amount) ?? t("Unavailable")),
                Fact(t("Holders"), value.xorHolders.map(Wording.number) ?? t("Unavailable")),
              ])
            }
          }
        }
        if !value.lanes.isEmpty {
          Panel(t("Lanes")) {
            FactList(value.lanes.map { Fact($0.name, $0.isPublic ? t("Public") : t("Restricted")) })
          }
        }
      }
    }
    .task(id: model.context) { await load() }
  }

  private func load() async {
    guard let context = model.context else { return }
    await network.load { [service = model.service] in try await service.network(context) }
  }
}

extension Panel {
  fileprivate init(verbatim title: String, @ViewBuilder content: () -> Content) {
    self.init(title, detail: nil, content: content)
  }
}

/// The explorer's own figures, or why this account does not see them.
private struct ExplorerFigures<More: View>: View {
  let network: NetworkOverview
  let retry: () async -> Void
  @ViewBuilder let more: (NetworkOverview.Counts) -> More

  var body: some View {
    if let refusal = network.refusal { ReadProblem(refusal, retry: retry) }
    if let counts = network.counts {
      FigureGrid([
        Fact(t("Block height"), network.height.map(Wording.number) ?? "—"),
        Fact(t("Finalized height"), network.finalizedHeight.map(Wording.number) ?? "—"),
        Fact(t("Avg Block Time"), network.blockTime.map { String(format: "%.1f s", $0) } ?? "—"),
        Fact(t("Peers"), Wording.number(counts.peers)),
      ])
      more(counts)
    }
  }
}

struct ExploreScreen: View {
  @State private var network = Resource<NetworkOverview>()
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router
  @Environment(\.openURL) private var openURL

  var body: some View {
    Screen(.explore, refresh: load) {
      identity
      ResourceContent(network, retry: load) { value in
        ExplorerFigures(network: value, retry: load) { counts in
          Panel(t("Network & asset insights")) {
            FactList([
              Fact(t("Accounts"), Wording.number(counts.accounts)),
              Fact(t("Assets"), Wording.number(counts.assets)),
              Fact(t("Domains"), Wording.number(counts.domains)),
            ])
          }
        }
      }
      if let context = model.context {
        Panel(t("Explorer account QR")) {
          HStack(alignment: .center, spacing: 18) {
            QRCodeView(text: context.accountID).frame(width: 132)
            VStack(alignment: .leading, spacing: 10) {
              AccountLabel(accountID: context.accountID, name: context.wallet.name)
              CopyButton(t("Copy address"), context.accountID)
            }
          }
        }
      }
    } trailing: {
      if !model.service.isSample {
        Button(t("Open explorer")) { openURL(model.connection.network.explorer) }
          .buttonStyle(SecondaryButtonStyle())
      }
    }
    .task(id: model.context) { await load() }
  }

  /// Which network this is, by the identity that its first block gives it.
  private var identity: some View {
    let status = Wording.network(model.report)
    let network = model.connection.network
    return Panel(t("Network")) {
      HStack {
        Text(network.name).type(WalletType.strong, WalletColor.textStrong)
        Spacer(minLength: 8)
        Pill(status.text, tone: status.tone)
      }
      FactList([
        Fact(t("Network prefix"), String(network.prefix)),
        Fact(t("Server address"), model.connection.server.absoluteString, isCode: true),
        Fact(t("Network ID"), model.report?.observed?.networkID ?? t("Not checked"), isCode: true),
        Fact(t("Last checked"), model.report.map { Wording.date($0.checkedAt) } ?? t("Not checked")),
      ])
      Button { Task { await model.checkNetwork() } } label: {
        ButtonLabel(t("Check again"), isBusy: model.isCheckingNetwork)
      }
      .buttonStyle(SecondaryButtonStyle())
      .disabled(model.isCheckingNetwork)
    }
  }

  private func load() async {
    guard let context = model.context else { return }
    await network.load { [service = model.service] in try await service.network(context) }
  }
}

struct SoraCloudScreen: View {
  @State private var query = LeaseQuery()
  @State private var found = Resource<LeasePool?>()
  @State private var asked: LeaseQuery?
  @State private var serviceName = ""
  @State private var apartmentName = ""
  @State private var baseFee = "1"
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.soracloud) {
      SectionTitle(
        t("Hugging Face shared leases"),
        detail: t("Join one immutable model source and inspect its authoritative lease state on Torii.")
      )
      AvailabilityNotice(.joinLease)
      Columns {
        Panel(t("Lease coordinates")) {
          Field(t("Hugging Face repository")) {
            TextField(text: $query.repository, prompt: Text(verbatim: "owner/model")) { Text(t("Repository")) }
              .textFieldStyle(.plain).autocorrectionDisabled()
          }
          Field(t("Pinned revision"), help: t("40-character lowercase commit OID")) {
            TextField("", text: $query.revision).textFieldStyle(.plain).autocorrectionDisabled()
          }
          Field(t("Storage class"), isBoxed: false) {
            Segments(
              [(LeaseQuery.Storage.hot, t("Hot")), (.warm, t("Warm")), (.cold, t("Cold"))],
              selection: $query.storage
            )
          }
          Field(t("Lease term (hours)")) {
            TextField("", value: $query.hours, format: .number).textFieldStyle(.plain)
          }
          Button(t("Inspect status")) { Task { await load() } }
            .buttonStyle(PrimaryButtonStyle(fills: true))
            .disabled(!query.isComplete)
        }
      } trailing: {
        if asked == nil {
          EmptyMessage(.cloud, t("Enter an immutable source, then inspect its lease status.")).panelBackground()
        } else {
          ResourceContent(found, retry: load) { pool in
            VStack(spacing: 18) {
              if let pool {
                card(pool)
              } else {
                EmptyMessage(.cloud, t("No lease pool yet")).panelBackground()
              }
              if pool?.isMember != true { joining(pool) }
            }
          }
        }
      }
    }
    .onChange(of: query) {
      asked = nil
      found.reset()
    }
  }

  private func load() async {
    guard let context = model.context else { return }
    asked = query
    await found.load { [service = model.service, query] in try await service.lease(query, context) }
  }

  private func card(_ pool: LeasePool) -> some View {
    let status: (String, Tone) =
      switch pool.status {
      case .active: (t("Active"), .success)
      case .draining: (t("Draining"), .warning)
      case .expired: (t("Expired"), .neutral)
      case .retired: (t("Retired"), .neutral)
      }
    return Panel(t("Pool")) {
      Pill(status.0, tone: status.1)
      FactList([
        Fact(t("Active members"), Wording.number(pool.members)),
        Fact(t("Base fee"), Wording.amount(pool.baseFee)),
        Fact(t("Expires at"), Wording.date(pool.endsAt)),
      ])
      if pool.isMember {
        Pill(t("Member active"), tone: .success)
        Text(t("Leaving and renewing are not available in this app yet."))
          .type(WalletType.body.with(size: 13), WalletColor.textMuted)
          .fixedSize(horizontal: false, vertical: true)
      }
    }
  }

  /// The first member of a pool names its fee. Everyone after that pays the same.
  private func joining(_ pool: LeasePool?) -> some View {
    Panel(t("Join shared lease")) {
      Field(t("Service name")) {
        TextField(text: $serviceName, prompt: Text(verbatim: "model_service")) { Text(t("Service name")) }
          .textFieldStyle(.plain).autocorrectionDisabled()
      }
      Field(t("Apartment name (optional)")) {
        TextField(text: $apartmentName, prompt: Text(verbatim: "agent_apartment")) {
          Text(t("Apartment name (optional)"))
        }
        .textFieldStyle(.plain).autocorrectionDisabled()
      }
      if let pool {
        FactList([Fact(t("Base fee"), Wording.amount(pool.baseFee))])
      } else {
        Field("\(t("Base fee")) (XOR)") {
          TextField("", text: $baseFee).textFieldStyle(.plain).monospacedDigit()
            #if os(iOS)
              .keyboardType(.decimalPad)
            #endif
        }
      }
      let action = action(pool)
      Button(t("Join shared lease")) {
        guard let context = model.context, let action else { return }
        Task { await model.action.start(action, context) }
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(action == nil || model.availability(of: .joinLease) != .available)
    }
  }

  private func action(_ pool: LeasePool?) -> WalletAction? {
    guard var query = asked, pool?.status ?? .active == .active,
      let fee = pool?.baseFee ?? TokenAmount(baseFee).map({ AssetAmount(AssetID.xor, $0) }),
      !fee.amount.isZero
    else { return nil }
    query.serviceName = serviceName
    query.apartmentName = apartmentName
    return query.hasNames ? .joinLease(query, baseFee: fee) : nil
  }
}

struct VPNScreen: View {
  @State private var vpn = Resource<VPNOverview>()
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.vpn, refresh: load) {
      ResourceContent(vpn, retry: load) { value in
        Columns {
          Panel(t("Connection details")) {
            Pill(value.isAvailable ? t("Available") : t("Unavailable"), tone: value.isAvailable ? .success : .neutral)
            Notice(t("Sora VPN connects only from the Linux wallet for now. Here you can check it and see your receipts."))
            FactList([
              Fact(t("Relay endpoint"), value.relay.isEmpty ? "—" : value.relay),
              Fact(t("Exit class"), Wording.list(value.exitClasses.map(exitClass))),
              Fact(t("Session duration"), Wording.period(value.lease)),
              Fact(
                t("DNS servers"),
                value.dnsServers.isEmpty ? t("No DNS servers configured.") : Wording.list(value.dnsServers)
              ),
            ])
          }
        } trailing: {
          Panel(t("Recent VPN receipts")) {
            if let missing = noReceipts(value.receipts) {
              Text(missing).type(WalletType.body.with(size: 14), WalletColor.textMuted)
            }
            ForEach(value.receipts ?? []) { receipt in
              FactList([
                Fact(t("Connected at"), Wording.date(receipt.connectedAt)),
                Fact(t("Duration"), Wording.period(receipt.duration)),
                Fact(t("Traffic in"), receipt.bytesIn.formatted(.byteCount(style: .binary))),
                Fact(t("Traffic out"), receipt.bytesOut.formatted(.byteCount(style: .binary))),
              ])
            }
          }
        }
      }
    }
    .task(id: model.context) { await load() }
  }

  private func noReceipts(_ receipts: [VPNOverview.Receipt]?) -> String? {
    guard let receipts else { return t("Your receipts could not be read.") }
    return receipts.isEmpty ? t("No VPN receipts yet.") : nil
  }

  private func exitClass(_ name: String) -> String {
    switch name {
    case "standard": t("Standard")
    case "low-latency": t("Low latency")
    case "high-security": t("High security")
    default: name
    }
  }

  private func load() async {
    guard let context = model.context else { return }
    await vpn.load { [service = model.service] in try await service.vpn(context) }
  }
}

struct BridgeScreen: View {
  @State private var bridge = Resource<BridgeOverview>()
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.sccp, refresh: load) {
      Notice(t("This is what the server reports. It is not proof that a bridge transfer happened, and nothing can be sent from here."))
      ResourceContent(bridge, retry: load) { value in
        Columns {
          Panel(t("Routes")) {
            if value.routes.isEmpty {
              Text(t("This network publishes no bridge routes.")).type(WalletType.body, WalletColor.textMuted)
            }
            FactList(value.routes.map { Fact("\($0.source) → \($0.destination)", $0.id) })
          }
        } trailing: {
          Panel(t("Recent SCCP messages from Torii")) {
            if value.messages.isEmpty {
              Text(t("No recent SCCP messages found.")).type(WalletType.body, WalletColor.textMuted)
            }
            FactList(value.messages.map {
              Fact("\(t("Block height")) \(Wording.number($0.height))", AssetID.compact($0.id))
            })
          }
        }
      }
    }
    .task(id: model.context) { await load() }
  }

  private func load() async {
    guard let context = model.context else { return }
    await bridge.load { [service = model.service] in try await service.bridge(context) }
  }
}
