// swift-tools-version: 6.0
import PackageDescription

// The library that scripts/build-wallet-codec.sh builds from this folder's Rust.
let package = Package(
  name: "wallet-codec",
  platforms: [.iOS(.v17), .macOS(.v14)],
  products: [.library(name: "IrohaWalletCodec", targets: ["IrohaWalletCodec"])],
  targets: [
    .binaryTarget(name: "IrohaWalletCodec", path: "target/IrohaWalletCodec.xcframework")
  ]
)
