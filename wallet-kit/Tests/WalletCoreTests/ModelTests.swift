import Foundation
import Testing
import WalletDesign
import WalletSample

@testable import WalletCore

private let context = SampleContext.make()

private let payment = WalletAction.transfer(
  .init(assetID: AssetID.xor, recipient: "x", amount: TokenAmount("10")!, memo: nil)
)

struct ReviewBoundaryTests {
  private final class Clock: @unchecked Sendable {
    var date = Date(timeIntervalSince1970: 1_000_000)
  }

  @Test func signsOnceAndNeedsBlockEvidence() async throws {
    let driver = SampleDriver()
    let boundary = ReviewBoundary(driver: driver, pause: {})
    let review = try await boundary.prepare(payment, context)
    #expect(review.maximumDebits == [AssetAmount(AssetID.xor, TokenAmount("10.0021")!)])
    guard case .finalized(_, SampleData.height) = try await boundary.confirm(review.id, context) else {
      return #expect(Bool(false), "not finalized")
    }
    await #expect(throws: WalletError.reviewExpired) { try await boundary.confirm(review.id, context) }
    #expect(await driver.signatures == 1)
  }

  @Test func asksAgainWhenTheFeeChanges() async throws {
    let driver = SampleDriver(fees: ["0.0021", "0.05"])
    let boundary = ReviewBoundary(driver: driver, pause: {})
    let review = try await boundary.prepare(payment, context)
    guard case .reviewChanged(let changed) = try await boundary.confirm(review.id, context) else {
      return #expect(Bool(false), "no new review")
    }
    #expect(await driver.signatures == 0)
    #expect(changed.fees[0].maximum.amount == TokenAmount("0.05"))
    #expect(changed.expiresAt == review.expiresAt)
    guard case .finalized = try await boundary.confirm(changed.id, context) else {
      return #expect(Bool(false), "not finalized")
    }
    #expect(await driver.signatures == 1)
  }

  @Test func expiresAfterTwoMinutes() async throws {
    let clock = Clock()
    let driver = SampleDriver()
    let boundary = ReviewBoundary(driver: driver, now: { clock.date }, pause: {})
    let review = try await boundary.prepare(payment, context)
    clock.date += 121
    await #expect(throws: WalletError.reviewExpired) { try await boundary.confirm(review.id, context) }
    #expect(await driver.signatures == 0)
  }

  @Test func refusesAnotherAccountOrNetwork() async throws {
    let driver = SampleDriver()
    let boundary = ReviewBoundary(driver: driver, pause: {})
    let review = try await boundary.prepare(payment, context)
    let other = WalletContext(
      wallet: context.wallet, accountID: context.accountID, connection: context.connection,
      identity: NetworkIdentity(networkID: "other", prefix: 369)
    )
    await #expect(throws: WalletError.contextChanged) { try await boundary.confirm(review.id, other) }
    let unknown = WalletContext(
      wallet: context.wallet, accountID: context.accountID, connection: context.connection,
      identity: nil
    )
    await #expect(throws: WalletError.writesBlocked(.unverified)) {
      try await boundary.prepare(payment, unknown)
    }
    #expect(await driver.signatures == 0)
  }

  @Test func neverCallsALostAnswerASuccessOrAFailure() async throws {
    for ending in [SampleDriver.Ending.connectionLost, .pending] {
      let driver = SampleDriver(ending: ending)
      let boundary = ReviewBoundary(driver: driver, finalityChecks: 2, pause: {})
      let review = try await boundary.prepare(payment, context)
      guard case .pending = try await boundary.confirm(review.id, context) else {
        return #expect(Bool(false), "\(ending)")
      }
      #expect(await driver.signatures == 1)
    }
  }

  @Test func reportsRejection() async throws {
    let boundary = ReviewBoundary(driver: SampleDriver(ending: .rejected), pause: {})
    let review = try await boundary.prepare(payment, context)
    guard case .rejected = try await boundary.confirm(review.id, context) else {
      Issue.record("The ledger's refusal was not reported")
      return
    }
  }
}

