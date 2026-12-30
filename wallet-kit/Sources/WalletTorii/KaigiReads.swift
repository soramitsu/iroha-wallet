import Foundation
import WalletCore

extension ToriiReader {
  public func kaigiCall(_ id: String) async throws -> KaigiRecord {
    struct Answer: Decodable {
      let callId: String
      let title: String?
      let hostAccountId: String?
      let status: String
      let privacyMode: String
      let roomPolicy: String
      let createdAtMs: UInt64
      let scheduledStartMs: UInt64?
      let expiresAtMs: UInt64
    }
    let reply: HTTPReply
    do {
      reply = try await get(["v1", "kaigi", "calls", id])
    } catch WalletError.notOffered {
      throw WalletError.notFound
    }
    let call: Answer = try Self.json(reply)
    try require(call.callId == id && call.privacyMode == "transparent")
    return KaigiRecord(
      callID: id, title: call.title, hostID: try require(call.hostAccountId),
      status: try require(KaigiRecord.Status(rawValue: call.status)),
      isPublic: call.roomPolicy == "public", createdAt: Date(milliseconds: call.createdAtMs),
      startsAt: call.scheduledStartMs.map(Date.init(milliseconds:)),
      expiresAt: Date(milliseconds: call.expiresAtMs),
      metadata: try Self.exact(reply)["metadata"] ?? [:]
    )
  }

  /// Torii vouches for the call, the signer, the time and the hash of each message.
  /// A fault there fails the page; the rest is checked by the host, one by one.
  public func kaigiSignals(to callID: String, after cursor: String?) async throws
    -> Page<KaigiSignal>
  {
    let reply = try await get(
      ["v1", "kaigi", "calls", callID, "signals"], query: [("limit", "50"), ("cursor", cursor)],
      isSigned: true
    )
    let answer = try Self.exact(reply)
    let items = try require(answer["items"]?.array)
    let next = answer["next_cursor"]?.string
    try require(answer["has_more"] == .bool(next != nil))
    return Page(
      try items.map { item in
        let hash = try require(item["entrypoint_hash"]?.string)
        try require(item["call_id"] == .string(callID))
        try require(hash.count == 64 && Data(hexText: hash)?.hexText == hash)
        return KaigiSignal(
          transactionHash: hash, authority: try require(item["authority"]?.string),
          committedAt: try require(item["timestamp_ms"]?.number),
          kind: item["signal_kind"]?.string ?? "", hostID: item["host_account_id"]?.string,
          participantID: item["participant_account_id"]?.string,
          createdAt: item["created_at_ms"]?.number ?? .max, metadata: item["metadata"] ?? .null
        )
      },
      next: next
    )
  }
}
