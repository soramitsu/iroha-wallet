import CryptoKit
import Foundation
import Testing
import WalletSample

@testable import WalletCore

private let context = SampleContext.make()
private let guest = SampleData.people[1]

struct KaigiInviteTests {
  @Test func readsItsOwnLinkAndTheWebPage() throws {
    let invite = KaigiInvite.new()
    #expect(try KaigiInvite(" \(invite.link)\n") == invite)
    let query = try #require(invite.link.split(separator: "?").last)
    #expect(try KaigiInvite("https://wallet.example/#/kaigi?\(query)") == invite)
    #expect(try KaigiInvite("#/kaigi?\(query)") == invite)
    #expect(invite.callID.hasPrefix("kaigi.universal:kaigi-"))
    #expect(invite.callID.hasSuffix(invite.code))
  }

  @Test func refusesEverythingElse() {
    let secret = Data(repeating: 1, count: 24).base64URL
    let links = [
      "", "hello", "iroha://kaigi/join?call=kaigi.universal:a",
      "iroha://kaigi/join?call=kaigi.universal:a&secret=AAAA",
      "iroha://kaigi/join?call=kaigi:a&secret=\(secret)",
      "iroha://kaigi/join?call=kaigi.universal:a%20b&secret=\(secret)",
      "iroha://kaigi/join?call=kaigi.universal:a&secret=\(secret)&host=x",
      "iroha://kaigi/leave?call=kaigi.universal:a&secret=\(secret)",
      "iroha://me@kaigi/join?call=kaigi.universal:a&secret=\(secret)",
      "https://wallet.example/kaigi?call=kaigi.universal:a&secret=\(secret)",
    ]
    for link in links {
      #expect(throws: KaigiProblem.invalidInvite, "\(link)") { try KaigiInvite(link) }
    }
  }
}

struct KaigiMessageTests {
  private let host = KaigiHost(accountID: context.accountID)

  private func record(
    _ room: KaigiRoom, hostID: String? = nil, status: KaigiRecord.Status = .active
  ) -> KaigiRecord {
    KaigiRecord(
      callID: room.callID, title: room.title, hostID: hostID ?? context.accountID, status: status,
      isPublic: true, createdAt: .now, startsAt: nil, expiresAt: .now + 60, metadata: room.metadata
    )
  }

  private func room() throws -> KaigiRoom {
    try host.room(named: "Aoi", title: "Tea", startsAt: nil, offer: "v=0 offer")
  }

  private func signal(_ answer: KaigiAnswer, from authority: String = guest, at time: Int = 1)
    -> KaigiSignal
  {
    let created = answer.signal["createdAtMs"]?.number ?? 0
    return KaigiSignal(
      transactionHash: "a\(time)", authority: authority, committedAt: created + 5, kind: "answer",
      hostID: context.accountID, participantID: guest, createdAt: created, metadata: answer.signal
    )
  }

  @Test func carriesTheOfferAndTheAnswer() throws {
    let meeting = try KaigiMeeting(record(try room()), host.invite, now: .now)
    #expect(meeting.hostName == "Aoi")
    #expect(meeting.offer == "v=0 offer")
    let answer = try meeting.answer(from: guest, named: "Ｒen O.", sdp: "v=0 answer", now: .now)
    let read = try host.answer(in: signal(answer))
    #expect(read.name == "Ｒen O.")
    #expect(read.sdp == "v=0 answer")
    let written = String(decoding: try JSONEncoder().encode(answer.signal), as: UTF8.self)
    #expect(!written.contains("v=0") && !written.contains("Ren"))
  }

  @Test func opensOnlyTheHostsOwnCall() throws {
    let room = try room()
    let stranger = KaigiHost(accountID: context.accountID).invite
    #expect(throws: KaigiProblem.unreadable) {
      try KaigiMeeting(record(room), stranger, now: .now)
    }
    #expect(throws: (any Error).self) {
      try KaigiMeeting(record(room, hostID: guest), host.invite, now: .now)
    }
    #expect(throws: KaigiProblem.ended) {
      try KaigiMeeting(record(room, status: .ended), host.invite, now: .now)
    }
    #expect(throws: KaigiProblem.ended) {
      try KaigiMeeting(record(room), host.invite, now: .now + 61)
    }
  }

  @Test func refusesAnAnswerFromSomeoneElse() throws {
    let meeting = try KaigiMeeting(record(try room()), host.invite, now: .now)
    let answer = try meeting.answer(from: guest, named: "Ren", sdp: "v=0", now: .now)
    #expect(throws: KaigiProblem.unreadable) {
      try host.answer(in: signal(answer, from: SampleData.people[2]))
    }
    let other = KaigiHost(accountID: context.accountID)
    #expect(throws: (any Error).self) { try other.answer(in: signal(answer)) }
  }

  @Test func namesPeopleAsTheDesktopDoes() {
    #expect(KaigiMessages.participantID("  Aoi  Sato_2 ") == "aoi-sato-2")
    #expect(KaigiMessages.participantID("葵") == "participant")
  }
}

/// Media that does what a test says.
@MainActor
private final class FakeMedia: KaigiMedia {
  var onState: ((KaigiMediaState) -> Void)?
  var fault: KaigiProblem?
  private(set) var accepted: [String] = []
  private(set) var hangUps = 0

