import Foundation
import Observation

/// Makes a wallet from a new phrase, or brings one back from written words or a file. A new
/// wallet is kept only once its backup was proven, on paper or in a file.
@MainActor @Observable
public final class SetupModel {
  public enum Mode: Hashable, Sendable { case create, restore }
  public enum Step: Equatable, Sendable {
    case start
    /// The words are on screen, to be written on paper.
    case write
    /// Three of the words are asked for, by position.
    case check([Int])
    /// The words go into a file under a password.
    case protect
    /// The chosen file waits for its password.
    case unlock
    /// What an unlocked file holds, before it is kept.
    case found
    case saved
  }

  public var mode = Mode.create { didSet { if mode != oldValue { reset() } } }
  public var name = ""
  public var length = RecoveryPhrase.Length.twentyFour
  public var typedPhrase = "" { didSet { error = nil } }
  public var answers: [Int: String] = [:]
  public private(set) var step = Step.start
  public private(set) var phrase: RecoveryPhrase?
  public private(set) var phraseProblem: RecoveryPhrase.Problem?
  public private(set) var error: WalletError?

  public var password = "" { didSet { backupProblem = nil } }
  public var repeatedPassword = "" { didSet { backupProblem = nil } }
  public private(set) var backupProblem: BackupProblem?
  public private(set) var isWorking = false
  /// The new file, already encrypted, until it is written to the place the person picks.
  public private(set) var sealedFile: Data?
  /// When the backup that was just unlocked was made.
  public private(set) var foundDate: Date?
  @ObservationIgnored private var chosenFile: Data?
  @ObservationIgnored private var work: Task<Void, Never>?

  @ObservationIgnored private let wallet: WalletModel
  @ObservationIgnored private let foundLifetime: Duration

  public init(wallet: WalletModel, foundLifetime: Duration = .seconds(120)) {
    self.wallet = wallet
    self.foundLifetime = foundLifetime
  }

  public func makePhrase() {
    phrase = .generate(length)
    answers = [:]
    step = .write
  }

  public func startCheck() {
    guard let phrase else { return }
    answers = [:]
    step = .check(Array(phrase.words.indices.shuffled().prefix(3)).sorted())
  }

  public var answersAreRight: Bool {
    guard case .check(let positions) = step, let phrase else { return false }
    return positions.allSatisfy {
      answers[$0]?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == phrase.words[$0]
    }
  }

  public func back() {
    switch step {
    case .check: step = .write
    case .protect:
      forgetFile()
      step = .write
    case .write, .unlock, .found: reset()
    case .start, .saved: break
    }
  }

  public func saveNew() {
    guard answersAreRight, let phrase else { return }
    save(phrase)
  }

  /// Reads the typed words and keeps the wallet they belong to.
  public func restore() {
    do {
      phraseProblem = nil
      save(try RecoveryPhrase(typedPhrase))
    } catch {
      phraseProblem = error
    }
  }

  // MARK: Backup files

  public func protect() {
    guard phrase != nil else { return }
    step = .protect
  }

  /// Encrypts the words. The screen then asks where the file goes.
  public func seal() async {
    guard let phrase else { return }
    guard EncryptedBackup.accepts(password: password) else { return backupProblem = .weakPassword }
    guard password == repeatedPassword else { return backupProblem = .passwordsDiffer }
    let label = name.trimmingCharacters(in: .whitespacesAndNewlines)
    let backup = EncryptedBackup(phrase: phrase, name: label, createdAt: .now)
    await run { [password] in
      let file = try await backup.sealed(password: password)
      return { self.sealedFile = file }
    }
  }

  /// Reads back what is now at the place the person picked. Only a file that opens to the
  /// same words counts as a backup, and then the wallet is kept.
  public func finishFile(_ read: () throws -> Data) async {
    guard sealedFile != nil, let phrase else { return }
    sealedFile = nil
    guard let file = try? read() else { return backupProblem = .notVerified }
    await run { [repeatedPassword] in
      let backup = try await EncryptedBackup.open(file, password: repeatedPassword)
      guard backup.phrase == phrase else { throw BackupProblem.otherWallet }
      return { self.save(phrase) }
    }
  }

  /// The person closed the file dialog, or the file could not be written.
  public func dropFile(failed: Bool = false) {
    sealedFile = nil
    if failed { backupProblem = .notVerified }
  }

  public func choose(_ read: () throws -> Data) {
    reset()
    guard let file = try? read(), file.count <= EncryptedBackup.maximumBytes else {
      return backupProblem = .unreadableFile
    }
    chosenFile = file
    step = .unlock
  }

  public func unlock() async {
    guard let chosenFile else { return }
    await run { [password] in
      let backup = try await EncryptedBackup.open(chosenFile, password: password)
      return { self.found(backup) }
    }
  }

  private func found(_ backup: EncryptedBackup) {
    forgetFile()
    phrase = backup.phrase
    foundDate = backup.createdAt
    if name.isEmpty, let kept = backup.name { name = kept }
    step = .found
    // The words do not wait in memory for someone who has gone away.
    work = Task { [weak self, foundLifetime] in
      guard (try? await Task.sleep(for: foundLifetime)) != nil else { return }
      self?.reset()
      self?.backupProblem = .timedOut
    }
  }

  /// The account that the unlocked backup opens here.
  public var foundAccountID: String? {
    guard step == .found, let key = try? phrase?.publicKey() else { return nil }
    return try? wallet.service.accountID(for: key, on: wallet.connection.network)
  }

  public func keepFound() {
    guard step == .found, let phrase else { return }
    save(phrase)
  }

  /// One piece of work at a time. Its result is dropped when the person left meanwhile.
  private func run(_ body: @escaping @MainActor () async throws -> @MainActor () -> Void) async {
    guard !isWorking else { return }
    isWorking = true
    backupProblem = nil
    let task = Task {
      do {
        let finish = try await body()
        guard !Task.isCancelled else { return }
        isWorking = false
        finish()
      } catch {
        guard !Task.isCancelled else { return }
        isWorking = false
        backupProblem = error as? BackupProblem ?? .notVerified
      }
    }
    work = task
    await task.value
  }

  private func forgetFile() {
    work?.cancel()
    work = nil
    isWorking = false
    sealedFile = nil
    chosenFile = nil
    foundDate = nil
    password = ""
    repeatedPassword = ""
  }

  private func save(_ phrase: RecoveryPhrase) {
    do {
      try wallet.save(phrase, name: name)
      reset()
      step = .saved
    } catch {
      self.error = WalletError(error)
    }
  }

  /// For the next time the screen opens.
  public func close() {
    mode = .create
    name = ""
    reset()
  }

  /// Drops the words from memory as soon as they are no longer needed.
  public func reset() {
    forgetFile()
    phrase = nil
    phraseProblem = nil
    typedPhrase = ""
    answers = [:]
    error = nil
    step = .start
  }
}
