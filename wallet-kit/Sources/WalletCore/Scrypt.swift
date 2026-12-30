import CommonCrypto
import Foundation

/// scrypt from RFC 7914. The system has only PBKDF2, which one graphics card can guess
/// far faster. The inner loops use pointers and `while`, so a debug build is usable too.
enum Scrypt {
  /// `n` is a power of two. Needs `128 * n * r` bytes of memory while it runs.
  static func key(
    password: Data, salt: Data, n: Int, r: Int, p: Int, length: Int
  ) throws -> Data {
    precondition(n > 1 && n.nonzeroBitCount == 1 && r > 0 && p > 0)
    let words = 32 * r
    var blocks = try pbkdf2(password, salt, length: p * words * 4)
    defer { blocks.resetBytes(in: 0..<blocks.count) }

    let memory = UnsafeMutablePointer<UInt32>.allocate(capacity: (n + 2) * words)
    memory.initialize(repeating: 0, count: (n + 2) * words)
    defer {
      _ = memset_s(memory, (n + 2) * words * 4, 0, (n + 2) * words * 4)
      memory.deallocate()
    }
    for block in 0..<p {
      let range = (block * words * 4)..<((block + 1) * words * 4)
      _ = blocks.withUnsafeBytes { memcpy(memory, $0.baseAddress! + range.lowerBound, range.count) }
      try mix(memory, table: memory + 2 * words, n: n, r: r)
      _ = blocks.withUnsafeMutableBytes { memcpy($0.baseAddress! + range.lowerBound, memory, range.count) }
    }
    return try pbkdf2(password, blocks, length: length)
  }

