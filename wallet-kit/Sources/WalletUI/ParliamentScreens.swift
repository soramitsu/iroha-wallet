import SwiftUI
import WalletCore
import WalletDesign

struct ParliamentScreen: View {
  @State private var parliament = Resource<ParliamentOverview>()
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router

  var body: some View {
    Screen(.governance, refresh: load) {
      AvailabilityNotice(.castBallot)
      ResourceContent(parliament, retry: load) { overview in
        Columns {
          votes(overview)
        } trailing: {
          citizenship(overview.citizenship)
          duties(overview)
        }
      }
    }
    .task(id: model.context) { await load() }
    .reloadsAfterAction(load)
  }

  private func load() async {
    guard let context = model.context else { return }
    await parliament.load { [service = model.service] in try await service.parliament(context) }
  }

  // MARK: Votes

  @ViewBuilder private func votes(_ overview: ParliamentOverview) -> some View {
    HStack(alignment: .center) {
      SectionTitle(t("Public votes"))
      Spacer(minLength: 8)
      Button(t("Propose a question")) { router.push(.newReferendum) }
        .buttonStyle(SecondaryButtonStyle())
        .disabled(!overview.citizenship.isCitizen)
    }
    if overview.referenda.isEmpty {
      EmptyMessage(
        .governance, t("Nothing to vote on right now"),
        message: t("New questions appear here as soon as a citizen proposes one.")
      )
      .panelBackground()
    }
    ForEach(overview.referenda) { referendum in
      Button { router.push(.referendum(referendum.id)) } label: {
        Panel {
          HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 5) {
              Text(referendum.title).type(WalletType.heading.with(size: 17), WalletColor.textStrong)
              Text(referendum.question)
                .type(WalletType.body.with(size: 14), WalletColor.textMuted)
                .lineLimit(3)
            }
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            ReferendumPill(referendum: referendum)
          }
          TallyBar(tally: referendum.tally)
          HStack {
            Text(closing(referendum, overview.clock))
            Spacer()
            if let ballot = referendum.ownBallot {
              Text("\(t("Your vote")): \(Wording.choice(ballot.choice).title)")
            }
          }
          .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        }
        .contentShape(Rectangle())
      }
      .buttonStyle(.plain)
      .accessibilityElement(children: .combine)
    }
  }

  // MARK: Citizenship

  private func citizenship(_ citizenship: Citizenship) -> some View {
    Panel(citizenship.isCitizen ? t("Citizen") : t("Not a citizen yet")) {
      if citizenship.isCitizen {
        FactList([Fact(t("Bond held now"), bond(citizenship, citizenship.bonded ?? .zero))])
        if citizenship.canLeave {
          Button(t("Leave and return my bond")) {
            start(.releaseCitizenship(assetID: citizenship.bondAssetID, amount: citizenship.bonded ?? .zero))
          }
          .buttonStyle(SecondaryButtonStyle(fills: true))
          .disabled(model.availability(of: .releaseCitizenship) != .available)
        } else {
          Notice(t("Something still holds your bond. The Parliament page shows what it is."))
        }
      } else {
        Text(t("Citizens vote on public questions, propose their own and can be chosen by lot to serve. You join by locking a refundable bond."))
          .type(WalletType.body.with(size: 14), WalletColor.text)
          .fixedSize(horizontal: false, vertical: true)
        FactList([Fact(t("Required Bond"), bond(citizenship, citizenship.requiredBond))])
        Button(t("Become a citizen")) {
          start(
            .bondCitizenship(
              assetID: citizenship.bondAssetID, amount: citizenship.requiredBond,
              current: citizenship.bonded ?? .zero
            )
          )
        }
        .buttonStyle(PrimaryButtonStyle(fills: true))
        .disabled(model.availability(of: .bondCitizenship) != .available)
      }
    }
  }

  private func bond(_ citizenship: Citizenship, _ amount: TokenAmount) -> String {
    Wording.amount(AssetAmount(citizenship.bondAssetID, amount))
  }

  // MARK: Duties

  private func duties(_ overview: ParliamentOverview) -> some View {
    Panel(t("Seats and invitations for this wallet.")) {
      if overview.duties.isEmpty {
        Text(t("Parliament bodies are filled by lot from all citizens. If you are chosen, your invitation appears here."))
          .type(WalletType.body.with(size: 14), WalletColor.textMuted)
          .fixedSize(horizontal: false, vertical: true)
      }
      ForEach(overview.duties) { duty in
        if duty != overview.duties.first { Hairline() }
        DutyCard(duty: duty, clock: overview.clock, start: start)
      }
    }
  }

  private func start(_ action: WalletAction) {
    guard let context = model.context else { return }
    Task { await model.action.start(action, context) }
  }
}

