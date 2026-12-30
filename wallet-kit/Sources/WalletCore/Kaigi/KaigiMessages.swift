import CryptoKit
import Foundation

/// A call as the ledger holds it. The metadata holds the host's sealed offer.
public struct KaigiRecord: Sendable {
  public enum Status: String, Sendable { case active, expired, ended }

  public let callID: String
  public let title: String?
  public let hostID: String
  public let status: Status
  public let isPublic: Bool
  public let createdAt: Date
  public let startsAt: Date?
  public let expiresAt: Date
  public let metadata: JSONValue

  public init(
    callID: String, title: String?, hostID: String, status: Status, isPublic: Bool,
    createdAt: Date, startsAt: Date?, expiresAt: Date, metadata: JSONValue
  ) {
    self.callID = callID
    self.title = title
    self.hostID = hostID
    self.status = status
    self.isPublic = isPublic
    self.createdAt = createdAt
    self.startsAt = startsAt
    self.expiresAt = expiresAt
    self.metadata = metadata
  }
}

/// A call that this device opened with its invite.
public struct KaigiMeeting: Hashable, Sendable {
  public let invite: KaigiInvite
  public let title: String?
  public let hostID: String
  public let hostName: String
  public let startsAt: Date?
  public let expiresAt: Date
  let hostKey: Data
  /// The host's session description, for this device's own media engine.
  let offer: String

  init(_ record: KaigiRecord, _ invite: KaigiInvite, now: Date) throws {
    guard record.callID == invite.callID, record.isPublic else { throw KaigiProblem.unreadable }
    guard record.status == .active, record.expiresAt > now else { throw KaigiProblem.ended }
    let call = record.metadata["kaigi_call"]
    var plain = call?.object ?? [:]
    let box = plain.removeValue(forKey: "encryptedOffer")
    guard record.metadata.object?.count == 1, plain == KaigiMessages.callFields(invite) else {
      throw KaigiProblem.unreadable
    }
    let offer = try KaigiCrypto.open(box, secret: invite.secret)
    guard offer.object?.count == 8, offer["schema"] == .string(KaigiMessages.offerSchema),
      offer["callId"] == .string(invite.callID), offer["hostAccountId"] == .string(record.hostID),
      let name = offer["hostDisplayName"]?.string, KaigiMessages.name(name) == name,
      let key = offer["hostKaigiPublicKeyBase64Url"]?.string.flatMap(Data.init(base64URL:)),
      key.count == 32, let sdp = KaigiMessages.description(offer["description"], "offer")
    else { throw KaigiProblem.unreadable }
    self.invite = invite
    title = record.title
    hostID = record.hostID
    hostName = name
    startsAt = record.startsAt
    expiresAt = record.expiresAt
    hostKey = key
    self.offer = sdp
  }
}

/// What creating a call writes to the ledger.
public struct KaigiRoom: Hashable, Sendable {
  public let callID: String
  public let title: String?
  public let startsAt: UInt64
  /// Holds the sealed offer. Only people with the link can read it.
  public let metadata: JSONValue

  public var code: String { KaigiInvite.code(of: callID) }
}

/// What joining a call writes to the ledger.
public struct KaigiAnswer: Hashable, Sendable {
  public let meeting: KaigiMeeting
  /// Holds the sealed answer. Only the host can read it.
  public let signal: JSONValue
}

/// One message to a host, as Torii lists it. Anyone in the call wrote its metadata.
public struct KaigiSignal: Sendable {
  public let transactionHash: String
  /// The account that signed the transaction. The ledger vouches for this one.
  public let authority: String
  public let committedAt: UInt64
  public let kind: String
  public let hostID: String?
  public let participantID: String?
  public let createdAt: UInt64
  public let metadata: JSONValue

  public init(
    transactionHash: String, authority: String, committedAt: UInt64, kind: String,
    hostID: String?, participantID: String?, createdAt: UInt64, metadata: JSONValue
  ) {
    self.transactionHash = transactionHash
    self.authority = authority
    self.committedAt = committedAt
    self.kind = kind
    self.hostID = hostID
    self.participantID = participantID
    self.createdAt = createdAt
    self.metadata = metadata
  }
}

/// What a host keeps in memory while its call is open.
public struct KaigiHost: Sendable {
  public let invite: KaigiInvite
  let accountID: String
  let key = Curve25519.KeyAgreement.PrivateKey()

  /// A call that does not exist yet.
  public init(accountID: String) {
    invite = .new()
    self.accountID = accountID
  }