@MainActor
struct WalletModelTests {
  private func model(
    _ scenario: SampleService.Scenario = .normal, driver: SampleDriver = SampleDriver(),
    store: MemoryStore = MemoryStore()
  ) -> WalletModel {
    WalletModel(service: SampleService(scenario, driver: driver), vault: SampleData.vault(), store: store)
  }

  @Test func pinsTheFirstIdentityAndLoads() async {
    let store = MemoryStore()
    let model = model(store: store)
    #expect(model.availability(of: .transfer) == .checkingNetwork)
    #expect(model.balance(of: AssetID.xor) == nil)
    await model.refresh()
    #expect(model.report?.status == .matched)
    #expect(store.loadIdentities()["https://taira.sora.org"] == SampleService.identity)
    #expect(model.availability(of: .transfer) == .available)
    #expect(model.balance(of: AssetID.xor)?.literal == "12480.5072")
    // Nothing of an asset is a balance of zero, once the balances are known.
    #expect(model.balance(of: "none")?.isZero == true)
    await model.loadMoreActivity()
    #expect(model.activity.value?.items.count == 8)
    #expect(model.activity.value?.next == nil)
  }

  @Test func followsTairaResetsButAsksAboutOtherChanges() async {
    let old = NetworkIdentity(networkID: "hash:old", prefix: 753)
    var preferences = Preferences()
    preferences.connection = WalletConnection(network: .minamoto)
    let store = MemoryStore(preferences, identities: [
      "https://minamoto.sora.org": old, "https://taira.sora.org": old,
    ])
    let model = model(store: store)
    await model.checkNetwork()
    #expect(model.report?.status == .mismatched)
    #expect(model.availability(of: .transfer) == .writesBlocked(.mismatched))
    #expect(model.identityAwaitingApproval != nil)
    model.approveIdentity()
    #expect(model.report?.status == .matched)
    #expect(store.loadIdentities()["https://minamoto.sora.org"]?.networkID == SampleService.identity.networkID)

    model.connect(to: WalletConnection(network: .taira))
    await model.checkNetwork()
    #expect(model.report?.status == .matched)
  }

  @Test func readsFromAnotherServerButSendsNothingThere() async throws {
    let store = MemoryStore()
    let model = model(store: store)
    let address = try #require(WalletConnection.server(from: "https://node.example"))
    model.connect(to: WalletConnection(network: .taira, server: address))
    await model.refresh()
    #expect(model.report?.status == .matched)
    #expect(model.holdings.value?.isEmpty == false)
    #expect(model.availability(of: .transfer) == .writesBlocked(.matched))
    #expect(store.load().connection.server == address)

    model.connect(to: WalletConnection(network: .taira))
    await model.refresh()
    #expect(model.availability(of: .transfer) == .available)
  }

  @Test func showsOnlyTheChosenWallet() async throws {
    let (store, vault) = (MemoryStore(), SampleData.vault())
    let model = WalletModel(service: SampleService(), vault: vault, store: store)
    await model.refresh()
    let other = try #require(model.wallets.last)
    #expect(model.activeWallet != other)
    let before = try #require(model.context?.accountID)
    model.activate(other)
    #expect(model.activeWallet == other)
    #expect(model.context?.accountID == model.accountID(of: other))
    #expect(model.context?.accountID != before)
    // Nothing of the first wallet may stay on screen.
    #expect(model.holdings.value == nil)
    #expect(model.activity.value == nil)
    let next = WalletModel(service: SampleService(), vault: vault, store: store)
    #expect(next.activeWallet == other)
  }

  @Test func remembersHowItShouldLook() throws {
    let language = Localizer.shared.language
    defer { Localizer.shared.select(language) }
    let store = MemoryStore()
    let model = model(store: store)
    let french = try #require(WalletLanguage.all.first { $0.id == "fr-FR" })
    model.choose(french)
    model.choose(.dark)
    #expect(Localizer.shared.language == french)
    let next = self.model(store: store)
    #expect(next.language == french)
    #expect(next.preferences.appearance == .dark)
  }