@MainActor
private func closing(_ referendum: Referendum, _ clock: LedgerClock) -> String {
  switch referendum.status {
  case .proposed: "\(t("Opens soon")) · \(Wording.relative(clock.date(of: referendum.startHeight)))"
  case .open: "\(t("Voting closes")) \(Wording.relative(clock.date(of: referendum.endHeight)))"
  case .closed: t("Citizen voting is closed")
  }
}

private struct DutyCard: View {
  let duty: Duty
  let clock: LedgerClock
  let start: (WalletAction) -> Void
  @State private var resultRoot = ""
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(alignment: .leading, spacing: 10) {
      Text(Wording.body(duty.body)).type(WalletType.strong, WalletColor.textStrong)
      Text(explanation)
        .type(WalletType.body.with(size: 14), WalletColor.text)
        .fixedSize(horizontal: false, vertical: true)
      if let deadline = duty.deadline {
        Text("\(t("Expires")) \(Wording.relative(clock.date(of: deadline)))")
          .type(WalletType.body.with(size: 13), WalletColor.textMuted)
      }
      switch duty.kind {
      case .invitation:
        HStack(spacing: 10) {
          Button(t("Accept seat")) { start(.respondToInvitation(duty, accepts: true)) }
          Button(t("Decline")) { start(.respondToInvitation(duty, accepts: false)) }
        }
        .buttonStyle(SecondaryButtonStyle())
        .disabled(model.availability(of: .respondToInvitation) != .available)
      case .absence:
        Button(t("Record my absence")) { start(.recordAbsence(duty)) }
          .buttonStyle(SecondaryButtonStyle())
          .disabled(model.availability(of: .recordAbsence) != .available)
      case .finding:
        Field(t("Result reference")) {
          TextField("", text: $resultRoot).textFieldStyle(.plain).autocorrectionDisabled()
        }
        Button(t("Endorse finding")) { start(.endorseFinding(duty, resultRoot: resultRoot)) }
          .buttonStyle(SecondaryButtonStyle())
          .disabled(
            resultRoot.wholeMatch(of: /[0-9a-f]{64}/) == nil
              || model.availability(of: .endorseFinding) != .available
          )
      case .secretBallot, .ballotDropout: EmptyView()
      }
    }
  }

  private var explanation: String {
    switch duty.kind {
    case .invitation: t("Serving is voluntary. Your bond stays locked while you serve.")
    case .absence: t("You did not take part. Record your absence to free the seat.")
    case .finding: t("This body finished its finding. Endorse it if you agree.")
    case .secretBallot, .ballotDropout:
      t("This wallet cannot take part in private ballots yet, so you cannot do this here.")
    }
  }
}

private struct ReferendumPill: View {
  let referendum: Referendum

  var body: some View {
    switch (referendum.status, referendum.isApproved) {
    case (.proposed, _): Pill(t("Opens soon"))
    case (.open, _): Pill(t("Open"), tone: .success)
    case (.closed, true?): Pill(t("Approved"), tone: .success)
    case (.closed, false?): Pill(t("Not approved"))
    case (.closed, nil): Pill(t("Closed"))
    }
  }
}

/// Aye against Nay, with the numbers in words for everyone who cannot use the bar.
private struct TallyBar: View {
  let tally: Tally

