import SwiftUI
import MuacCore

struct ChildInfo { var ageMonths: Int; var sex: Sex; var household: String? }

/// Measurement flow (screens E2 to E7).
struct MeasurementFlow: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    enum Stage { case form, instructions, capture, computing, result }
    @State private var stage = Stage.form
    @State private var child = ChildInfo(ageMonths: 24, sex: .f, household: nil)
    @State private var outcome: MeasurementOutcome?
    @State private var captureKey = 0

    private let config = MeasurementConfig.default

    var body: some View {
        switch stage {
        case .form:
            ChildForm(child: $child, onNext: { stage = .instructions }, onBack: { model.back() })
        case .instructions:
            InstructionsScreen(onStart: { captureKey += 1; stage = .capture }, onBack: { stage = .form })
        case .capture:
            CaptureScreen(mode: model.measurementMode, config: config, onBack: { stage = .instructions }, onCaptured: { frames in
                stage = .computing
                Task {
                    let o = await MeasurementOrchestrator(config: config).measure(frames: frames, mode: model.measurementMode)
                    await MainActor.run {
                        outcome = o
                        stage = .result
                    }
                }
            }).id(captureKey)
        case .computing:
            ComputingScreen()
        case .result:
            if let outcome {
                ResultFlow(outcome: outcome, child: child, config: config, onExit: { model.home() })
            }
        }
    }
}

// MARK: E2 - child form

struct ChildForm: View {
    @Binding var child: ChildInfo
    let onNext: () -> Void
    let onBack: () -> Void
    @EnvironmentObject var s: SettingsStore
    @State private var ageText = ""
    @State private var consent = false
    @State private var household = ""

    private var age: Int? { Int(ageText) }
    private var valid: Bool { (age ?? 0) > 0 && consent }

    var body: some View {
        Screen(title: s.t("form_title"), onBack: onBack, backLabel: s.t("back"), symbol: "person.text.rectangle") {
            Card {
                VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("form_age")).font(Fonts.titleMedium)
                    TextField("24", text: $ageText).keyboardType(.numberPad).font(Fonts.title).padding(14)
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                    if let a = age, !Classifier.isAgeInValidRange(ageMonths: a, config: .default) {
                        Text(s.t("form_age_warning")).font(Fonts.bodyMedium).foregroundColor(Brand.error)
                    }
                    Text(s.t("form_sex")).font(Fonts.titleMedium)
                    HStack {
                        ChoiceChip(title: s.t("form_girl"), selected: child.sex == .f) { child.sex = .f }
                        ChoiceChip(title: s.t("form_boy"), selected: child.sex == .m) { child.sex = .m }
                    }
                    Text(s.t("form_household")).font(Fonts.titleMedium)
                    TextField("", text: $household).font(Fonts.body).padding(14)
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                }
            }
            Card {
                VStack(alignment: .leading, spacing: 8) {
                    ToggleRow(title: s.t("form_consent"), isOn: $consent)
                    if !consent { Text(s.t("form_consent_required")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft) }
                }
            }
            PrimaryButton(title: s.t("form_next"), enabled: valid) {
                child.ageMonths = age ?? 0
                child.household = household.isEmpty ? nil : household
                onNext()
            }
        }
    }
}

// MARK: E3 - instructions

struct InstructionsScreen: View {
    let onStart: () -> Void
    let onBack: () -> Void
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        Screen(title: s.t("instr_title"), onBack: onBack, backLabel: s.t("back"), symbol: "list.bullet.clipboard") {
            ForEach([("hand.raised.fill", "instr_uncover"), ("figure.stand", "instr_along_body"),
                     ("face.smiling", "instr_calm"), ("sun.max.fill", "instr_shade")], id: \.1) { item in
                Card {
                    HStack(spacing: 14) {
                        Image(systemName: item.0).font(.system(size: 26)).foregroundColor(Brand.green)
                            .frame(width: 56, height: 56).background(Circle().fill(Brand.greenSoft))
                        Text(s.t(item.1)).font(Fonts.body)
                    }
                }
            }
            PrimaryButton(title: s.t("instr_start"), action: onStart)
        }
    }
}