  @Test func suggestsTheFirstFundsToANewAccount() async {
    let new = model(.empty)
    #expect(new.nextStep == nil)
    await new.refresh()
    #expect(new.nextStep == .receiveFunds)
    let used = model()
    await used.refresh()
    #expect(used.nextStep == nil)
  }

  @Test func keepsWritesClosedWithoutProof() async {
    let readOnly = model(.readOnly)
    await readOnly.refresh()
    #expect(readOnly.availability(of: .transfer) == .writesBlocked(.unverified))
    #expect(readOnly.holdings.value?.isEmpty == false)

    let offline = model(.offline)
    await offline.refresh()
    #expect(offline.holdings.error == .offline)
    #expect(offline.availability(of: .stake) == .writesBlocked(.unreachable))
  }

  @Test func remembersAPaymentWithoutEvidence() async {
    let store = MemoryStore()
    let model = model(driver: SampleDriver(ending: .pending), store: store)
    await model.refresh()
    await model.action.start(payment, model.context!)
    await model.action.confirm()
    guard case .finished(_, .pending) = model.action.phase else {
      return #expect(Bool(false), "not pending")
    }
    #expect(model.pending.count == 1)
    #expect(model.nextStep == .checkPayment)
    #expect(store.load().pending.count == 1)
  }

  @Test func showsTheChangedFeeForANewReview() async {
    let model = model(driver: SampleDriver(fees: ["0.0021", "0.0021", "0.05"]))
    await model.refresh()
    await model.action.start(payment, model.context!)
    await model.action.confirm()
    guard case .finished(_, .finalized) = model.action.phase else {
      return #expect(Bool(false), "same fee should be sent")
    }
    model.action.close()
    #expect(model.action.phase == nil)
  }
}

@MainActor
struct FormTests {
  private func loaded() async -> WalletModel {
    let model = WalletModel(service: SampleService(), vault: SampleData.vault(), store: MemoryStore())
    await model.refresh()
    return model
  }

  @Test func checksThePaymentForm() async {
    let model = await loaded()
    let send = SendModel(wallet: model)
    #expect(!send.isReady)
    send.recipient = "not an account"
    send.amount = "0"
    #expect(send.amountProblem == .zero)
    send.amount = "12480.50720001"
    #expect(send.amountProblem == .moreThanBalance)
    send.amount = "1.2.3"
    #expect(send.amountProblem == .notANumber)
    send.amount = "10"
    #expect(send.isReady)
    await send.review()
    #expect(send.recipientError == .invalidAccountID)
    #expect(model.action.phase == nil)

    send.recipient = "nobody@taira"
    #expect(send.recipientError == nil)
    await send.review()
    #expect(send.recipientError == .aliasNotFound)

    send.recipient = "alice@taira"
    await send.review()
    guard case .review(let review, nil) = model.action.phase,
      case .transfer(let transfer) = review.action
    else { return #expect(Bool(false), "no review") }
    #expect(transfer.recipient.hasPrefix("test"))
    #expect(transfer.amount.literal == "10")
    send.memo = String(repeating: "x", count: 257)
    #expect(!send.isReady)
  }

  @Test func asksForAnExactAmount() async throws {
    let model = await loaded()
    let context = try #require(model.context)
    let receive = ReceiveModel(wallet: model)
    receive.amount = "12.5"
    #expect(try receive.code(context).get() == context.accountID)

    receive.asksAmount = true
    receive.note = " Coffee "
    let code = try receive.code(context).get()
    #expect(code != context.accountID)
    let request = try model.service.readPaymentCode(code, context)
    #expect(
      request
        == PaymentRequest(
          accountID: context.accountID, assetID: AssetID.xor, amount: TokenAmount("12.5"),
          note: "Coffee"
        )
    )

    // Without an amount that the ledger can hold, the code is the address alone.
    for (typed, problem) in [
      ("", nil), ("0", .zero), ("1,2,3", .notANumber), ("0.0000000001", .tooManyDecimals),
    ] as [(String, AmountProblem?)] {
      receive.amount = typed
      #expect(receive.amountProblem == problem)
      #expect(try receive.code(context).get() == context.accountID)
    }
    receive.amount = "1"
    receive.note = String(repeating: "あ", count: 42)
    #expect(!receive.isNoteTooLong)
    receive.note += "あ"
    #expect(receive.isNoteTooLong)
    #expect(receive.askedAmount == nil)
  }