  var body: some View {
    let share = Wording.share(tally.approve, of: tally.approve + tally.reject)
    VStack(spacing: 7) {
      GeometryReader { proxy in
        HStack(spacing: 2) {
          Rectangle().fill(WalletColor.accent).frame(width: max(0, proxy.size.width * share - 1))
          Rectangle().fill(WalletColor.borderStrong)
        }
      }
      .frame(height: 8)
      .clipShape(Capsule())
      .accessibilityHidden(true)
      HStack {
        Text("\(t("Aye")) \(Wording.amount(tally.approve))")
        Spacer()
        Text("\(t("Nay")) \(Wording.amount(tally.reject))")
      }
      .type(WalletType.strong.with(size: 13), WalletColor.text)
      .monospacedDigit()
    }
  }
}

struct ReferendumScreen: View {
  let id: String
  @State private var parliament = Resource<ParliamentOverview>()
  @State private var choice: BallotChoice?
  @State private var amount = ""
  @State private var blocks = ""
  @Environment(WalletModel.self) private var model

  var body: some View {
    let referendum = parliament.value?.referenda.first { $0.id == id }
    Screen(referendum?.title ?? t("Public votes"), subtitle: t(WalletFeature.governance.titleKey), refresh: load) {
      ResourceContent(parliament, retry: load) { overview in
        if let referendum {
          Columns {
            Panel(t("Question")) {
              Text(referendum.question)
                .type(WalletType.body.with(size: 16), WalletColor.textStrong)
                .fixedSize(horizontal: false, vertical: true)
              TallyBar(tally: referendum.tally)
              FactList([
                Fact(t("Status"), closing(referendum, overview.clock)),
                Fact(t("Ballots"), Wording.number(referendum.tally.ballots)),
                Fact(t("Abstain"), Wording.amount(referendum.tally.abstain)),
              ])
              MoreDetails(t("Technical details")) {
                FactList([
                  Fact(t("Referendum ID"), referendum.id, isCode: true),
                  Fact(t("Referendum start height"), Wording.number(referendum.startHeight)),
                  Fact(t("Referendum end height"), Wording.number(referendum.endHeight)),
                ])
              }
            }
          } trailing: {
            vote(referendum)
          }
        } else {
          Notice(t("Nothing to vote on right now"))
        }
      }
    }
    .task(id: model.context) { await load() }
    .reloadsAfterAction(load)
  }

  private func load() async {
    guard let context = model.context else { return }
    await parliament.load { [service = model.service] in try await service.parliament(context) }
    guard let referendum = parliament.value?.referenda.first(where: { $0.id == id }) else { return }
    if amount.isEmpty { amount = (referendum.ownBallot?.amount ?? referendum.rules?.minimumAmount)?.literal ?? "" }
    if blocks.isEmpty { blocks = String(referendum.ownBallot?.blocks ?? referendum.rules?.minimumBlocks ?? 0) }
  }

  @ViewBuilder private func vote(_ referendum: Referendum) -> some View {
    if let ballot = referendum.ownBallot {
      Panel(t("Your vote")) {
        FactList([
          Fact(t("Decision"), Wording.choice(ballot.choice).title),
          Fact(t("Locked with your vote"), Wording.amount(ballot.amount)),
          Fact(t("Lock duration (blocks)"), Wording.number(ballot.blocks)),
        ])
      }
    }
    if let rules = referendum.rules {
      if let action = rules.action {
        Panel(action == .cast ? t("Cast your vote") : t("Strengthen your vote")) {
          if action == .cast { choices }
          lock(rules)
          submit(referendum, action, rules)
        }
      } else {
        Notice(Wording.refusal(rules.refusal))
      }
    }
  }

