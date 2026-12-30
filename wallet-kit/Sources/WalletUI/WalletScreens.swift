import SwiftUI
import WalletCore
import WalletDesign

struct WalletScreen: View {
  @Environment(WalletModel.self) private var model
  @Environment(\.isCompact) private var isCompact

  var body: some View {
    Screen(.wallet) {
      WalletContent()
    } trailing: {
      if isCompact { WalletChip() } else { RefreshButton() }
    }
  }
}

/// Which wallet is open. The sidebar says so where there is one.
private struct WalletChip: View {
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router

  var body: some View {
    if let wallet = model.activeWallet, let accountID = model.accountID(of: wallet) {
      Button { router.open(.account) } label: {
        HStack(spacing: 8) {
          KamonCrest(id: accountID, size: .small)
          Text(wallet.name).lineLimit(1)
        }
      }
      .buttonStyle(SecondaryButtonStyle())
      .accessibilityLabel(t(WalletFeature.account.titleKey) + ": " + wallet.name)
    }
  }
}

private struct WalletContent: View {
  private static let activityWidth: CGFloat = 330
  private static let narrowStage: CGFloat = 580

  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router
  @Environment(\.contentWidth) private var width

  /// The activity moves below when the dawn beside it would become narrow.
  private var hasTwoColumns: Bool { width >= Self.narrowStage + 18 + Self.activityWidth }
  private var isNarrow: Bool { !hasTwoColumns && width < Self.narrowStage }

  var body: some View {
    if hasTwoColumns {
      HStack(alignment: .top, spacing: 18) {
        VStack(alignment: .leading, spacing: 18) { main }.frame(maxWidth: .infinity)
        activity.frame(width: Self.activityWidth)
      }
    } else {
      VStack(alignment: .leading, spacing: 18) { main }
      activity
    }
  }

  @ViewBuilder private var main: some View {
    stage
    nextStep
    assets
    if let accountID = model.context?.accountID {
      Panel {
        MoreDetails(t("Wallet details")) {
          FactList([
            Fact(t("Account ID"), accountID, isCode: true),
            Fact(t("Network"), model.connection.network.name),
          ])
          CopyButton(t("Copy address"), accountID)
        }
      }
    }
  }

  // MARK: Stage

  private var stage: some View {
    DawnStage {
      VStack(alignment: .leading, spacing: 0) {
        Text(t("Available balance")).type(WalletType.strong.with(size: 14), WalletColor.textMuted)
        BalanceText(amount: balance).padding(.top, 4)
        HStack(spacing: 8) {
          KamonCrest(id: AssetID.xor, size: .small)
          Text(verbatim: "XOR").type(WalletType.strong, WalletColor.textStrong)
        }
        .padding(.top, 2)
        if isNarrow {
          // The buttons rest on the waves, so the sun shows clear above them.
          Spacer(minLength: 96)
          HStack(spacing: 12) { actions(fills: true) }
        } else {
          HStack(spacing: 12) { actions(fills: false) }.padding(.top, 22)
          Spacer(minLength: 72)
        }
      }
      .padding(isNarrow ? 20 : 28)
    }
    .frame(minHeight: isNarrow ? 330 : 300)
  }

  /// A loaded wallet without XOR holds zero; an unread one holds nobody knows what.
  private var balance: TokenAmount? {
    model.balance(of: AssetID.xor) ?? (model.holdings.value == nil ? nil : .zero)
  }

  @ViewBuilder private func actions(fills: Bool) -> some View {
    Button { router.open(.send) } label: { ButtonLabel(t("Send"), icon: .send) }
      .buttonStyle(PrimaryButtonStyle(onStage: true, fills: fills))
      .disabled(model.holdings.value?.isEmpty != false)
    Button { router.open(.receive) } label: { ButtonLabel(t("Receive"), icon: .receive) }
      .buttonStyle(SecondaryButtonStyle(onStage: true, fills: fills))
  }

  // MARK: Next step

  @ViewBuilder private var nextStep: some View {
    switch model.nextStep {
    case .checkPayment:
      step(
        t("One action is waiting for confirmation"),
        t("Payment status is still being confirmed. Checking again will not send another payment."),
        button: t("Check again")
      ) { Task { await model.checkPending() } }
    case .receiveFunds:
      step(
        t("Receive your first funds"),
        t("Share this address with the sender. Make sure they use the same network."),
        button: t("Receive funds")
      ) { router.open(.receive) }
    case nil: EmptyView()
    }
  }

