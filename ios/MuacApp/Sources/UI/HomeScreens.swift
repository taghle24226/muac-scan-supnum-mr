import SwiftUI
import UIKit
import MuacCore

// MARK: E0 - onboarding, languages, compatibility

struct OnboardingScreen: View {
    @EnvironmentObject var s: SettingsStore
    @State private var page = 0

    private let intros: [(String, String, String)] = [
        ("hand.raised.fill", "intro1_title", "intro1_text"),
        ("arrow.triangle.2.circlepath", "intro2_title", "intro2_text"),
        ("checkmark.seal.fill", "intro3_title", "intro3_text"),
    ]

    var body: some View {
        VStack(spacing: 0) {
            HeroHeader(title: s.t("onboarding_welcome"), subtitle: s.t("home_subtitle"), symbol: "figure.arms.open") {
                HStack(spacing: 8) {
                    ForEach(0..<intros.count, id: \.self) { i in
                        Capsule().fill(Color.white.opacity(i == page ? 1 : 0.4)).frame(width: i == page ? 30 : 10, height: 10)
                    }
                }
            }
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Card {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(s.t("settings_ui_language")).font(Fonts.title)
                            HStack { ForEach(UiLanguage.allCases) { l in
                                ChoiceChip(title: l == .fr ? "Français" : "العربية", selected: s.uiLanguage == l) { s.uiLanguage = l }
                            } }
                        }
                    }
                    AudioLanguageCard()
                    TabView(selection: $page) {
                        ForEach(0..<intros.count, id: \.self) { i in
                            Card {
                                VStack(alignment: .leading, spacing: 8) {
                                    Image(systemName: intros[i].0).font(.system(size: 34)).foregroundColor(Brand.green)
                                    Text(s.t(intros[i].1)).font(Fonts.title)
                                    Text(s.t(intros[i].2)).font(Fonts.body).foregroundColor(Brand.inkSoft)
                                }
                            }.tag(i).padding(.bottom, 24)
                        }
                    }.tabViewStyle(.page(indexDisplayMode: .never)).frame(height: 230)
                    CompatibilityCard()
                }.padding(20)
            }
            VStack {
                PrimaryButton(title: s.t("onboarding_start")) { s.onboardingDone = true }
            }.padding(20).background(Brand.sand)
        }
        .background(Brand.sand.ignoresSafeArea())
    }
}

struct AudioLanguageCard: View {
    @EnvironmentObject var s: SettingsStore
    @EnvironmentObject var model: AppModel
    var body: some View {
        Card {
            VStack(alignment: .leading, spacing: 10) {
                Text(s.t("settings_audio_language")).font(Fonts.title)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 120), spacing: 8)], alignment: .leading, spacing: 8) {
                    ForEach(AudioLanguage.allCases) { l in
                        ChoiceChip(title: s.t(l.titleKey), selected: s.audioLanguage == l) { s.audioLanguage = l }
                    }
                }
                VoiceCheck()
            }
        }
    }
}

/// Voice check for the chosen audio language (Android VoiceCheck): "Test the voice", and a clear warning when the
/// phone has no voice for it, or when the local language is read by the French / Arabic voice until recordings exist.
struct VoiceCheck: View {
    @EnvironmentObject var s: SettingsStore
    @EnvironmentObject var model: AppModel
    @Environment(\.scenePhase) private var phase
    @State private var refresh = 0   // re-read after coming back from the Settings app

    var body: some View {
        let lang = s.audioLanguage
        let fallbackName = s.t(lang.ttsLanguage.hasPrefix("ar") ? "voice_lang_ar" : "voice_lang_fr")
        VStack(alignment: .leading, spacing: 10) {
            SecondaryButton(title: "🔊 " + s.t("voice_test")) { model.audio.speak(.perfect) }
            switch GuidanceAudio.status(lang) {
            case .recorded:
                Text(s.t("voice_recorded")).font(Fonts.bodyMedium).foregroundColor(Brand.greenDark)
            case .ready:
                Text(lang.hasPhoneVoice ? s.t("voice_ready") : s.t("voice_fallback", s.t(lang.titleKey), fallbackName))
                    .font(Fonts.bodyMedium).foregroundColor(lang.hasPhoneVoice ? Brand.greenDark : Brand.inkSoft)
            case .missing:
                Text(s.t("voice_missing", fallbackName)).font(Fonts.bodyMedium).foregroundColor(Brand.error)
                // iOS has no public link to the voice list: this opens Settings (Accessibility > Spoken Content > Voices).
                SecondaryButton(title: s.t("voice_install")) {
                    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                }
            }
        }
        .id(refresh)
        .onChange(of: phase) { if $0 == .active { refresh += 1 } }
    }
}

