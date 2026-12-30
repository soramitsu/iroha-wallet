// swift-tools-version: 6.0
import PackageDescription

// Builds and tests with no Iroha SDK and no native bridge. The live service is
// the separate package in SDK/.
let package = Package(
  name: "WalletKit",
  defaultLocalization: "en",
  platforms: [.iOS(.v17), .macOS(.v14)],
  products: [
    .library(name: "WalletDesign", targets: ["WalletDesign"]),
    .library(name: "WalletCore", targets: ["WalletCore"]),
    .library(name: "WalletSample", targets: ["WalletSample"]),
    .library(name: "WalletTorii", targets: ["WalletTorii"]),
    .library(name: "WalletUI", targets: ["WalletUI"]),
  ],
  targets: [
    .target(
      name: "WalletDesign",
      resources: [.copy("Resources/Copy"), .copy("Resources/Fonts")]
    ),
    .target(
      name: "WalletCore",
      dependencies: ["WalletDesign"],
      resources: [.copy("Resources/bip39-english.txt")]
    ),
    .target(
      name: "WalletUI",
      dependencies: ["WalletDesign", "WalletCore"],
      resources: [.copy("Resources/kaigi-call.html")]
    ),
    // Reads what a Torii server answers. Signing stays in SDK/.
    .target(name: "WalletTorii", dependencies: ["WalletCore"]),
    // Made-up data. Only the sample apps and the tests link it.
    .target(name: "WalletSample", dependencies: ["WalletCore", "WalletUI"]),
    // Draws the app icons of ios/ and macos/: swift run draw-app-icons
    .executableTarget(name: "draw-app-icons", dependencies: ["WalletDesign"]),
    .testTarget(
      name: "WalletDesignTests",
      dependencies: ["WalletDesign"],
      resources: [.copy("Resources/kamon-vectors.json")]
    ),
    .testTarget(
      name: "WalletCoreTests",
      dependencies: ["WalletCore", "WalletSample"],
      resources: [
        .copy("Resources/account-vectors.json"), .copy("Resources/backup-vectors.json"),
      ]
    ),
    .testTarget(
      name: "WalletToriiTests",
      dependencies: ["WalletTorii"],
      resources: [.copy("Resources/governance-reads.json")]
    ),
    .testTarget(name: "WalletUITests", dependencies: ["WalletUI", "WalletSample"]),
  ]
)