  private func step(
    _ title: String, _ detail: String, button: String, action: @escaping () -> Void
  ) -> some View {
    Panel {
      VStack(alignment: .leading, spacing: 6) {
        Text(t("Your next step")).type(WalletType.label, WalletColor.accentStrong)
        Text(title).type(WalletType.heading, WalletColor.textStrong)
        Text(detail).type(WalletType.body.with(size: 14), WalletColor.textMuted)
      }
      .fixedSize(horizontal: false, vertical: true)
      Button(button, action: action).buttonStyle(SecondaryButtonStyle())
    }
  }

  // MARK: Assets

  private var assets: some View {
    ResourceContent(model.holdings, retry: model.refresh) { holdings in
      if !holdings.isEmpty {
        VStack(alignment: .leading, spacing: 10) {
          SectionTitle(t("Assets"))
          VStack(spacing: 0) {
            ForEach(holdings) { holding in
              if holding != holdings.first { Hairline() }
              AssetRow(holding: holding).padding(.horizontal, 16).padding(.vertical, 6)
            }
          }
          .panelBackground()
        }
      }
    }
  }

  private var activity: some View {
    VStack(alignment: .leading, spacing: 10) {
      HStack {
        SectionTitle(t("Recent activity"))
        Spacer()
        Button(t("View all activity")) { router.open(.activity) }
          .buttonStyle(SecondaryButtonStyle(.quiet))
      }
      ResourceContent(model.activity, retry: model.refresh) { page in
        ActivityList(items: Array(page.items.prefix(5)))
      }
    }
  }
}

struct RefreshButton: View {
  @Environment(WalletModel.self) private var model

  var body: some View {
    Button { Task { await model.refresh() } } label: {
      ButtonLabel(t("Refresh"), isBusy: model.holdings.isLoading)
    }
    .buttonStyle(SecondaryButtonStyle())
    .disabled(model.holdings.isLoading)
  }
}

private struct AssetRow: View {
  let holding: Holding
  @Environment(Router.self) private var router

  var body: some View {
    HStack(spacing: 12) {
      KamonCrest(id: holding.assetID)
      VStack(alignment: .leading, spacing: 2) {
        Text(holding.assetID == AssetID.xor ? "XOR" : holding.assetID)
          .type(WalletType.strong, WalletColor.textStrong)
        if let dataspace = holding.dataspace {
          Text(t("Dataspace {id}", ["id": dataspace]))
            .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        } else if holding.assetID == AssetID.xor {
          Text(holding.assetID).type(WalletType.body.with(size: 13), WalletColor.textMuted)
        }
      }
      .lineLimit(1)
      .truncationMode(.middle)
      Spacer(minLength: 8)
      Text(Wording.amount(holding.quantity))
        .type(WalletType.strong, WalletColor.textStrong)
        .monospacedDigit()
        .lineLimit(1)
        .minimumScaleFactor(0.7)
      if holding.dataspace == nil {
        Button(t("Send")) { router.send(holding.assetID) }
          .buttonStyle(SecondaryButtonStyle(.quiet))
          .disabled(holding.quantity.isZero)
      }
    }
    .frame(minHeight: 56)
    .contextMenu {
      Button(t("Copy asset ID")) { Pasteboard.copy(holding.assetID) }
    }
  }
}

// MARK: Activity

struct ActivityList: View {
  let items: [ActivityItem]
  @Environment(Router.self) private var router

  var body: some View {
    if items.isEmpty {
      EmptyMessage(.receive, t("No activity yet. Your transfers will appear here."))
        .panelBackground()
    } else {
      VStack(spacing: 0) {
        ForEach(items) { item in
          if item != items.first { Hairline() }
          Button { router.push(.activity(item)) } label: { ActivityRow(item: item) }
            .buttonStyle(.plain)
        }
      }
      .panelBackground()
    }
  }
}

struct ActivityRow: View {
  let item: ActivityItem