  @Test func fillsThePaymentFormFromACode() async throws {
    let model = await loaded()
    let context = try #require(model.context)
    let recipient = SampleData.people[0]
    let send = SendModel(wallet: model)
    let code = try model.service.paymentCode(
      PaymentRequest(
        accountID: recipient, assetID: AssetID.xor, amount: TokenAmount("12.5"), note: "Coffee"
      ), context
    )
    send.scanned(code)
    #expect(send.recipient == recipient)
    #expect(send.amount == "12.5")
    #expect(send.memo == "Coffee")
    #expect(send.isReady)
    #expect(model.action.phase == nil)

    // A plain address changes the recipient only.
    send.scanned(" \(context.accountID)\n")
    #expect(send.recipient == context.accountID)
    #expect(send.amount == "12.5")

    // Anything else fills in nothing.
    let foreign = WalletContext(
      wallet: context.wallet, accountID: "sora" + context.accountID.dropFirst(4),
      connection: WalletConnection(network: .minamoto), identity: context.identity
    )
    let other = try model.service.paymentCode(
      PaymentRequest(accountID: foreign.accountID, assetID: AssetID.xor, amount: TokenAmount("9")),
      foreign
    )
    for (text, error) in [
      (other, .codeNotFor(.taira)), ("0123456789", .unreadableCode),
      ("https://example.com", .invalidAccountID),
    ] as [(String, WalletError)] {
      send.scanned(text)
      #expect(send.scanError == error)
      #expect(send.recipient == context.accountID)
      #expect(send.amount == "12.5")
    }
    send.recipient = recipient
    #expect(send.scanError == nil)
  }

  @Test func keepsXORToTheLedgersDecimals() {
    let problem = { AmountProblem.of($0, assetID: $1, balance: nil) }
    #expect(problem("0.000000001", AssetID.xor) == nil)
    #expect(problem("0.0000000001", AssetID.xor) == .tooManyDecimals)
    #expect(problem("0.0000000001", "another") == nil)
  }