  private func answer(_ text: String) throws -> String {
    if let fault { throw fault }
    return text
  }
  func offer() async throws -> String { try answer("v=0 offer") }
  func answer(to offer: String) async throws -> String { try answer("answer to \(offer)") }
  func accept(_ answer: String) async throws { accepted.append(answer) }
  func setMicrophone(_ isOn: Bool) async throws { _ = try answer("") }
  func setCamera(_ isOn: Bool) async throws { _ = try answer("") }
  func flipCamera() async throws {}
  func hangUp() { hangUps += 1 }
}

@MainActor
struct KaigiModelTests {
  private let media = FakeMedia()

  private func make(_ driver: SampleDriver = SampleDriver()) async -> (
    KaigiModel, WalletModel, SampleCalls
  ) {
    let service = SampleService(driver: driver)
    let model = WalletModel(service: service, vault: SampleData.vault(), store: MemoryStore())
    await model.refresh()
    let kaigi = KaigiModel(
      model: model, engine: media, pause: { try? await Task.sleep(for: .milliseconds(5)) }
    )
    return (kaigi, model, service.calls)
  }

  private func until(_ condition: () -> Bool) async {
    for _ in 0..<1000 where !condition() { try? await Task.sleep(for: .milliseconds(5)) }
  }

  private func approve(_ model: WalletModel) async {
    await until { if case .review = model.action.phase { true } else { false } }
    await model.action.confirm()
  }

  @Test func hostsUntilATrueAnswerArrives() async throws {
    let (kaigi, model, calls) = await make()
    let me = try #require(model.context)
    let start = Task { await kaigi.start(as: "Aoi", title: "Tea", startsAt: nil, me) }
    await until { if case .review = model.action.phase { true } else { false } }
    guard case .review(let review, _) = model.action.phase,
      case .createCall(let room) = review.action
    else { return #expect(Bool(false), "no review") }
    #expect(kaigi.isHosting && kaigi.isOnStage)
    await model.action.confirm()
    await start.value
    guard case .waiting(let invite) = kaigi.phase else { return #expect(Bool(false), "not waiting") }

    let record = KaigiRecord(
      callID: room.callID, title: room.title, hostID: me.accountID, status: .active, isPublic: true,
      createdAt: .now, startsAt: nil, expiresAt: .now + 60, metadata: room.metadata
    )
    let answer = try KaigiMeeting(record, invite, now: .now)
      .answer(from: guest, named: "Ren", sdp: "v=0 answer", now: .now)
    let created = answer.signal["createdAtMs"]?.number ?? 0
    func signal(_ hash: String, _ metadata: JSONValue) -> KaigiSignal {
      KaigiSignal(
        transactionHash: hash, authority: guest, committedAt: created, kind: "answer",
        hostID: me.accountID, participantID: guest, createdAt: created, metadata: metadata
      )
    }
    calls.signals = [signal("1", ["note": "hello"]), signal("2", answer.signal)]
    await until { if case .inCall = kaigi.phase { true } else { false } }
    #expect(kaigi.phase == .inCall(with: "Ren"))
    #expect(media.accepted == ["v=0 answer"])

    let end = Task { await kaigi.hangUp() }
    await until { if case .review = model.action.phase { true } else { false } }
    #expect(kaigi.phase == .idle)
    guard case .review(let last, _) = model.action.phase else { return }
    #expect(last.action == .endCall(room.callID))
    model.action.close()
    await end.value
  }

  @Test func joinsOnlyWithBlockEvidence() async throws {
    for ending in [SampleDriver.Ending.finalized, .rejected] {
      let (kaigi, model, calls) = await make(SampleDriver(ending: ending))
      let me = try #require(model.context)
      let host = KaigiHost(accountID: guest)
      let room = try host.room(named: "Hana", title: nil, startsAt: nil, offer: "v=0 offer")
      calls.record = KaigiRecord(
        callID: room.callID, title: nil, hostID: guest, status: .active, isPublic: true,
        createdAt: .now, startsAt: nil, expiresAt: .now + 60, metadata: room.metadata
      )
      kaigi.offer(host.invite.link)
      await kaigi.open(me)
      guard case .invited(let meeting) = kaigi.phase else {
        return #expect(Bool(false), "not invited")
      }
      let join = Task { await kaigi.join(as: "Aoi", me) }
      await approve(model)
      if ending == .rejected { model.action.close() }
      await join.value
      #expect(kaigi.phase == (ending == .rejected ? .invited(meeting) : .inCall(with: "Hana")))
      #expect(!kaigi.isHosting)
    }
  }

  @Test func keepsTheInviteWhenTheDevicesAreRefused() async throws {
    let (kaigi, model, calls) = await make()
    let me = try #require(model.context)
    let host = KaigiHost(accountID: guest)
    let room = try host.room(named: "Hana", title: nil, startsAt: nil, offer: "v=0")
    calls.record = KaigiRecord(
      callID: room.callID, title: nil, hostID: guest, status: .active, isPublic: true,
      createdAt: .now, startsAt: nil, expiresAt: .now + 60, metadata: room.metadata
    )
    kaigi.offer(host.invite.link)
    await kaigi.open(me)
    media.fault = .media("NotAllowedError")
    await kaigi.join(as: "Aoi", me)
    guard case .invited = kaigi.phase else { return #expect(Bool(false), "the invite is gone") }
    #expect(kaigi.kaigiProblem == .media("NotAllowedError"))
    #expect(model.action.phase == nil)

    kaigi.offer("nonsense")
    await kaigi.open(me)
    #expect(kaigi.kaigiProblem == .invalidInvite)
    #expect(kaigi.phase == .idle)
  }
}