  private static func pbkdf2(_ password: Data, _ salt: Data, length: Int) throws -> Data {
    var key = Data(count: length)
    let status = key.withUnsafeMutableBytes { key in
      password.withUnsafeBytes { password in
        salt.withUnsafeBytes { salt in
          CCKeyDerivationPBKDF(
            CCPBKDFAlgorithm(kCCPBKDF2), password.bindMemory(to: CChar.self).baseAddress,
            password.count, salt.bindMemory(to: UInt8.self).baseAddress, salt.count,
            CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), 1,
            key.bindMemory(to: UInt8.self).baseAddress, key.count
          )
        }
      }
    }
    guard status == kCCSuccess else { throw WalletError.vault(.failed) }
    return key
  }

  /// scryptROMix. `block` has room for a second block behind it.
  private static func mix(
    _ block: UnsafeMutablePointer<UInt32>, table: UnsafeMutablePointer<UInt32>, n: Int, r: Int
  ) throws {
    let words = 32 * r
    let next = block + words
    var index = 0
    while index < n {
      if index & 1023 == 0 { try Task.checkCancellation() }
      (table + index * words).update(from: block, count: words)
      mixBlock(block, into: next, r: r)
      block.update(from: next, count: words)
      index += 1
    }
    index = 0
    while index < n {
      if index & 1023 == 0 { try Task.checkCancellation() }
      let row = table + (Int(block[words - 16]) & (n - 1)) * words
      var word = 0
      while word < words {
        block[word] ^= row[word]
        word += 1
      }
      mixBlock(block, into: next, r: r)
      block.update(from: next, count: words)
      index += 1
    }
  }

  /// scryptBlockMix.
  private static func mixBlock(
    _ input: UnsafeMutablePointer<UInt32>, into output: UnsafeMutablePointer<UInt32>, r: Int
  ) {
    var previous = input + 16 * (2 * r - 1)
    var index = 0
    while index < 2 * r {
      // Even results come first, then the odd ones.
      let target = output + 16 * (index / 2 + (index & 1) * r)
      salsa(previous, input + 16 * index, target)
      previous = target
      index += 1
    }
  }

  /// Salsa20/8 of `left ^ right`, written out because a debug build is slow at loops.
  private static func salsa(  // swiftlint:disable:this function_body_length
    _ left: UnsafeMutablePointer<UInt32>, _ right: UnsafeMutablePointer<UInt32>,
    _ output: UnsafeMutablePointer<UInt32>
  ) {
    let i0 = left[0] ^ right[0]
    let i1 = left[1] ^ right[1]
    let i2 = left[2] ^ right[2]
    let i3 = left[3] ^ right[3]
    let i4 = left[4] ^ right[4]
    let i5 = left[5] ^ right[5]
    let i6 = left[6] ^ right[6]
    let i7 = left[7] ^ right[7]
    let i8 = left[8] ^ right[8]
    let i9 = left[9] ^ right[9]
    let i10 = left[10] ^ right[10]
    let i11 = left[11] ^ right[11]
    let i12 = left[12] ^ right[12]
    let i13 = left[13] ^ right[13]
    let i14 = left[14] ^ right[14]
    let i15 = left[15] ^ right[15]
    var (x0, x1, x2, x3) = (i0, i1, i2, i3)
    var (x4, x5, x6, x7) = (i4, i5, i6, i7)
    var (x8, x9, x10, x11) = (i8, i9, i10, i11)
    var (x12, x13, x14, x15) = (i12, i13, i14, i15)
    var sum: UInt32 = 0
    var round = 0
    while round < 4 {
      sum = x0 &+ x12
      x4 ^= sum &<< 7 | sum &>> 25
      sum = x4 &+ x0
      x8 ^= sum &<< 9 | sum &>> 23
      sum = x8 &+ x4
      x12 ^= sum &<< 13 | sum &>> 19
      sum = x12 &+ x8
      x0 ^= sum &<< 18 | sum &>> 14
      sum = x5 &+ x1
      x9 ^= sum &<< 7 | sum &>> 25
      sum = x9 &+ x5
      x13 ^= sum &<< 9 | sum &>> 23
      sum = x13 &+ x9
      x1 ^= sum &<< 13 | sum &>> 19
      sum = x1 &+ x13
      x5 ^= sum &<< 18 | sum &>> 14
      sum = x10 &+ x6
      x14 ^= sum &<< 7 | sum &>> 25
      sum = x14 &+ x10
      x2 ^= sum &<< 9 | sum &>> 23
      sum = x2 &+ x14
      x6 ^= sum &<< 13 | sum &>> 19
      sum = x6 &+ x2
      x10 ^= sum &<< 18 | sum &>> 14
      sum = x15 &+ x11
      x3 ^= sum &<< 7 | sum &>> 25
      sum = x3 &+ x15
      x7 ^= sum &<< 9 | sum &>> 23
      sum = x7 &+ x3
      x11 ^= sum &<< 13 | sum &>> 19
      sum = x11 &+ x7
      x15 ^= sum &<< 18 | sum &>> 14
      sum = x0 &+ x3
      x1 ^= sum &<< 7 | sum &>> 25
      sum = x1 &+ x0
      x2 ^= sum &<< 9 | sum &>> 23
      sum = x2 &+ x1
      x3 ^= sum &<< 13 | sum &>> 19
      sum = x3 &+ x2
      x0 ^= sum &<< 18 | sum &>> 14
      sum = x5 &+ x4
      x6 ^= sum &<< 7 | sum &>> 25
      sum = x6 &+ x5
      x7 ^= sum &<< 9 | sum &>> 23
      sum = x7 &+ x6
      x4 ^= sum &<< 13 | sum &>> 19
      sum = x4 &+ x7
      x5 ^= sum &<< 18 | sum &>> 14
      sum = x10 &+ x9
      x11 ^= sum &<< 7 | sum &>> 25
      sum = x11 &+ x10
      x8 ^= sum &<< 9 | sum &>> 23
      sum = x8 &+ x11
      x9 ^= sum &<< 13 | sum &>> 19
      sum = x9 &+ x8
      x10 ^= sum &<< 18 | sum &>> 14
      sum = x15 &+ x14
      x12 ^= sum &<< 7 | sum &>> 25
      sum = x12 &+ x15
      x13 ^= sum &<< 9 | sum &>> 23
      sum = x13 &+ x12
      x14 ^= sum &<< 13 | sum &>> 19
      sum = x14 &+ x13
      x15 ^= sum &<< 18 | sum &>> 14
      round += 1
    }
    output[0] = x0 &+ i0
    output[1] = x1 &+ i1
    output[2] = x2 &+ i2
    output[3] = x3 &+ i3
    output[4] = x4 &+ i4
    output[5] = x5 &+ i5
    output[6] = x6 &+ i6
    output[7] = x7 &+ i7
    output[8] = x8 &+ i8
    output[9] = x9 &+ i9
    output[10] = x10 &+ i10
    output[11] = x11 &+ i11
    output[12] = x12 &+ i12
    output[13] = x13 &+ i13
    output[14] = x14 &+ i14
    output[15] = x15 &+ i15
  }
}