  @Test func makesAWalletOnlyAfterTheWordsAreWrittenDown() async throws {
    let model = WalletModel(service: SampleService(), vault: MemoryVault(), store: MemoryStore())
    let setup = SetupModel(wallet: model)
    setup.name = "Travel"
    setup.makePhrase()
    let phrase = try #require(setup.phrase)
    #expect(phrase.words.count == 24)
    setup.startCheck()
    guard case .check(let positions) = setup.step else { return #expect(Bool(false), "no check") }
    #expect(Set(positions).count == 3)
    setup.saveNew()
    #expect(model.wallets.isEmpty)
    for position in positions { setup.answers[position] = " \(phrase.words[position].uppercased()) " }
    setup.saveNew()
    #expect(setup.step == .saved)
    #expect(setup.phrase == nil)
    #expect(model.activeWallet?.name == "Travel")
    #expect(model.activeWallet?.publicKey == (try phrase.publicKey()))
  }

  @Test func aFileCountsAsABackupOnlyOnceItOpensAgain() async throws {
    let model = WalletModel(service: SampleService(), vault: MemoryVault(), store: MemoryStore())
    let setup = SetupModel(wallet: model)
    setup.name = "Travel"
    setup.length = .twelve
    setup.makePhrase()
    let phrase = try #require(setup.phrase)
    setup.protect()
    setup.password = "too short"
    await setup.seal()
    #expect(setup.backupProblem == .weakPassword)
    setup.password = "correct horse battery"
    setup.repeatedPassword = "correct horse batters"
    await setup.seal()
    #expect(setup.backupProblem == .passwordsDiffer)
    setup.repeatedPassword = setup.password
    await setup.seal()
    let file = try #require(setup.sealedFile)
    #expect(!String(decoding: file, as: UTF8.self).contains(phrase.words[0]))

    // The place it went to holds something else.
    await setup.finishFile { file.dropLast(40) }
    #expect(setup.backupProblem == .locked)
    #expect(model.wallets.isEmpty)
    await setup.finishFile { file }
    #expect(model.wallets.isEmpty, "The file must be made again")

    await setup.seal()
    let second = try #require(setup.sealedFile)
    #expect(second != file)
    await setup.finishFile { second }
    #expect(setup.step == .saved)
    #expect(setup.phrase == nil && setup.password.isEmpty && setup.sealedFile == nil)
    #expect(model.activeWallet?.publicKey == (try phrase.publicKey()))
    #expect(model.activeWallet?.name == "Travel")

    // The same file brings the wallet back on another device.
    let other = WalletModel(service: SampleService(), vault: MemoryVault(), store: MemoryStore())
    let restore = SetupModel(wallet: other, foundLifetime: .milliseconds(200))
    restore.mode = .restore
    restore.choose { second }
    #expect(restore.step == .unlock)
    restore.password = "a wrong password"
    await restore.unlock()
    #expect(restore.backupProblem == .locked)
    restore.password = "correct horse battery"
    await restore.unlock()
    #expect(restore.step == .found)
    #expect(restore.name == "Travel")
    #expect(restore.foundAccountID == model.activeWallet.flatMap(model.accountID))
    #expect(other.wallets.isEmpty)

    // The words do not wait for ever.
    for _ in 0..<200 where restore.step == .found { try await Task.sleep(for: .milliseconds(20)) }
    #expect(restore.phrase == nil)
    #expect(restore.backupProblem == .timedOut)
    restore.keepFound()
    #expect(other.wallets.isEmpty)
  }

  @Test func restoresTheDesktopsFile() async throws {
    let sample = try BackupVector.load()
    let model = WalletModel(service: SampleService(), vault: MemoryVault(), store: MemoryStore())
    let setup = SetupModel(wallet: model)
    setup.mode = .restore
    setup.choose { throw CocoaError(.fileReadNoSuchFile) }
    #expect(setup.backupProblem == .unreadableFile)
    setup.choose { Data(sample.file.utf8) }
    setup.password = sample.password
    await setup.unlock()
    setup.keepFound()
    #expect(setup.step == .saved)
    #expect(model.activeWallet?.name == "花のウォレット")
    #expect(model.activeWallet?.publicKey.hexText == sample.publicKeyHex)
  }

  @Test func restoresAndRefusesASecondCopy() async {
    let model = WalletModel(service: SampleService(), vault: MemoryVault(), store: MemoryStore())
    let setup = SetupModel(wallet: model)
    setup.mode = .restore
    setup.typedPhrase = "abandon abandon"
    setup.restore()
    #expect(setup.phraseProblem == .wrongLength)
    setup.typedPhrase = SampleData.phrases[0]
    setup.restore()
    #expect(setup.step == .saved)
    #expect(setup.typedPhrase.isEmpty)
    setup.reset()
    setup.typedPhrase = SampleData.phrases[0]
    setup.restore()
    #expect(setup.error == .walletAlreadySaved)
    #expect(model.wallets.count == 1)
  }

  @Test func readsRefusalsByStatusAndCodeOnly() {
    let unknown = "canonical_account_not_registered"
    #expect(WalletError.refusal(status: 401, code: unknown) == .accountNotOnLedger)
    #expect(WalletError.refusal(status: 403, code: unknown) == .accountNotOnLedger)
    let refused = "canonical_authentication_invalid"
    #expect(WalletError.refusal(status: 401, code: refused) == .server(status: 401, code: refused))
    let other = "query_validation_failed"
    #expect(WalletError.refusal(status: 403, code: other) == .server(status: 403, code: other))
    #expect(WalletError.refusal(status: 403, code: "court_permission_required") == .permissionRequired)
  }
}