/// Phone compatibility: ARKit tracking is mandatory; the depth sensor (LiDAR) decides between depth and card mode.
struct CompatibilityCard: View {
    @EnvironmentObject var s: SettingsStore
    var body: some View {
        let supported = ArSupport.worldTrackingSupported
        let depth = ArSupport.depthSupported
        Card {
            VStack(alignment: .leading, spacing: 8) {
                Text(s.t("compat_title")).font(Fonts.title)
                Text(!supported ? s.t("compat_not_supported") : depth ? s.t("compat_depth_ok") : s.t("compat_no_depth"))
                    .font(Fonts.body).foregroundColor(Brand.inkSoft)
            }
        }
        .onAppear { s.depthSupported = supported && depth }
    }
}

// MARK: E1 - home

struct HomeScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        VStack(spacing: 0) {
            HeroHeader(title: "MUAC-Scan", subtitle: s.t("home_subtitle"), symbol: "figure.arms.open") {
                Pill(text: s.t("offline_ok"), symbol: "checkmark.circle")
            }
            ScrollView {
                VStack(spacing: 16) {
                    ActionTile(symbol: "ruler", title: s.t("home_new_measurement"), subtitle: s.t("home_new_measurement_sub"), primary: true) { model.go(.measure) }
                    ActionTile(symbol: "clock.arrow.circlepath", title: s.t("home_history"), subtitle: s.t("home_history_sub")) { model.go(.history) }
                    ActionTile(symbol: "gearshape.fill", title: s.t("home_settings"), subtitle: s.t("home_settings_sub")) { model.go(.settings) }
                    Card {
                        Label(modeText, systemImage: "arrow.left.and.right").font(Fonts.bodyMedium).foregroundColor(Brand.greenDark)
                    }
                    Text(s.t("disclaimer")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                }.padding(20)
            }
        }
        .background(Brand.sand.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }

    private var modeText: String {
        s.mode == .standalone ? s.t("home_mode_standalone") : s.forceCard ? s.t("home_mode_card") : s.depthSupported == true ? s.t("home_mode_arcore") : s.t("home_mode_unknown")
    }
}

// MARK: E9 - settings, about, tools

struct SettingsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        Screen(title: s.t("home_settings"), onBack: { model.back() }, backLabel: s.t("back"), symbol: "gearshape.fill") {
            Card {
                VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("settings_ui_language")).font(Fonts.title)
                    HStack { ForEach(UiLanguage.allCases) { l in
                        ChoiceChip(title: l == .fr ? "Français" : "العربية", selected: s.uiLanguage == l) { s.uiLanguage = l }
                    } }
                }
            }
            AudioLanguageCard()
            Card {
                VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("settings_mode")).font(Fonts.title)
                    HStack {
                        ChoiceChip(title: s.t("settings_mode_auto"), selected: s.mode == .auto) { s.mode = .auto }
                        ChoiceChip(title: s.t("settings_mode_card"), selected: s.mode == .card) { s.mode = .card }
                    }
                    // The experimental mode is offered only when this iPhone really can use it.
                    let modes = ModeTexts.detect()
                    if modes.first(where: { $0.mode == .standaloneAruco })?.available == true || s.mode == .standalone {
                        ChoiceChip(title: s.t("settings_mode_standalone"), selected: s.mode == .standalone) { s.mode = .standalone }
                        Text(s.t("mode_standalone_warning")).font(Fonts.bodyMedium).foregroundColor(Brand.error)
                    }
                    Text(s.t("settings_modes_title")).font(Fonts.titleMedium)
                    ForEach(modes, id: \.mode) { o in
                        Text(s.t(ModeTexts.nameKey(o.mode)) + " — " + (o.available ? s.t("mode_available")
                            : s.t("mode_unavailable", o.reasons.map { s.t(ModeTexts.reasonKey($0)) }.joined(separator: " "))))
                            .font(Fonts.bodyMedium).foregroundColor(o.available ? Brand.green : Brand.inkSoft)
                            .accessibilityIdentifier("mode_" + o.mode.rawValue)
                    }
                    Text(s.depthSupported == true ? s.t("settings_depth_yes") : s.depthSupported == false ? s.t("settings_depth_no") : s.t("settings_depth_unknown"))
                        .font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                }
            }
            ActionTile(symbol: "lock.doc.fill", title: s.t("research_title"), subtitle: s.t("settings_research_sub")) { model.go(.research) }
            ActionTile(symbol: "info.circle.fill", title: s.t("about_title"), subtitle: s.t("about_supnum")) { model.go(.about) }
            ActionTile(symbol: "wrench.and.screwdriver.fill", title: s.t("menu_phase1_tools"), subtitle: s.t("tools_sub")) { model.go(.tools) }
        }
    }
}