  var body: some View {
    HStack(spacing: 12) {
      KamonCrest(id: item.counterparty ?? item.id)
        .overlay(alignment: .bottomTrailing) { DirectionBadge(direction: item.direction) }
      VStack(alignment: .leading, spacing: 3) {
        Text(Wording.direction(item)).type(WalletType.strong, WalletColor.textStrong)
        if let counterparty = item.counterparty {
          Text(AssetID.compact(counterparty))
            .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        }
      }
      .lineLimit(1)
      Spacer(minLength: 8)
      VStack(alignment: .trailing, spacing: 3) {
        amount
        if item.status == .confirmed {
          if let date = item.date {
            Text(Wording.relative(date)).type(WalletType.body.with(size: 13), WalletColor.textMuted)
          }
        } else {
          let status = Wording.status(item.status)
          Text(status.text).type(WalletType.label.with(size: 13), status.tone.color)
        }
      }
      .lineLimit(1)
    }
    .padding(.horizontal, 16)
    .padding(.vertical, 11)
    .contentShape(Rectangle())
    .accessibilityElement(children: .combine)
  }

  @ViewBuilder private var amount: some View {
    if let amount = item.amount {
      let isIncome = item.direction == .incoming && item.status != .rejected
      let sign = item.status == .rejected || item.direction == .own ? "" : isIncome ? "+" : "−"
      let ticker = item.assetID.map { " \(AssetID.ticker($0))" } ?? ""
      Text(sign + Wording.amount(amount) + ticker)
        .type(WalletType.strong, isIncome ? WalletColor.success : WalletColor.textStrong)
        .monospacedDigit()
        .minimumScaleFactor(0.75)
    }
  }
}

private struct DirectionBadge: View {
  let direction: ActivityItem.Direction

  var body: some View {
    IconView(direction == .outgoing ? .send : .receive, size: 12)
      .foregroundStyle(direction == .incoming ? WalletColor.success : WalletColor.text)
      .frame(width: 20, height: 20)
      .background(WalletColor.surfaceRaised, in: Circle())
      .overlay { Circle().strokeBorder(WalletColor.border) }
      .offset(x: 5, y: 4)
  }
}

struct ActivityScreen: View {
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.activity) {
      ResourceContent(model.activity, retry: model.refresh) { page in
        ActivityList(items: page.items)
        if page.next != nil {
          Button { Task { await model.loadMoreActivity() } } label: {
            ButtonLabel(t("Load more"), isBusy: model.isLoadingMore)
          }
          .buttonStyle(SecondaryButtonStyle(fills: true))
          .disabled(model.isLoadingMore)
        }
      }
    }
  }
}

struct ActivityDetailScreen: View {
  let item: ActivityItem

  var body: some View {
    Screen(Wording.direction(item)) {
      Panel {
        HStack {
          BalanceText(amount: item.amount, style: WalletType.display.with(size: 36))
          Spacer(minLength: 12)
          Pill(Wording.status(item.status).text, tone: Wording.status(item.status).tone)
        }
        if let assetID = item.assetID {
          HStack(spacing: 8) {
            KamonCrest(id: assetID, size: .small)
            Text(AssetID.label(assetID)).type(WalletType.strong, WalletColor.textStrong)
          }
        }
      }
      if let counterparty = item.counterparty {
        Panel(item.direction == .incoming ? t("From") : t("Recipient")) {
          HStack(alignment: .top, spacing: 12) {
            KamonCrest(id: counterparty)
            Text(counterparty)
              .font(.system(.callout, design: .monospaced))
              .foregroundStyle(WalletColor.textStrong)
              .textSelection(.enabled)
          }
          CopyButton(t("Copy address"), counterparty)
        }
      }
      Panel { FactList(facts) }
      if let hash = item.transactionHash {
        CopyButton(t("Copy transaction ID"), hash)
      }
    }
  }

  private var facts: [Fact] {
    var facts: [Fact] = []
    if let date = item.date { facts.append(Fact(t("Time"), Wording.date(date))) }
    if let height = item.blockHeight { facts.append(Fact(t("Block height"), Wording.number(height))) }
    if let hash = item.transactionHash {
      facts.append(Fact(t("Transaction ID"), hash, isCode: true))
    }
    return facts
  }
}
