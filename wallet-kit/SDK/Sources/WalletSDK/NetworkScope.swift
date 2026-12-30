import Darwin
import WalletCore

/// Iroha's native code reads an account ID for one network at a time, and takes MINAMOTO
/// unless it is told otherwise. IrohaSwift tells it for transactions but not for the
/// approval of a pairing, so the wallet opens the same scope around that call.
enum NetworkScope {
  private typealias Enter = @convention(c) (UInt16) -> UInt64
  private typealias Exit = @convention(c) (UInt64) -> Int32

  /// The scope belongs to one thread, so `body` cannot wait for anything.
  static func with<Value>(prefix: UInt16, _ body: () throws -> Value) throws -> Value {
    guard let enter = symbol("enter", as: Enter.self), let exit = symbol("exit", as: Exit.self) else {
      throw WalletError.notInThisApp
    }
    let token = enter(prefix)
    guard token != 0 else { throw WalletError.notInThisApp }
    let result = Result { try body() }
    guard exit(token) == 0 else { throw WalletError.notInThisApp }
    return try result.get()
  }

  private static func symbol<Function>(_ name: String, as type: Function.Type) -> Function? {
    let everywhere = UnsafeMutableRawPointer(bitPattern: -2)  // RTLD_DEFAULT
    return dlsym(everywhere, "connect_norito_chain_discriminant_scope_\(name)")
      .map { unsafeBitCast($0, to: type) }
  }
}
