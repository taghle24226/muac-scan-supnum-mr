import SwiftUI

/// MUAC-Scan visual identity, same as Android (ui/theme/Theme.kt): deep health green, warm sand background, white cards.
/// The three MUAC tape colours (red / yellow / green) are reserved for meaning: WHO classes, capture frame, tape motif.
/// Every text is at least 18 pt and every touch target at least 56 pt.
enum Brand {
    static let green = Color(hex: 0x0B5D3B)
    static let greenDark = Color(hex: 0x063D27)
    static let greenMid = Color(hex: 0x13804F)
    static let greenSoft = Color(hex: 0xDCEFE3)
    static let sand = Color(hex: 0xF7F3EA)
    static let sandDeep = Color(hex: 0xEDE5D3)
    static let saffron = Color(hex: 0xE8A33D)
    static let ink = Color(hex: 0x14181B)
    static let inkSoft = Color(hex: 0x3D454C)
    static let line = Color(hex: 0xD9D2C3)
    static let tapeRed = Color(hex: 0xC62828)
    static let tapeYellow = Color(hex: 0xF9B820)
    static let tapeGreen = Color(hex: 0x2E7D32)
    static let error = Color(hex: 0xB3261E)
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

enum Fonts {
    static let headline = Font.system(size: 28, weight: .heavy)
    static let title = Font.system(size: 22, weight: .bold)
    static let titleMedium = Font.system(size: 20, weight: .bold)
    static let body = Font.system(size: 20)
    static let bodyMedium = Font.system(size: 18)
    static let label = Font.system(size: 20, weight: .bold)
}
