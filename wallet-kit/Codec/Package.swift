// swift-tools-version: 6.0
import PackageDescription

// Iroha's own encoder, behind the wallet's `InstructionCodec`. It resolves only after
// scripts/build-wallet-codec.sh has built the library for this platform.
let package = Package(
  name: "WalletCodec",
  platforms: [.iOS(.v17), .macOS(.v14)],
  products: [.library(name: "WalletCodec", targets: ["WalletCodec"])],
  dependencies: [
    .package(path: ".."),
    .package(path: "../../wallet-codec"),
  ],
  targets: [
    .target(
      name: "WalletCodec",
      dependencies: [
        .product(name: "WalletTorii", package: "wallet-kit"),
        .product(name: "IrohaWalletCodec", package: "wallet-codec"),
      ]
    ),
    .testTarget(name: "WalletCodecTests", dependencies: ["WalletCodec"]),
  ]
)
