import SwiftUI
import UniformTypeIdentifiers
import WalletCore
import WalletDesign

/// Fetches records of an offline wallet for someone who can check them. The app pays
/// and receives nothing offline, and says nothing about what a record is worth.
struct OfflineScreen: View {
  @State private var query = OfflineRecordQuery()
  @State private var record = Resource<Data>()
  @State private var isSaving = false
  @Environment(WalletModel.self) private var model

  var body: some View {
    Screen(.offline) {
      Notice(t("Nothing here holds a balance, and no payment can be made or received without the network."))
      Columns {
        form
      } trailing: {
        if record.value == nil, !record.isLoading, record.error == nil {
          EmptyMessage(.offline, t("Enter the IDs of a record to read it.")).panelBackground()
        } else {
          ResourceContent(record, retry: load) { result($0) }
        }
      }
    }
    .onChange(of: query) { record.reset() }
    .fileExporter(
      isPresented: $isSaving, document: record.value.map(DataFile.init), contentType: .data,
      defaultFilename: "offline-\(query.kind.rawValue).norito"
    ) { _ in }
  }

  private var form: some View {
    Panel(t("Read only"), detail: t("Evidence must be verified before use.")) {
      Choice(
        t("Record"), OfflineRecordQuery.Kind.allCases.map { ($0, name($0)) },
        selection: $query.kind
      )
      field(t("Scheme ID"), $query.schemeID)
      field(t("Wallet ID"), $query.walletID)
      field(query.kind.isLedger ? t("Entrypoint hash") : t("Request ID"), $query.reference)
      if query.kind.isEpoch {
        Field(t("Epoch boundary")) {
          TextField("", text: $query.boundary).textFieldStyle(.plain).monospacedDigit()
        }
      }
      Button { Task { await load() } } label: {
        ButtonLabel(t("Read record"), isBusy: record.isLoading)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(query.path == nil || model.context == nil || record.isLoading)
    }
  }

  private func field(_ title: String, _ text: Binding<String>) -> some View {
    let isWrong = !text.wrappedValue.isEmpty && text.wrappedValue.wholeMatch(of: /[0-9a-f]{64}/) == nil
    return Field(title, error: isWrong ? t("64 characters: 0 to 9 and a to f.") : nil) {
      TextField("", text: text)
        .textFieldStyle(.plain)
        .font(.system(.callout, design: .monospaced))
        .autocorrectionDisabled()
        #if os(iOS)
          .textInputAutocapitalization(.never)
        #endif
    }
  }

  private func result(_ bytes: Data) -> some View {
    Panel(name(query.kind)) {
      Pill(t("Unverified evidence"), tone: .warning)
      FactList([Fact(t("Payload bytes"), Wording.number(bytes.count))])
      Button(t("Save")) { isSaving = true }.buttonStyle(SecondaryButtonStyle(fills: true))
    }
  }

  private func name(_ kind: OfflineRecordQuery.Kind) -> String {
    switch kind {
    case .loadIssuance: t("Load receipt")
    case .loadFinality: t("Load finality")
    case .loadEpoch: t("Load epoch")
    case .ledgerFinality: t("Ledger finality")
    case .ledgerEpoch: t("Ledger epoch")
    }
  }

  private func load() async {
    guard let context = model.context else { return }
    await record.load { [service = model.service, query] in
      try await service.offlineRecord(query, context)
    }
  }
}
