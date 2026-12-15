import Foundation
import AVFoundation
import UIKit
import MuacCore

/// Haptics: 1 pulse at the start of the capture, 2 at the end, 3 on failure.
final class Haptics {
    private let generator = UIImpactFeedbackGenerator(style: .heavy)

    func pulse(_ count: Int = 1) {
        generator.prepare()
        for i in 0..<count {
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(i) * 0.18) { [generator] in generator.impactOccurred() }
        }
    }
}

/// Spoken guidance. Recorded files `<prefix>_<message>.m4a` in the bundle are played when present (the Android .ogg files
/// are not readable by AVAudioPlayer: convert them, ios/README.md); otherwise the system voice reads the localized text,
/// fully offline when the voice is installed. Hassaniya is read by the Arabic voice, Pulaar/Soninke/Wolof by French.
final class GuidanceAudio: NSObject {
    private let synthesizer = AVSpeechSynthesizer()
    private var player: AVAudioPlayer?
    private let settings: SettingsStore

    init(settings: SettingsStore) {
        self.settings = settings
        super.init()
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: [.duckOthers])
    }

    /// File stem and string key of each guidance message (same names as Android: res/raw/<code>_<stem>.ogg).
    static func names(_ m: GuidanceMessage) -> (stem: String, key: String) {
        switch m {
        case .notTracking: return ("not_tracking", "guidance_not_tracking")
        case .moreLight: return ("more_light", "guidance_more_light")
        case .goToShade: return ("go_to_shade", "guidance_go_to_shade")
        case .showLeftArm: return ("show_left_arm", "guidance_show_left_arm")
        case .wrongArm: return ("wrong_arm", "guidance_wrong_arm")
        case .showElbow: return ("show_elbow", "guidance_show_elbow")
        case .showShoulder: return ("show_shoulder", "guidance_show_shoulder")
        case .uncoverArm: return ("uncover_arm", "guidance_uncover_arm")
        case .noDepth: return ("no_depth", "guidance_no_depth")
        case .showCard: return ("show_card", "guidance_show_card")
        case .moveCloser: return ("move_closer", "guidance_move_closer")
        case .moveBack: return ("move_back", "guidance_move_back")
        case .faceArm: return ("face_arm", "guidance_face_arm")
        case .holdStill: return ("hold_still", "guidance_hold_still")
        case .perfect: return ("perfect", "guidance_perfect")
        }
    }

    func speak(_ message: GuidanceMessage) {
        let n = Self.names(message)
        play(stem: n.stem, text: settings.t(n.key))
    }

    /// Result messages: result_normal, result_mam, result_sam, result_oedema.
    func speakResult(stem: String, text: String) { play(stem: stem, text: text) }

    private func play(stem: String, text: String) {
        let lang = settings.audioLanguage
        if let url = Bundle.main.url(forResource: "\(lang.prefix)_\(stem)", withExtension: "m4a"),
           let p = try? AVAudioPlayer(contentsOf: url) {
            synthesizer.stopSpeaking(at: .immediate)
            player = p
            p.play()
            return
        }
        player?.stop()
        synthesizer.stopSpeaking(at: .immediate)
        let u = AVSpeechUtterance(string: text)
        u.voice = AVSpeechSynthesisVoice(language: lang.ttsLanguage)
        u.rate = AVSpeechUtteranceDefaultSpeechRate * 0.92
        synthesizer.speak(u)
    }

    func stop() {
        synthesizer.stopSpeaking(at: .immediate)
        player?.stop()
    }
}
