import SwiftUI
import WalletCore
import WalletDesign

/// Makes or restores a wallet. The words are shown once here and are asked for
/// again before the wallet is kept.
struct SetupScreen: View {
  @Environment(SetupModel.self) private var setup
  @Environment(WalletModel.self) private var model
  @Environment(Router.self) private var router
  @Environment(\.isCompact) private var isCompact
  @State private var isChoosing = false
  @State private var isExporting = false

  var body: some View {
    Screen(t("Set up a wallet"), subtitle: t(WalletFeature.account.subtitleKey)) {
      if let problem = model.vaultProblem { Notice(Wording.vault(problem), tone: .danger) }
      switch setup.step {
      case .start: start
      case .write: write
      case .check(let positions): check(positions)
      case .protect: protect
      case .unlock: unlock
      case .found: found
      case .saved: saved
      }
    }
    // The words must not stay in memory behind another screen.
    .onDisappear { setup.close() }
  }

  // MARK: Start

  @ViewBuilder private var start: some View {
    @Bindable var setup = setup
    if model.wallets.isEmpty {
      DawnStage {
        VStack(alignment: .leading, spacing: 8) {
          Text(verbatim: "Iroha Wallet").type(WalletType.strong.with(size: 14), WalletColor.textMuted)
          Text(t("A wallet that only you can open"))
            .type(WalletType.title.with(size: isCompact ? 28 : 36), WalletColor.textStrong)
            .frame(maxWidth: isCompact ? 250 : 420, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
        }
        .padding(isCompact ? 20 : 28)
      }
      .frame(minHeight: isCompact ? 240 : 230)
    }
    Panel {
      Segments(
        [(SetupModel.Mode.create, t("Create wallet")), (.restore, t("Restore wallet"))],
        selection: $setup.mode
      )
      Field(t("Wallet name")) {
        TextField(text: $setup.name, prompt: Text(verbatim: "\(t("Wallet")) \(model.wallets.count + 1)")) {
          Text(t("Wallet name"))
        }
        .textFieldStyle(.plain)
      }
      if setup.mode == .create {
        MoreDetails(t("Advanced settings")) {
          Field(t("Recovery Phrase Length"), isBoxed: false) {
            Segments(
              [(RecoveryPhrase.Length.twelve, t("12 words")), (.twentyFour, t("24 words"))],
              selection: $setup.length
            )
          }
        }
        Text(t("You will get a recovery phrase to write on paper or keep in an encrypted file. It is the only way back into this wallet."))
          .type(WalletType.body.with(size: 14), WalletColor.textMuted)
          .fixedSize(horizontal: false, vertical: true)
        Button(t("Create wallet")) { setup.makePhrase() }
          .buttonStyle(PrimaryButtonStyle(fills: true))
      } else {
        Field(
          t("Recovery phrase"),
          help: t("Paste a 12- or 24-word recovery phrase to derive the same wallet keys locally."),
          error: setup.phraseProblem.map(Wording.problem) ?? setup.error.map(Wording.error)
        ) {
          TextField("", text: $setup.typedPhrase, axis: .vertical)
            .lineLimit(3...6)
            .textFieldStyle(.plain)
            .autocorrectionDisabled()
            .privacySensitive()
            #if os(iOS)
              .textInputAutocapitalization(.never)
              .keyboardType(.asciiCapable)
            #endif
        }
        Button(t("Restore wallet")) { setup.restore() }
          .buttonStyle(PrimaryButtonStyle(fills: true))
          .disabled(setup.typedPhrase.isEmpty)
        Button(t("Open encrypted backup")) { isChoosing = true }
          .buttonStyle(SecondaryButtonStyle(fills: true))
        problem
      }
    }
    .frame(maxWidth: 640)
    .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.json]) { result in
      guard let url = try? result.get() else { return }
      setup.choose { try read(url) }
    }
  }

  // MARK: Backup

  private var write: some View {
    Panel(
      t("Back up recovery phrase"),
      detail: t("Write these words on paper, in this order. Anyone who has them can take your funds.")
    ) {
      WordGrid(words: setup.phrase?.words ?? [])
      HStack(spacing: 12) {
        Button(t("Back")) { setup.back() }.buttonStyle(SecondaryButtonStyle())
        Button(t("I wrote them down")) { setup.startCheck() }
          .buttonStyle(PrimaryButtonStyle(fills: true))
      }
      Button(t("Save encrypted backup")) { setup.protect() }
        .buttonStyle(SecondaryButtonStyle(fills: true))
    }
    .frame(maxWidth: 640)
  }

  private func check(_ positions: [Int]) -> some View {
    @Bindable var setup = setup
    return Panel(
      t("Check written backup"), detail: t("Enter the requested words from your written backup.")
    ) {
      ForEach(positions, id: \.self) { position in
        Field(t("Word {number}", ["number": position + 1])) {
          TextField(
            "", text: Binding(get: { setup.answers[position] ?? "" }, set: { setup.answers[position] = $0 })
          )
          .textFieldStyle(.plain)
          .autocorrectionDisabled()
          .privacySensitive()
          #if os(iOS)
            .textInputAutocapitalization(.never)
            .keyboardType(.asciiCapable)
          #endif
        }
      }
      if let error = setup.error { Notice(Wording.error(error), tone: .danger) }
      if positions.allSatisfy({ setup.answers[$0]?.isEmpty == false }), !setup.answersAreRight {
        Notice(t("These words do not match. Check your written backup and try again."), tone: .warning)
      }
      HStack(spacing: 12) {
        Button(t("Back")) { setup.back() }.buttonStyle(SecondaryButtonStyle())
        Button(t("Save wallet")) { setup.saveNew() }
          .buttonStyle(PrimaryButtonStyle(fills: true))
          .disabled(!setup.answersAreRight)
      }
    }
    .frame(maxWidth: 640)
  }

  // MARK: Backup files

  private var protect: some View {
    @Bindable var setup = setup
    return Panel(
      t("Save encrypted backup"),
      detail: t("Choose where to save your file. A lost backup password cannot be recovered.")
    ) {
      Field(
        t("Backup password"),
        help: t("Use at least 12 characters. Spaces and pasted passwords are supported.")
      ) { SecureField("", text: $setup.password).textFieldStyle(.plain) }
      Field(t("Confirm password")) {
        SecureField("", text: $setup.repeatedPassword).textFieldStyle(.plain)
      }
      problem
      steps(
        t("Save encrypted backup"),
        isReady: !setup.password.isEmpty && !setup.repeatedPassword.isEmpty, setup.seal
      )
    }
    .frame(maxWidth: 640)
    .onChange(of: setup.sealedFile) { isExporting = setup.sealedFile != nil }
    .fileExporter(
      isPresented: $isExporting, document: setup.sealedFile.map(DataFile.init),
      contentTypes: [.json], defaultFilename: EncryptedBackup.fileName
    ) { result in
      switch result {
      // The file itself must open again before it counts as a backup.
      case .success(let url): Task { await setup.finishFile { try read(url) } }
      case .failure: setup.dropFile(failed: true)
      }
    } onCancellation: {
      setup.dropFile()
    }
  }

  private var unlock: some View {
    @Bindable var setup = setup
    return Panel(t("Restore encrypted backup")) {
      Field(t("Backup password")) {
        SecureField("", text: $setup.password).textFieldStyle(.plain)
          .onSubmit { Task { await setup.unlock() } }
      }
      problem
      steps(t("Verify backup"), isReady: !setup.password.isEmpty, setup.unlock)
    }
    .frame(maxWidth: 640)
  }

  private var found: some View {
    Panel(t("Restore encrypted backup")) {
      AccountLabel(accountID: setup.foundAccountID ?? "", name: setup.name, size: .large)
      FactList([
        Fact(t("Network"), model.connection.network.name),
        Fact(t("Backup made on"), setup.foundDate.map(Wording.date) ?? "—"),
      ])
      problem
      steps(t("Restore wallet")) { setup.keepFound() }
    }
    .frame(maxWidth: 640)
  }

  @ViewBuilder private var problem: some View {
    if let problem = setup.backupProblem {
      Notice(Wording.backup(problem), tone: .danger)
    } else if let error = setup.error, setup.step != .start {
      Notice(Wording.error(error), tone: .danger)
    }
  }

  private func steps(
    _ title: String, isReady: Bool = true,
    _ next: @escaping @MainActor () async -> Void
  ) -> some View {
    HStack(spacing: 12) {
      Button(t("Back")) { setup.back() }.buttonStyle(SecondaryButtonStyle())
      Button { Task { await next() } } label: {
        ButtonLabel(setup.isWorking ? t("Please wait…") : title, isBusy: setup.isWorking)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(!isReady || setup.isWorking)
    }
  }

  private func read(_ url: URL) throws -> Data {
    let isScoped = url.startAccessingSecurityScopedResource()
    defer { if isScoped { url.stopAccessingSecurityScopedResource() } }
    let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
    guard size <= EncryptedBackup.maximumBytes else { throw BackupProblem.unreadableFile }
    return try Data(contentsOf: url)
  }

  private var saved: some View {
    Panel {
      EmptyMessage(
        .wallet, t("Account saved"),
        message: t("The keys are kept in this device's secure storage and nowhere else.")
      ) {
        Button(t("Open wallet")) { router.open(.wallet) }.buttonStyle(PrimaryButtonStyle())
      }
    }
    .frame(maxWidth: 640)
  }
}

struct WordGrid: View {
  let words: [String]

  var body: some View {
    LazyVGrid(columns: [GridItem(.adaptive(minimum: 128), spacing: 8)], spacing: 8) {
      ForEach(Array(words.enumerated()), id: \.offset) { index, word in
        HStack(spacing: 8) {
          Text(verbatim: "\(index + 1)").type(WalletType.label, WalletColor.textMuted)
            .monospacedDigit()
            .frame(minWidth: 18, alignment: .trailing)
          Text(verbatim: word).type(WalletType.strong, WalletColor.textStrong)
          Spacer(minLength: 0)
        }
        .padding(.horizontal, 10)
        .frame(minHeight: 40)
        .background(WalletColor.surfaceInset, in: RoundedRectangle(cornerRadius: 10))
        .accessibilityElement(children: .combine)
      }
    }
    .privacySensitive()
    .environment(\.layoutDirection, .leftToRight)
  }
}
