import SwiftUI
import MuacCore

struct ChildInfo { var ageMonths: Int; var sex: Sex; var household: String? }

/// Measurement flow (screens E2 to E7) and the adult test flow (jury demonstrations, phase 1 volunteers).
struct MeasurementFlow: View {
    let adult: Bool
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    enum Stage { case form, instructions, capture, computing, result, adultResult }
    @State private var stage = Stage.form
    @State private var child = ChildInfo(ageMonths: 24, sex: .f, household: nil)
    @State private var volunteer = ""
    @State private var tapeText = ""
    @State private var attempts: [Double] = []
    @State private var outcome: MeasurementOutcome?
    @State private var captureKey = 0

    private var config: MeasurementConfig { adult ? .adultTestConfig : .default }

    var body: some View {
        switch stage {
        case .form:
            adult ? AnyView(AdultForm(volunteer: $volunteer, tape: $tapeText, onNext: { stage = .instructions }, onBack: { model.back() }))
                  : AnyView(ChildForm(child: $child, onNext: { stage = .instructions }, onBack: { model.back() }))
        case .instructions:
            InstructionsScreen(adult: adult, onStart: { captureKey += 1; stage = .capture }, onBack: { stage = .form })
        case .capture:
            CaptureScreen(mode: model.measurementMode, config: config, onBack: { stage = .instructions }, onCaptured: { frames in
                stage = .computing
                Task {
                    let o = await MeasurementOrchestrator(config: config).measure(frames: frames, mode: model.measurementMode)
                    await MainActor.run {
                        outcome = o
                        if adult { recordAdult(o) }
                        stage = adult ? .adultResult : .result
                    }
                }
            }).id(captureKey)
        case .computing:
            ComputingScreen()
        case .result:
            if let outcome {
                ResultFlow(outcome: outcome, child: child, config: config, onExit: { model.home() })
            }
        case .adultResult:
            if let outcome {
                AdultResultScreen(outcome: outcome, tapeMm: Double(tapeText.replacingOccurrences(of: ",", with: ".")), volunteer: volunteer, attempts: attempts,
                                  onAgain: { captureKey += 1; stage = .capture },
                                  onNext: { volunteer = ""; tapeText = ""; attempts = []; stage = .form },
                                  onExit: { model.home() })
            }
        }
    }

    private func recordAdult(_ o: MeasurementOutcome) {
        let tape = Double(tapeText.replacingOccurrences(of: ",", with: "."))
        model.adultLog.append(volunteer: volunteer, attempt: attempts.count + 1, result: o.result, tapeMm: tape, distanceMm: o.distanceMm,
                              computeMs: Int64(o.timings.totalMs), device: model.deviceName, appVersion: model.appVersion)
        if case let .success(r) = o.result { attempts.append(r.correctedMuacMm) }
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

// MARK: Adult form (test mode)

struct AdultForm: View {
    @Binding var volunteer: String
    @Binding var tape: String
    let onNext: () -> Void
    let onBack: () -> Void
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var consent = false
    @State private var shareItem: SharedFile?

    var body: some View {
        Screen(title: s.t("adult_test"), onBack: onBack, backLabel: s.t("back"), symbol: "person.fill") {
            Text(s.t("adult_explain")).font(Fonts.body)
            Card {
                VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("adult_volunteer")).font(Fonts.titleMedium)
                    TextField("V01", text: $volunteer).textInputAutocapitalization(.characters).font(Fonts.title).padding(14)
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                    Text(s.t("adult_tape")).font(Fonts.titleMedium)
                    TextField("300", text: $tape).keyboardType(.decimalPad).font(Fonts.title).padding(14)
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                }
            }
            Card {
                VStack(alignment: .leading, spacing: 6) {
                    Text(s.t("adult_position_title")).font(Fonts.titleMedium)
                    ForEach(1...4, id: \.self) { Text("• " + s.t("adult_position_\($0)")).font(Fonts.bodyMedium) }
                }
            }
            Card { ToggleRow(title: s.t("adult_consent"), isOn: $consent) }
            PrimaryButton(title: s.t("adult_start"), enabled: consent && !volunteer.trimmingCharacters(in: .whitespaces).isEmpty) { onNext() }
            if model.adultLog.count() > 0 {
                SecondaryButton(title: s.t("adult_share", model.adultLog.count())) { shareItem = SharedFile(url: model.adultLog.url) }
            }
        }
        .sheet(item: $shareItem) { ShareSheet(url: $0.url) }
    }
}

// MARK: E3 - instructions

struct InstructionsScreen: View {
    let adult: Bool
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

// MARK: Adult result

struct AdultResultScreen: View {
    let outcome: MeasurementOutcome
    let tapeMm: Double?
    let volunteer: String
    let attempts: [Double]
    let onAgain: () -> Void
    let onNext: () -> Void
    let onExit: () -> Void
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        switch outcome.result {
        case let .rejected(reason, _):
            RejectedScreen(reason: reason, onExit: onAgain)
        case let .success(r):
            Screen(title: s.t("adult_result_title", volunteer), symbol: "person.fill") {
                Card {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(String(format: "%.0f mm", r.correctedMuacMm)).font(.system(size: 56, weight: .black)).foregroundColor(Brand.green)
                        Text(s.t("adult_uncertainty", r.uncertaintyMm)).font(Fonts.body)
                        Text(s.t("adult_not_diagnosis")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                    }
                }
                if let tape = tapeMm {
                    let diff = r.correctedMuacMm - tape
                    Card {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(s.t("adult_compare_title")).font(Fonts.titleMedium)
                            Text(s.t("adult_diff", diff, 100 * diff / tape)).font(Fonts.body)
                            Text(s.t(abs(diff) <= 10 ? "adult_diff_ok" : "adult_diff_far", 10.0))
                                .font(Fonts.bodyMedium).foregroundColor(abs(diff) <= 10 ? Brand.green : Brand.error)
                        }
                    }
                }
                Card {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(s.t("adult_details_title")).font(Fonts.titleMedium)
                        Text(outcome.distanceMm.map { s.t("adult_distance", $0 / 10) } ?? s.t("adult_distance_unknown")).font(Fonts.bodyMedium)
                        Text(s.t(r.mode == .arkit ? "adult_scale_depth" : "adult_scale_card")).font(Fonts.bodyMedium)
                        Text(s.t("adult_keyframes", r.keyframesUsed, r.coverageDeg)).font(Fonts.bodyMedium)
                        Text(s.t("adult_model", s.t(r.model == .ellipse ? "adult_model_ellipse" : "adult_model_circle"), r.fitResidualMm, 2 * r.semiAxisAMm, 2 * r.semiAxisBMm)).font(Fonts.bodyMedium)
                        Text(s.t("adult_raw", r.rawPerimeterMm)).font(Fonts.bodyMedium)
                        Text(s.t("adult_time", Double(outcome.timings.totalMs) / 1000)).font(Fonts.bodyMedium)
                    }
                }
                if attempts.count > 1 {
                    Card {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(s.t("adult_repeat_title")).font(Fonts.titleMedium)
                            ForEach(Array(attempts.enumerated()), id: \.offset) { i, v in Text(s.t("adult_repeat_item", i + 1, v)).font(Fonts.bodyMedium) }
                            Text(s.t("adult_spread", (attempts.max() ?? 0) - (attempts.min() ?? 0), 5.0)).font(Fonts.body)
                        }
                    }
                }
                SecondaryButton(title: s.t("adult_again"), action: onAgain)
                PrimaryButton(title: s.t("adult_next"), action: onNext)
                SecondaryButton(title: s.t("finish"), action: onExit)
            }
        }
    }
}
