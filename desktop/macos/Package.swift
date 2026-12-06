// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "FamSoundMac",
    platforms: [
        .macOS(.v13)
    ],
    products: [
        .executable(name: "FamSoundMac", targets: ["FamSoundMac"])
    ],
    targets: [
        .executableTarget(
            name: "FamSoundMac",
            path: "Sources/FamSoundMac"
        )
    ]
)
