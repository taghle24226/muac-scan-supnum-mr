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
    /// Incomplete assessment or age out of range: no WHO colour (Android ResultColor.NEUTRAL).
    static let neutral = Color(hex: 0x455A64)
    static let error = Color(hex: 0xB3261E)
}

import MuacCore

extension Brand {
    static func color(_ c: ResultColor) -> Color {
        switch c {
        case .red: return tapeRed
        case .yellow: return tapeYellow
        case .green: return tapeGreen
        case .neutral: return neutral
        }
    }
    /// Stored colour code (MeasurementRecord.color) to colour.
    static func color(code: String) -> Color {
        code == "RED" ? tapeRed : code == "YELLOW" ? tapeYellow : code == "GREEN" ? tapeGreen : neutral
    }
}

extension ResultColor {
    /// Code stored in the history and the CSV, as on Android (ResultColor.name).
    var code: String {
        switch self { case .red: return "RED"; case .yellow: return "YELLOW"; case .green: return "GREEN"; case .neutral: return "NEUTRAL" }
    }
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