struct AboutScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    var body: some View {
        Screen(title: s.t("about_title"), onBack: { model.back() }, backLabel: s.t("back"), symbol: "info.circle.fill") {
            Card {
                VStack(alignment: .leading, spacing: 8) {
                    Text("MUAC-Scan " + model.appVersion).font(Fonts.title)
                    Text(s.t("about_supnum")).font(Fonts.body)
                    Text(s.t("disclaimer")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                }
            }
            Card {
                VStack(alignment: .leading, spacing: 8) {
                    Text(s.t("about_licences")).font(Fonts.title)
                    Text(s.t("about_app_licence")).font(Fonts.body)
                    Text("MobileSAM (Apache 2.0) · ONNX Runtime (MIT) · MediaPipe (Apache 2.0) · Apple Vision / ARKit").font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                }
            }
        }
    }
}

struct ToolsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    var body: some View {
        Screen(title: s.t("menu_phase1_tools"), subtitle: s.t("tools_sub"), onBack: { model.back() }, backLabel: s.t("back"), symbol: "wrench.and.screwdriver.fill") {
            ActionTile(symbol: "play.circle.fill", title: s.t("tools_simulate"), subtitle: s.t("tools_simulate_sub"), primary: true) { model.go(.simulate) }
            ToolTile(symbol: "ruler", title: s.t("menu_distance")) { model.go(.distance) }
            ToolTile(symbol: "cylinder", title: s.t("menu_object_test")) { model.go(.objectTest) }
            ToolTile(symbol: "camera.viewfinder", title: s.t("menu_capture")) { model.go(.capture) }
            ToolTile(symbol: "rectangle.portrait", title: s.t("menu_capture_card")) { model.go(.captureCard) }
            ActionTile(symbol: "cpu", title: s.t("tools_models"), subtitle: s.t("tools_models_sub")) { model.go(.models) }
        }
    }
}

/// Tool tile without subtitle (Android ActionTile with a null subtitle).
struct ToolTile: View {
    let symbol: String
    let title: String
    let action: () -> Void
    @Environment(\.layoutDirection) private var direction
    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: symbol).font(.system(size: 26)).foregroundColor(Brand.green)
                    .frame(width: 56, height: 56).background(Circle().fill(Brand.greenSoft))
                Text(title).font(Fonts.title).foregroundColor(Brand.ink).multilineTextAlignment(.leading)
                Spacer(minLength: 4)
                Image(systemName: direction == .rightToLeft ? "chevron.left" : "chevron.right").foregroundColor(Brand.inkSoft)
            }
            .padding(16).frame(minHeight: 80).frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: 24).fill(Color.white))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(Brand.line, lineWidth: 1))
        }.buttonStyle(.plain)
    }
}