  public func room(
    named name: String, title: String?, startsAt: Date?, offer: String, now: Date = .now
  ) throws -> KaigiRoom {
    let created = now.milliseconds
    let sealed = try KaigiCrypto.seal(
      [
        "schema": .string(KaigiMessages.offerSchema), "callId": .string(invite.callID),
        "hostAccountId": .string(accountID), "hostDisplayName": .string(name),
        "hostParticipantId": .string(KaigiMessages.participantID(name)),
        "hostKaigiPublicKeyBase64Url": .string(key.publicKey.rawRepresentation.base64URL),
        "createdAtMs": .number(created), "description": ["type": "offer", "sdp": .string(offer)],
      ],
      secret: invite.secret
    )
    var call = KaigiMessages.callFields(invite)
    call["encryptedOffer"] = sealed
    return KaigiRoom(
      callID: invite.callID, title: title,
      startsAt: startsAt?.milliseconds ?? created,
      metadata: ["kaigi_call": .object(call)]
    )
  }

  /// The guest's name and session description. It throws for a message that is not a
  /// true answer to this call; the caller skips such a message.
  func answer(in signal: KaigiSignal) throws -> (name: String, sdp: String) {
    let guest = signal.authority
    var fields = signal.metadata.object ?? [:]
    let box = fields.removeValue(forKey: "encryptedSignal")
    guard signal.kind == "answer", signal.hostID == accountID, signal.participantID == guest,
      signal.createdAt <= signal.committedAt,
      fields == KaigiMessages.signalFields(
        invite.callID, hostID: accountID, guestID: guest, createdAt: signal.createdAt
      )
    else { throw KaigiProblem.unreadable }
    let answer = try KaigiCrypto.open(box, with: key)
    guard let name = answer["participantName"]?.string, KaigiMessages.name(name) == name,
      let participantID = answer["participantId"]?.string,
      KaigiMessages.participantID(participantID) == participantID,
      let sdp = KaigiMessages.description(answer["description"], "answer"),
      answer
        == KaigiMessages.answer(
          invite.callID, guestID: guest, name: name, participantID: participantID,
          createdAt: signal.createdAt, sdp: sdp
        )
    else { throw KaigiProblem.unreadable }
    return (name, sdp)
  }
}

extension KaigiMeeting {
  func answer(from accountID: String, named name: String, sdp: String, now: Date) throws
    -> KaigiAnswer
  {
    let created = now.milliseconds
    var signal = KaigiMessages.signalFields(
      invite.callID, hostID: hostID, guestID: accountID, createdAt: created
    )
    signal["encryptedSignal"] = try KaigiCrypto.seal(
      KaigiMessages.answer(
        invite.callID, guestID: accountID, name: name,
        participantID: KaigiMessages.participantID(name), createdAt: created, sdp: sdp
      ),
      to: hostKey
    )
    return KaigiAnswer(meeting: self, signal: .object(signal))
  }
}

/// The exact fields of each message, for writing one and for checking one.
enum KaigiMessages {
  static let offerSchema = "iroha-demo-kaigi-offer/v2"

  static func callFields(_ invite: KaigiInvite) -> [String: JSONValue] {
    [
      "schema": "iroha-demo-kaigi-call-metadata/v2", "meetingCode": .string(invite.code),
      "live": .bool(true), "privacyMode": "transparent", "peerIdentityReveal": "RevealAfterJoin",
    ]
  }

  static func signalFields(
    _ callID: String, hostID: String, guestID: String, createdAt: UInt64
  ) -> [String: JSONValue] {
    [
      "schema": "iroha-demo-kaigi-chain-signal/v1", "callId": .string(callID),
      "signalKind": "answer", "hostAccountId": .string(hostID),
      "participantAccountId": .string(guestID), "createdAtMs": .number(createdAt),
    ]
  }

  static func answer(
    _ callID: String, guestID: String, name: String, participantID: String, createdAt: UInt64,
    sdp: String
  ) -> JSONValue {
    [
      "schema": "iroha-demo-kaigi-answer/v1", "callId": .string(callID), "kind": "answer",
      "participantAccountId": .string(guestID), "participantId": .string(participantID),
      "participantName": .string(name), "walletIdentity": .string(guestID),
      "roomId": .string(callID), "createdAtMs": .number(createdAt),
      "description": ["type": "answer", "sdp": .string(sdp)],
    ]
  }

  static func description(_ value: JSONValue?, _ type: String) -> String? {
    guard value?.object?.count == 2, value?["type"] == .string(type),
      let sdp = value?["sdp"]?.string, !sdp.allSatisfy(\.isWhitespace)
    else { return nil }
    return sdp
  }

  /// The form in which every app writes a name.
  static func name(_ text: String) -> String? {
    let name = text.trimmingCharacters(in: .whitespacesAndNewlines).precomposedStringWithCanonicalMapping
    return name.isEmpty ? nil : name
  }

  /// Lowercase words of plain letters and digits with single hyphens between them.
  static func participantID(_ name: String) -> String {
    let kept = name.lowercased().compactMap { character -> Character? in
      if character.isASCII, character.isLetter || character.isNumber { return character }
      return character == "-" || character == "_" || character.isWhitespace ? "-" : nil
    }
    let id = kept.split(separator: "-").map { String($0) }.joined(separator: "-")
    return id.isEmpty ? "participant" : id
  }

}
