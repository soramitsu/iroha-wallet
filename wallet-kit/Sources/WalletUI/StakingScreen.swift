import SwiftUI
import WalletCore
import WalletDesign

struct StakingScreen: View {
  @State private var staking = Resource<StakingOverview>()
  @State private var amount = ""
  @State private var chosen: String?
  @State private var isChoosing = false
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.staking, refresh: load) {
      AvailabilityNotice(.stake)
      ResourceContent(staking, retry: load) { overview in
        if overview.validators.isEmpty {
          EmptyMessage(.staking, t("No validators found for this lane.")).panelBackground()
        } else {
          Columns {
            bond(overview)
          } trailing: {
            position(overview)
          }
        }
      }
    }
    .task(id: model.context) { await load() }
    .reloadsAfterAction(load)
  }

  private func load() async {
    guard let context = model.context else { return }
    await staking.load { [service = model.service] in try await service.staking(context) }
  }

  private func validator(_ overview: StakingOverview) -> Validator? {
    overview.validators.first { $0.id == chosen }
      ?? overview.validators.first(where: accepts) ?? overview.validators.first
  }

  private func accepts(_ validator: Validator) -> Bool {
    model.context.map { validator.accepts(stakeOf: $0.accountID) } ?? false
  }

  // MARK: Bond

  @ViewBuilder private func bond(_ overview: StakingOverview) -> some View {
    let selected = validator(overview)
    let parsed = TokenAmount(typed: amount)
    let available = model.balance(of: AssetID.xor)
    let problem = AmountProblem.of(amount, assetID: AssetID.xor, balance: available)
    Panel {
      Field(t("Amount (XOR)"), error: problem.map(Wording.problem)) {
        TextField(text: $amount, prompt: Text(verbatim: "0")) { Text(t("Amount (XOR)")) }
          .textFieldStyle(.plain)
          .type(WalletType.heading.with(size: 24), WalletColor.textStrong)
          .monospacedDigit()
          #if os(iOS)
            .keyboardType(.decimalPad)
          #endif
      }
      FactList([Fact(t("Available to stake"), available.map(Wording.amount) ?? "—")])
      Hairline()
      HStack(spacing: 12) {
        if let selected { AccountLabel(accountID: selected.id, name: t("Validator")) }
        Spacer(minLength: 8)
        Button(isChoosing ? t("Done") : t("Change")) { isChoosing.toggle() }
          .buttonStyle(SecondaryButtonStyle())
      }
      if isChoosing {
        VStack(spacing: 0) {
          ForEach(overview.validators) { item in
            if item != overview.validators.first { Hairline() }
            ValidatorRow(validator: item, isSelected: item == selected) {
              chosen = item.id
              isChoosing = false
            }
          }
        }
      }
      if let selected {
        FactList([
          Fact(t("Commission"), commission(selected)),
          Fact(t("Total stake"), Wording.amount(selected.totalStake)),
        ])
        if !accepts(selected) { Notice(t("Not accepting stake"), tone: .warning) }
      }
      Button(t("Stake XOR")) {
        guard let selected, let parsed, let context = model.context else { return }
        Task {
          await model.action.start(
            .stake(validator: selected, lane: overview.lane, amount: parsed), context
          )
        }
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(
        parsed == nil || problem != nil || selected.map(accepts) != true
          || model.availability(of: .stake) != .available
      )
    }
  }

  private func commission(_ validator: Validator) -> String {
    guard let points = validator.commissionBasisPoints else { return "—" }
    return (Double(points) / 10_000).formatted(
      .percent.precision(.fractionLength(0...2)).locale(model.language.locale)
    )
  }

  // MARK: Position

  @ViewBuilder private func position(_ overview: StakingOverview) -> some View {
    Panel(t("Your stake")) {
      VStack(alignment: .leading, spacing: 2) {
        Text(t("Bonded")).type(WalletType.label, WalletColor.textMuted)
        BalanceText(amount: overview.totalBonded, style: WalletType.display.with(size: 34))
      }
      Hairline()
      FactList([Fact(t("Pending Rewards"), Wording.amount(AssetAmount(AssetID.xor, overview.rewards)))])
      Button(t("Claim Rewards")) {
        start(.claimRewards(lane: overview.lane, amount: overview.rewards))
      }
      .buttonStyle(SecondaryButtonStyle(fills: true))
      .disabled(overview.rewards.isZero || model.availability(of: .claimRewards) != .available)
    }
    let unbonds = overview.positions.flatMap { position in
      position.unbonds.map { (position.validatorID, $0) }
    }
    Panel(t("Pending Unbonds")) {
      if unbonds.isEmpty {
        Text(t("No pending unbond requests for the selected validator."))
          .type(WalletType.body.with(size: 14), WalletColor.textMuted)
      }
      ForEach(unbonds, id: \.1.id) { validatorID, unbond in
        let isReady = unbond.releasesAt <= .now
        VStack(alignment: .leading, spacing: 8) {
          FactList([
            Fact(Wording.amount(AssetAmount(AssetID.xor, unbond.amount)), Wording.date(unbond.releasesAt))
          ])
          if isReady {
            Button(t("Finalize Unbond")) {
              start(.finalizeUnbond(validatorID: validatorID, lane: overview.lane, unbond: unbond))
            }
            .buttonStyle(SecondaryButtonStyle(fills: true))
            .disabled(model.availability(of: .finalizeUnbond) != .available)
          }
        }
      }
      Text(t("New unbonding cannot be started here, because the network publishes no rules for it yet."))
        .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        .fixedSize(horizontal: false, vertical: true)
    }
  }

  private func start(_ action: WalletAction) {
    guard let context = model.context else { return }
    Task { await model.action.start(action, context) }
  }
}

private struct ValidatorRow: View {
  let validator: Validator
  let isSelected: Bool
  let select: () -> Void

  var body: some View {
    let status = Wording.validator(validator.status)
    Button(action: select) {
      HStack(spacing: 12) {
        AccountLabel(accountID: validator.id)
        Spacer(minLength: 8)
        Pill(status.text, tone: status.tone)
        Circle()
          .strokeBorder(isSelected ? WalletColor.accent : WalletColor.borderStrong, lineWidth: isSelected ? 6 : 2)
          .frame(width: 20, height: 20)
      }
      .frame(minHeight: 56)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    .accessibilityAddTraits(isSelected ? .isSelected : [])
  }
}

extension View {
  /// Reads the screen's data again once a write has block evidence.
  func reloadsAfterAction(_ reload: @escaping () async -> Void) -> some View {
    modifier(ReloadAfterAction(reload: reload))
  }
}

private struct ReloadAfterAction: ViewModifier {
  let reload: () async -> Void
  @Environment(WalletModel.self) private var model

  func body(content: Content) -> some View {
    content.onChange(of: model.action.phase) { _, phase in
      if case .finished(_, .finalized) = phase { Task { await reload() } }
    }
  }
}
