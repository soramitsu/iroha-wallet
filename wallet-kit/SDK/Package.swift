// swift-tools-version: 6.0
import PackageDescription

// The live wallet service. IrohaSwift does not resolve without its native
// bridge, so run this through iroha/scripts/with_norito_simulator.sh (iOS
// simulator) or scripts/with-macos-bridge.sh (macOS), Debug only.
let package = Package(
  name: "WalletSDK",
  platforms: [.iOS(.v17), .macOS(.v14)],
  products: [.library(name: "WalletSDK", targets: ["WalletSDK"])],
  dependencies: [
    .package(path: ".."),
    .package(path: "../../iroha/IrohaSwift"),
    .package(path: "../Codec"),
  ],
  targets: [
    .target(
      name: "WalletSDK",
      dependencies: [
        .product(name: "WalletCore", package: "wallet-kit"),
        .product(name: "WalletTorii", package: "wallet-kit"),
        .product(name: "IrohaSwift", package: "IrohaSwift"),
        .product(name: "WalletCodec", package: "Codec"),
      ]
    ),
    .testTarget(
      name: "WalletSDKTests",
      dependencies: ["WalletSDK"],
      exclude: ["Resources/provenance-vectors.json"],
      resources: [
        .copy("Resources/account-vectors.json"), .copy("Resources/instruction-vectors.json"),
      ]
    ),
  ]
)
