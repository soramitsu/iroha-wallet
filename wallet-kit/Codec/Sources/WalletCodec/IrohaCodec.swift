import Foundation
import IrohaWalletCodec
import WalletTorii

/// Iroha's own encoder, the same code as in the desktop wallet. No key or phrase
/// ever goes in.
public struct IrohaCodec: InstructionCodec {
  public init() {}

  public func answer(_ request: Data) throws -> Data {
    var count = 0
    let answer = request.withUnsafeBytes { bytes in
      iroha_wallet_codec_call(
        bytes.baseAddress?.assumingMemoryBound(to: UInt8.self), bytes.count, &count
      )
    }
    guard let answer else { throw InstructionCodecError(reason: "No answer") }
    defer { iroha_wallet_codec_free(answer, count) }
    return Data(bytes: answer, count: count)
  }
}