struct ComputingScreen: View {
    @EnvironmentObject var s: SettingsStore
    var body: some View {
        VStack(spacing: 20) {
            ProgressView().scaleEffect(2).tint(Brand.green)
            Text(s.t("computing")).font(Fonts.title).foregroundColor(Brand.ink)
        }.frame(maxWidth: .infinity, maxHeight: .infinity).background(Brand.sand.ignoresSafeArea())
    }
}

// MARK: E6 / E7 - oedema, result, rejected

struct ResultFlow: View {
    let outcome: MeasurementOutcome
    let child: ChildInfo
    let config: MeasurementConfig
    let onExit: () -> Void
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var oedema: Oedema?
    @State private var recordId: String?
    @State private var tapeText = ""
    @State private var tapeSaved = false

    var body: some View {
        switch outcome.result {
        case let .rejected(reason, _):
            RejectedScreen(reason: reason, onExit: onExit)
        case let .success(r):
            if let oedema {
                ResultScreen(r: r, oedema: oedema, config: config, tapeText: $tapeText, tapeSaved: tapeSaved,
                             onSaveTape: saveTape, onExit: onExit)
                    .onAppear { saveRecord(r, oedema) }
            } else {
                Screen(title: s.t("result_title"), symbol: "heart.text.square") {
                    Card {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(s.t("oedema_question")).font(Fonts.title)
                            Text(s.t("oedema_help")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                        }
                    }
                    PrimaryButton(title: s.t("oedema_yes")) { oedema = .yes }
                    PrimaryButton(title: s.t("oedema_no")) { oedema = .no }
                    SecondaryButton(title: s.t("oedema_unknown")) { oedema = .unknown }
                }
            }
        }
    }

    private func saveRecord(_ r: MeasurementSuccess, _ oedema: Oedema) {
        guard recordId == nil else { return }
        let c = Classifier.classify(muacMm: r.correctedMuacMm, oedema: oedema, uncertaintyMm: r.uncertaintyMm, config: config)
        let id = UUID().uuidString
        recordId = id
        model.store.add(MeasurementRecord(
            id: id, timestampMs: Int64(Date().timeIntervalSince1970 * 1000), ageMonths: child.ageMonths, sex: child.sex,
            householdCode: child.household, rawMuacMm: r.rawPerimeterMm, correctedMuacMm: r.correctedMuacMm, uncertaintyMm: r.uncertaintyMm,
            nutritionClass: c.nutritionClass.rawValue, color: c.color == .red ? "RED" : c.color == .yellow ? "YELLOW" : "GREEN",
            needsTapeCheck: c.needsTapeCheck, oedema: oedema == .yes ? "YES" : oedema == .no ? "NO" : "UNKNOWN", mode: r.mode.rawValue,
            model: r.model.rawValue, keyframesUsed: r.keyframesUsed, coverageDeg: r.coverageDeg, fitResidualMm: r.fitResidualMm,
            computeMs: Int64(outcome.timings.totalMs), appVersion: model.appVersion))
        model.audio.speakResult(stem: audioStem(c), text: s.t(textKey(c)))
    }

    private func saveTape() {
        guard let id = recordId, let mm = Double(tapeText.replacingOccurrences(of: ",", with: ".")) else { return }
        model.store.setTapeMuac(id: id, mm: mm)
        tapeSaved = true
    }

    private func audioStem(_ c: Classification) -> String {
        c.decidedByOedema ? "result_oedema" : c.nutritionClass == .sam ? "result_sam" : c.nutritionClass == .mam ? "result_mam" : "result_normal"
    }
    private func textKey(_ c: Classification) -> String {
        c.decidedByOedema ? "result_oedema" : c.nutritionClass == .sam ? "result_sam" : c.nutritionClass == .mam ? "result_mam" : "result_normal"
    }
}