  private var choices: some View {
    VStack(spacing: 8) {
      ForEach(BallotChoice.allCases, id: \.self) { option in
        let wording = Wording.choice(option)
        let isSelected = choice == option
        Button { choice = option } label: {
          HStack {
            VStack(alignment: .leading, spacing: 2) {
              Text(wording.title).type(WalletType.strong, WalletColor.textStrong)
              Text(wording.detail).type(WalletType.body.with(size: 13), WalletColor.textMuted)
            }
            Spacer()
            Circle()
              .strokeBorder(
                isSelected ? WalletColor.accent : WalletColor.borderStrong, lineWidth: isSelected ? 6 : 2
              )
              .frame(width: 20, height: 20)
          }
          .padding(12)
          .background {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
              .fill(isSelected ? WalletColor.accentSoft : WalletColor.surfaceInset)
          }
          .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
      }
    }
  }

  @ViewBuilder private func lock(_ rules: BallotRules) -> some View {
    Field(
      t("Amount to lock"),
      help: t("At least {amount}.", ["amount": Wording.amount(AssetAmount(rules.assetID, rules.minimumAmount))])
    ) {
      TextField("", text: $amount).textFieldStyle(.plain).monospacedDigit()
        #if os(iOS)
          .keyboardType(.decimalPad)
        #endif
    }
    Field(
      t("Lock duration (blocks)"),
      help: rules.maximumBlocks.map {
        t(
          "From {least} to {most}.",
          ["least": Wording.number(rules.minimumBlocks), "most": Wording.number($0)]
        )
      } ?? t("At least {amount}.", ["amount": Wording.number(rules.minimumBlocks)])
    ) {
      TextField("", text: $blocks).textFieldStyle(.plain).monospacedDigit()
        #if os(iOS)
          .keyboardType(.numberPad)
        #endif
    }
  }

  private func submit(
    _ referendum: Referendum, _ action: BallotRules.Action, _ rules: BallotRules
  ) -> some View {
    let ballot = ballot(referendum, rules)
    return Button(action == .cast ? t("Cast my vote") : t("Strengthen my vote")) {
      guard let ballot, let context = model.context else { return }
      Task {
        await model.action.start(
          action == .cast ? .castBallot(referendum, ballot) : .raiseBallot(referendum, ballot), context
        )
      }
    }
    .buttonStyle(PrimaryButtonStyle(fills: true))
    .disabled(
      ballot == nil
        || model.availability(of: action == .cast ? .castBallot : .raiseBallot) != .available
    )
  }

  private func ballot(_ referendum: Referendum, _ rules: BallotRules) -> Ballot? {
    guard let choice = referendum.ownBallot?.choice ?? choice, let amount = TokenAmount(typed: amount),
      let blocks = UInt64(blocks)
    else { return nil }
    let ballot = Ballot(choice: choice, amount: amount, blocks: blocks)
    return rules.allows(ballot) ? ballot : nil
  }
}

struct NewReferendumScreen: View {
  @State private var parliament = Resource<ParliamentOverview>()
  @State private var title = ""
  @State private var question = ""
  @State private var start: UInt64?
  @State private var length: UInt64?
  @State private var edited: Set<String> = []
  @FocusState private var focus: String?
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(t("Propose a question"), subtitle: t(WalletFeature.governance.titleKey), refresh: load) {
      Text(t("Every citizen can vote on it. The result is recorded on the ledger."))
        .type(WalletType.body, WalletColor.text)
      AvailabilityNotice(.createReferendum)
      ResourceContent(parliament, retry: load) { overview in
        if let refusal = overview.questions.refusal {
          Notice(reason(refusal), tone: .warning)
        } else {
          form(overview.questions, overview.clock).frame(maxWidth: 640)
        }
      }
    }
    .onChange(of: focus) { old, _ in if let old { edited.insert(old) } }
    .task(id: model.context) { await load() }
  }

  private func load() async {
    guard let context = model.context else { return }
    await parliament.load { [service = model.service] in try await service.parliament(context) }
  }

