// swift-tools-version: 5.9
import PackageDescription

/// Everything that needs no iPhone hardware, so it can be tested on any computer.
let package = Package(
    name: "WristlineKit",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [.library(name: "WristlineKit", targets: ["WristlineKit"])],
    targets: [
        .target(name: "WristlineKit"),
        .testTarget(name: "WristlineKitTests", dependencies: ["WristlineKit"]),
    ]
)
