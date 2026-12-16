import Foundation
import SwiftUI

enum UiLanguage: String, CaseIterable, Identifiable {
    case fr, ar
    var id: String { rawValue }
    var layoutDirection: LayoutDirection { self == .ar ? .rightToLeft : .leftToRight }
    /// Locale for dates and numbers shown in the app: the app language, never the phone's. Arabic keeps Latin digits,
    /// like the rest of the screens (measurements, ages).
    var formatLocale: Locale { Locale(identifier: self == .ar ? "ar@numbers=latn" : "fr_FR") }
}

/// Audio message languages. `prefix` is the audio file prefix shared with Android (docs/AUDIO_MESSAGES.md);
/// `ttsLanguage` is the system voice used until recorded files exist.
enum AudioLanguage: String, CaseIterable, Identifiable {
    case fr, ar, hassaniya, pulaar, soninke, wolof
    var id: String { rawValue }
    var prefix: String {
        switch self {
        case .fr: return "fr"
        case .ar: return "ar"
        case .hassaniya: return "mey"
        case .pulaar: return "fuc"
        case .soninke: return "snk"
        case .wolof: return "wo"
        }
    }
    /// Voice language when no recording exists: Hassaniya is read by the Arabic voice, the others by French.
    var ttsLanguage: String { self == .ar || self == .hassaniya ? "ar-SA" : "fr-FR" }
    /// French and Arabic have a phone voice; the local languages are read by it until their recordings exist.
    var hasPhoneVoice: Bool { self == .fr || self == .ar }
    var titleKey: String {
        switch self {
        case .fr: return "audio_fr"
        case .ar: return "audio_arabic"
        case .hassaniya: return "audio_hassaniya"
        case .pulaar: return "audio_pulaar"
        case .soninke: return "audio_soninke"
        case .wolof: return "audio_wolof"
        }
    }
}

/// standalone = EXPERIMENTAL ArUco card without ARKit; only chosen explicitly, never picked automatically.
enum ModePreference: String { case auto, card, standalone }

/// User settings (UserDefaults). Observed by every screen so the language switch is immediate.
final class SettingsStore: ObservableObject {
    private let d = UserDefaults.standard

    @Published var onboardingDone: Bool { didSet { d.set(onboardingDone, forKey: "onboarding_done") } }
    @Published var uiLanguage: UiLanguage { didSet { d.set(uiLanguage.rawValue, forKey: "ui_language") } }
    @Published var audioLanguage: AudioLanguage { didSet { d.set(audioLanguage.rawValue, forKey: "audio_language") } }
    @Published var mode: ModePreference { didSet { d.set(mode.rawValue, forKey: "mode") } }
    /// nil = not checked yet. Set from ARKit's sceneDepth support (LiDAR).
    @Published var depthSupported: Bool? {
        didSet { if let v = depthSupported { d.set(v, forKey: "depth_supported") } }
    }

    init() {
        onboardingDone = d.bool(forKey: "onboarding_done")
        let preferred = Locale.preferredLanguages.first?.hasPrefix("ar") == true ? UiLanguage.ar : UiLanguage.fr
        uiLanguage = d.string(forKey: "ui_language").flatMap(UiLanguage.init) ?? preferred
        audioLanguage = d.string(forKey: "audio_language").flatMap(AudioLanguage.init) ?? (preferred == .ar ? .ar : .fr)
        mode = d.string(forKey: "mode").flatMap(ModePreference.init) ?? .auto
        depthSupported = d.object(forKey: "depth_supported") as? Bool
    }

    /// Card mode forced by the user or because the phone has no depth sensor.
    var forceCard: Bool { mode == .card || depthSupported == false }

    /// Localized string in the in-app language (not the system one), with Android-style %1$s placeholders.
    func t(_ key: String, _ args: CVarArg...) -> String {
        let path = Bundle.main.path(forResource: uiLanguage.rawValue, ofType: "lproj")
        let bundle = path.flatMap(Bundle.init(path:)) ?? Bundle.main
        let format = bundle.localizedString(forKey: key, value: Bundle.main.localizedString(forKey: key, value: key, table: nil), table: nil)
        return args.isEmpty ? format : String(format: format, locale: Locale(identifier: uiLanguage.rawValue), arguments: args)
    }
}