  private func form(_ rules: QuestionRules, _ clock: LedgerClock) -> some View {
    let title = QuestionRules.cleaned(title)
    let question = QuestionRules.cleaned(question)
    let titleProblem = rules.titleProblem(title)
    let questionProblem = rules.questionProblem(question)
    let starts = rules.starts(clock)
    let lengths = rules.lengths(clock)
    let start = start.flatMap { starts.contains($0) ? $0 : nil } ?? starts[0]
    let length = length.flatMap { lengths.contains($0) ? $0 : nil } ?? lengths[0]
    let end = start + length - 1
    return Panel {
      Field(t("Title"), error: problem("title", titleProblem)) {
        TextField(t("Keep the park lights on"), text: $title)
          .textFieldStyle(.plain).focused($focus, equals: "title")
      }
      Field(
        t("Question"), help: t("Ask one thing that can be answered with Aye or Nay."),
        error: problem("question", questionProblem)
      ) {
        TextField("", text: $question, axis: .vertical).lineLimit(3...8)
          .textFieldStyle(.plain).focused($focus, equals: "question")
      }
      Choice(
        t("Voting starts"),
        starts.map { height in
          let time = Wording.roughly(time(clock, from: clock.height, to: height))
          return (
            height,
            height == starts[0]
              ? t("Soon, in about {time}", ["time": time]) : t("In about {time}", ["time": time])
          )
        }, selection: Binding(get: { start }, set: { self.start = $0 })
      )
      Choice(
        t("Open for"), lengths.map { ($0, Wording.roughly(Double($0) * clock.blockTime)) },
        selection: Binding(get: { length }, set: { self.length = $0 })
      )
      FactList([
        Fact(t("Voting opens"), moment(start, clock)), Fact(t("Voting closes"), moment(end, clock)),
      ])
      Text(t("The blocks are exact. The times are estimates and move a little with block speed."))
        .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        .fixedSize(horizontal: false, vertical: true)
      Button(t("Review")) {
        guard let context = model.context else { return }
        let action = WalletAction.createReferendum(
          title: title, question: question, start: start, end: end
        )
        Task { await model.action.start(action, context) }
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(
        titleProblem != nil || questionProblem != nil
          || model.availability(of: .createReferendum) != .available
      )
    }
  }

  private func time(_ clock: LedgerClock, from start: UInt64, to end: UInt64) -> TimeInterval {
    end > start ? Double(end - start) * clock.blockTime : 0
  }

  private func moment(_ height: UInt64, _ clock: LedgerClock) -> String {
    "\(Wording.number(height)) · ≈ \(Wording.date(clock.date(of: height)))"
  }

  /// A field is not wrong before the person has left it.
  private func problem(_ field: String, _ problem: QuestionRules.TextProblem?) -> String? {
    guard let problem, edited.contains(field) || problem != .empty else { return nil }
    return switch problem {
    case .empty: t("Fill this in.")
    case .tooLong: t("Make this shorter.")
    case .characters: t("Remove tabs and invisible characters.")
    }
  }

  private func reason(_ refusal: QuestionRules.Refusal) -> String {
    switch refusal {
    case .notActive, .votingDisabled: t("Citizen questions are not open on this network yet.")
    case .citizensOnly: t("Only citizens can put a question to the vote.")
    case .questionOpen:
      t("You already have an open question. You can publish the next one after its voting closes.")
    }
  }
}

/// One of a few values, in a menu.
struct Choice<Value: Hashable>: View {
  let title: String
  let options: [(Value, String)]
  @Binding var selection: Value

  init(_ title: String, _ options: [(Value, String)], selection: Binding<Value>) {
    self.title = title
    self.options = options
    _selection = selection
  }

  var body: some View {
    Field(title) {
      Menu {
        Picker(title, selection: $selection) {
          ForEach(options, id: \.0) { Text($0.1).tag($0.0) }
        }
        .pickerStyle(.inline)
      } label: {
        HStack {
          Text(options.first { $0.0 == selection }?.1 ?? "")
            .type(WalletType.body, WalletColor.textStrong)
          Spacer()
          IconView(.chevron, size: 14).rotationEffect(.degrees(90)).foregroundStyle(WalletColor.textMuted)
        }
        .contentShape(Rectangle())
      }
      .menuStyle(.button)
      .buttonStyle(.plain)
      .menuIndicator(.hidden)
    }
  }
}