/// Simulated measurement (team tools): pick a synthetic arm, then the real flow runs (form with consent, research
/// consent when the mode is on, instructions, calculation, oedema, result, history), as on Android.
struct SimulationScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var picked: SimulatedMeasurement.Case?
    @State private var run = 0

    var body: some View {
        if let picked {
            MeasurementFlow(simulate: picked, onExit: { self.picked = nil; model.back() }).id(run)
        } else {
            Screen(title: s.t("simulate_title"), onBack: { model.back() }, backLabel: s.t("back"), symbol: "play.circle.fill") {
                Text(s.t("simulate_explain")).font(Fonts.body)
                ForEach(SimulatedMeasurement.Case.allCases) { c in
                    PrimaryButton(title: s.t(c.titleKey)) { run += 1; picked = c }
                }
            }
        }
    }
}

/// Research mode (Android ResearchScreen): PIN creation / unlock, on/off switch, export of all sessions.
struct ResearchScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var pin = ""
    @State private var pin2 = ""
    @State private var unlocked = false
    @State private var wrongPin = false
    @State private var hasPin = false
    @State private var count = 0
    @State private var enabled = false
    @State private var exportError: String?
    @State private var shareItem: SharedFile?

    var body: some View {
        let store = model.research
        Screen(title: s.t("research_title"), subtitle: s.t("settings_research_sub"), onBack: { model.back() }, backLabel: s.t("back"),
               symbol: "lock.doc.fill") {
            Card { Text(s.t("research_explain")).font(Fonts.body) }
            if !hasPin {
                Card { VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("research_set_pin")).font(Fonts.titleMedium)
                    PinField(title: s.t("research_new_pin"), text: $pin)
                    PinField(title: s.t("research_confirm_pin"), text: $pin2)
                    PrimaryButton(title: s.t("research_set_pin"), enabled: PinHasher.isValidPin(pin) && pin == pin2) {
                        if store.setPin(pin) { hasPin = true; unlocked = true }
                    }
                } }
            } else if !unlocked {
                Card { VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("research_unlock")).font(Fonts.titleMedium)
                    PinField(title: s.t("research_pin"), text: Binding(get: { pin }, set: { pin = $0; wrongPin = false }))
                    PrimaryButton(title: s.t("research_unlock"), enabled: PinHasher.isValidPin(pin)) {
                        if store.checkPin(pin) { unlocked = true } else { wrongPin = true }
                    }
                    if wrongPin { Text(s.t("research_wrong_pin")).font(Fonts.bodyMedium).foregroundColor(Brand.error) }
                } }
            } else {
                Card { VStack(alignment: .leading, spacing: 10) {
                    Toggle(isOn: Binding(get: { enabled }, set: { if store.setEnabled($0, pin: pin) { enabled = $0 } })) {
                        Text(s.t(enabled ? "research_on" : "research_off")).font(Fonts.titleMedium)
                    }.tint(Brand.green).frame(minHeight: 56)
                    Text(s.t("research_count", count)).font(Fonts.body)
                } }
                PrimaryButton(title: s.t("research_export_all"), enabled: count > 0) {
                    exportError = nil
                    do {
                        if let url = try store.export(pin: pin) { shareItem = SharedFile(url: url) } else { exportError = "research_wrong_pin" }
                    } catch { exportError = "export_failed" }
                }
                if let e = exportError { Text(s.t(e)).font(Fonts.bodyMedium).foregroundColor(Brand.error) }
            }
        }
        .onAppear { hasPin = store.hasPin; count = store.sessionCount(); enabled = store.enabled }
        .onDisappear { store.clearExports() }
        .sheet(item: $shareItem) { ShareSheet(url: $0.url) }
    }
}

// MARK: E8 - history

struct HistoryScreen: View {
    @EnvironmentObject var model: AppModel
    var body: some View { HistoryContent(store: model.store) }
}