struct ResultScreen: View {
    let r: MeasurementSuccess
    let oedema: Oedema
    let config: MeasurementConfig
    @Binding var tapeText: String
    let tapeSaved: Bool
    let onSaveTape: () -> Void
    let onExit: () -> Void
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        let c = Classifier.classify(muacMm: r.correctedMuacMm, oedema: oedema, uncertaintyMm: r.uncertaintyMm, config: config)
        let color = c.color == .red ? Brand.tapeRed : c.color == .yellow ? Brand.tapeYellow : Brand.tapeGreen
        let titleKey = c.decidedByOedema ? "result_oedema" : c.nutritionClass == .sam ? "result_sam" : c.nutritionClass == .mam ? "result_mam" : "result_normal"
        let adviceKey = c.nutritionClass == .sam ? "advice_sam" : c.nutritionClass == .mam ? "advice_mam" : "advice_normal"
        Screen(title: s.t("result_title"), symbol: "heart.text.square") {
            Card {
                VStack(alignment: .leading, spacing: 12) {
                    Text(String(format: "%.0f mm", r.correctedMuacMm)).font(.system(size: 56, weight: .black)).foregroundColor(color == Brand.tapeYellow ? Brand.ink : color)
                    Text(s.t(titleKey)).font(Fonts.title)
                    Text(s.t(adviceKey)).font(Fonts.body).foregroundColor(Brand.inkSoft)
                    if c.needsTapeCheck { Label(s.t("tape_check"), systemImage: "exclamationmark.triangle.fill").font(Fonts.label).foregroundColor(Brand.error) }
                    Text(s.t("result_gauge_label")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                    ResultGauge(mm: r.correctedMuacMm, config: config)
                    Text(s.t("result_details", r.uncertaintyMm, r.keyframesUsed, r.coverageDeg)).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                }
            }
            Card {
                VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("tape_card_title")).font(Fonts.titleMedium)
                    TextField(s.t("tape_entry"), text: $tapeText).keyboardType(.decimalPad).font(Fonts.title).padding(14)
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                    if tapeSaved { Text(s.t("tape_saved")).font(Fonts.bodyMedium).foregroundColor(Brand.green) }
                    else { SecondaryButton(title: s.t("tape_save"), action: onSaveTape) }
                }
            }
            SecondaryButton(title: "🔊 " + s.t("listen_again")) {
                model.audio.speakResult(stem: c.decidedByOedema ? "result_oedema" : c.nutritionClass == .sam ? "result_sam" : c.nutritionClass == .mam ? "result_mam" : "result_normal", text: s.t(titleKey))
            }
            PrimaryButton(title: s.t("finish"), action: onExit)
        }
    }
}

/// Position of the MUAC on the tape (red | yellow | green), 90 to 160 mm.
struct ResultGauge: View {
    let mm: Double
    let config: MeasurementConfig
    private let lo = 90.0, hi = 160.0
    @State private var shown = 0.0

    var body: some View {
        let sam = (config.classification.samThresholdMm - lo) / (hi - lo)
        let mam = (config.classification.mamThresholdMm - lo) / (hi - lo)
        GeometryReader { g in
            let w = g.size.width
            ZStack(alignment: .leading) {
                HStack(spacing: 0) {
                    Brand.tapeRed.frame(width: w * sam)
                    Brand.tapeYellow.frame(width: w * (mam - sam))
                    Brand.tapeGreen.frame(width: w * (1 - mam))
                }.frame(height: 22).clipShape(Capsule())
                Image(systemName: "arrowtriangle.down.fill").font(.system(size: 26)).foregroundColor(Brand.ink)
                    .offset(x: max(0, min(1, shown)) * w - 13, y: -22)
            }
        }
        .frame(height: 50).padding(.top, 14)
        .onAppear { withAnimation(.spring(response: 0.9, dampingFraction: 0.7)) { shown = (mm - lo) / (hi - lo) } }
    }
}

struct RejectedScreen: View {
    let reason: RejectionReason
    let onExit: () -> Void
    @EnvironmentObject var s: SettingsStore
    var body: some View {
        let key: String = {
            switch reason {
            case .notEnoughKeyframes: return "rejected_keyframes"
            case .notEnoughDepth: return "rejected_depth"
            case .inconsistentWidths: return "rejected_inconsistent"
            case .fitFailed: return "rejected_fit"
            }
        }()
        Screen(title: s.t("rejected_title"), symbol: "exclamationmark.triangle.fill") {
            Card { VStack(alignment: .leading, spacing: 8) {
                Text(s.t(key)).font(Fonts.title)
                Text(s.t("rejected_use_tape")).font(Fonts.body).foregroundColor(Brand.inkSoft)
            } }
            PrimaryButton(title: s.t("finish"), action: onExit)
        }
    }
}
