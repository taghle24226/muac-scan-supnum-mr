// swift-tools-version:5.9
import PackageDescription

// Pure Swift port of android/core (no UIKit, no ARKit): builds and tests on macOS and Linux.
let package = Package(
    name: "MuacCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [.library(name: "MuacCore", targets: ["MuacCore"])],
    targets: [
        .target(name: "MuacCore"),
        .testTarget(name: "MuacCoreTests", dependencies: ["MuacCore"]),
    ]
)