struct HistoryContent: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @ObservedObject var store: SecureStore
    @State private var filter: String?
    @State private var shareItem: SharedFile?
    @State private var exportFailed = false

    private var rows: [MeasurementRecord] { store.records.filter { filter == nil || $0.color == filter } }

    var body: some View {
        Screen(title: s.t("history_title", store.records.count), onBack: { model.back() }, backLabel: s.t("back"), symbol: "clock.arrow.circlepath") {
            // Counters by WHO colour, as on Android; tapping one filters the list. Chips never shrink or truncate:
            // when the NEUTRAL counter makes the row too wide, "All" goes on its own line above the counters.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) { allChip; colorChips }
                VStack(alignment: .leading, spacing: 8) { allChip; HStack(spacing: 8) { colorChips } }
            }
            if rows.isEmpty {
                Text(s.t("history_empty")).font(Fonts.body).foregroundColor(Brand.inkSoft)
            }
            ForEach(rows, id: \.id) { r in
                Card {
                    HStack(spacing: 12) {
                        Circle().fill(color(r.color)).frame(width: 18, height: 18)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(s.t("muac_mm_value", r.correctedMuacMm)).font(Fonts.title)
                            if r.nutritionClass == NutritionClass.incomplete.rawValue { Text(s.t("result_incomplete")).font(Fonts.bodyMedium) }
                            if r.nutritionClass == NutritionClass.outOfRange.rawValue { Text(s.t("result_out_of_range")).font(Fonts.bodyMedium) }
                            Text(s.t("history_row", Self.dateText(r.timestampMs, s.uiLanguage.formatLocale), r.ageMonths, r.sex == .f ? "♀" : "♂")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                            if let t = r.tapeMuacMm { Text(s.t("history_tape", t)).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft) }
                        }
                    }
                }
            }
            if !rows.isEmpty {
                PrimaryButton(title: s.t("history_export")) {
                    do { shareItem = SharedFile(url: try exportFile()); exportFailed = false } catch { exportFailed = true }
                }
                if exportFailed { Text(s.t("export_failed")).font(Fonts.bodyMedium).foregroundColor(Brand.error) }
            }
        }
        .sheet(item: $shareItem) { ShareSheet(url: $0.url) }
    }

    private func color(_ c: String) -> Color { Brand.color(code: c) }

    private var allChip: some View {
        ChoiceChip(title: s.t("history_all"), selected: filter == nil) { filter = nil }.fixedSize()
    }

    /// NEUTRAL (incomplete, age out of range) only when present.
    private var colorChips: some View {
        ForEach(["RED", "YELLOW", "GREEN", "NEUTRAL"].filter { $0 != "NEUTRAL" || store.records.contains { $0.color == "NEUTRAL" } },
                id: \.self) { c in
            CountChip(color: color(c), count: store.records.filter { $0.color == c }.count, selected: filter == c,
                      label: s.t(c == "RED" ? "result_sam" : c == "YELLOW" ? "result_mam" : c == "GREEN" ? "result_normal" : "result_incomplete")) {
                filter = filter == c ? nil : c
            }.fixedSize()
        }
    }

    /// Same as Android (DateFormat MEDIUM date, SHORT time), in the app language rather than the phone's.
    private static func dateText(_ ms: Int64, _ locale: Locale) -> String {
        let f = DateFormatter(); f.locale = locale; f.dateStyle = .medium; f.timeStyle = .short
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    /// CSV in the temporary folder, shared with the iOS share sheet (AirDrop, Files, Mail...): works without Internet.
    /// A write error is shown (export_failed) instead of sharing an empty or stale file.
    private func exportFile() throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("muac_historique.csv")
        try store.csv().write(to: url, atomically: true, encoding: .utf8)
        return url
    }
}

/// History filter: a WHO colour and how many measurements have it (Android `Counter`).
struct CountChip: View {
    let color: Color
    let count: Int
    let selected: Bool
    let label: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Circle().fill(color).frame(width: 16, height: 16)
                Text("\(count)").font(Fonts.label).foregroundColor(Brand.ink).lineLimit(1).minimumScaleFactor(0.6)
            }
            .padding(.horizontal, 12).frame(minHeight: 56)
            .background(Capsule().fill(Color.white))
            .overlay(Capsule().stroke(selected ? Brand.green : Brand.line, lineWidth: selected ? 3 : 2))
        }
        .accessibilityLabel("\(label) (\(count))")
    }
}

/// File offered in the share sheet (wrapper: declaring URL: Identifiable would clash with a future Foundation conformance).
struct SharedFile: Identifiable { let url: URL; var id: String { url.absoluteString } }

struct ShareSheet: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [url], applicationActivities: nil) }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}
