import SwiftUI
import MuacCore

struct ChildInfo {
    var ageMonths: Int; var sex: Sex; var household: String?
    /// Specific research consent (images), asked only when the research mode is on.
    var researchConsent = false
}

/// Measurement flow (screens E2 to E7). `simulate` (team tools) replaces the camera capture by a synthetic arm, the
/// rest of the flow is the real one (Android MeasurementFlow(simulate)).
struct MeasurementFlow: View {
    var simulate: SimulatedMeasurement.Case?
    var onExit: (() -> Void)?
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    enum Stage { case form, instructions, capture, computing, savingFailed, result }
    @State private var stage = Stage.form
    @State private var child = ChildInfo(ageMonths: 24, sex: .f, household: nil)
    @State private var outcome: MeasurementOutcome?
    @State private var captureKey = 0
    /// Research session of this capture, set once it is archived (encrypted) on the phone.
    @State private var research: ResearchSession?
    @State private var archived = false

    private let config = MeasurementConfig.default
    private var researchOn: Bool { model.research.enabled && child.researchConsent }
    private func exit() { if let onExit { onExit() } else { model.home() } }

    var body: some View {
        switch stage {
        case .form:
            ChildForm(child: $child, researchEnabled: model.research.enabled, onNext: {
                // Simulated records are ALWAYS labelled so they can never be mistaken for real children, even when the
                // household field was filled in (it used to keep the typed code and lose the label).
                if simulate != nil { child.household = simulationLabel(child.household) }
                stage = .instructions
            }, onBack: { exit() })
        case .instructions:
            InstructionsScreen(onStart: { captureKey += 1; stage = .capture }, onBack: { stage = .form })
        case .capture:
            if let simulate {
                ComputingScreen().onAppear {
                    finishComputing(SimulatedMeasurement.run(simulate, config: config), frames: [], mode: .arkit)
                }
            } else if model.measurementMode == .standaloneAruco {
                StandaloneCaptureScreen(config: config, onBack: { stage = .instructions }, onCaptured: { capture in
                    stage = .computing
                    Task {
                        let o = await MeasurementOrchestrator(config: config).measureStandalone(capture)
                        // Standalone (experimental): the research archive keeps the measurement data, not the view images.
                        await MainActor.run { finishComputing(o, frames: [], mode: .standaloneAruco) }
                    }
                }).id(captureKey)
            } else {
                CaptureScreen(mode: model.measurementMode, config: config, onBack: { stage = .instructions }, onCaptured: { frames in
                    stage = .computing
                    let mode = model.measurementMode
                    Task {
                        let o = await MeasurementOrchestrator(config: config).measure(frames: frames, mode: mode)
                        await MainActor.run { finishComputing(o, frames: frames, mode: mode) }
                    }
                }, keepImages: researchOn).id(captureKey)
            }
        case .computing:
            ComputingScreen()
        case .savingFailed:
            // Research archive could not be written (Android Step.Saving): retry, the capture stays in memory.
            Screen(title: s.t("save_failed"), symbol: "exclamationmark.triangle") {
                Card { Text(s.t("research_write_failed")).font(Fonts.body) }
                PrimaryButton(title: s.t("save_retry")) { archive() }
            }
        case .result:
            if let outcome {
                ResultFlow(outcome: outcome, child: child, config: config, research: archived ? research : nil, simulated: simulate != nil, onExit: exit)
            }
        }
    }

    private func finishComputing(_ o: MeasurementOutcome, frames: [CapturedFrame], mode: MeasurementMode) {
        outcome = o
        archived = false
        if researchOn {
            research = ResearchSession(frames: frames, mode: mode)
            archive()
        } else {
            research = nil
            stage = .result
        }
    }

    private func archive() {
        guard let research else { return }
        do {
            try model.research.save(sessionId: research.id, frames: research.archiveFrames(), mode: research.mode,
                                    metadata: ResearchSession.metadata(child: child, outcome: outcome), appVersion: model.appVersion)
            archived = true
            stage = .result
        } catch {
            stage = .savingFailed
        }
    }
}

// MARK: E2 - child form

struct ChildForm: View {
    @Binding var child: ChildInfo
    var researchEnabled = false
    let onNext: () -> Void
    let onBack: () -> Void
    @EnvironmentObject var s: SettingsStore
    @State private var ageText = ""
    @State private var consent = false
    @State private var household = ""
    /// The sex must be chosen by the agent (as on Android): nothing is pre-selected, so a forgotten choice cannot
    /// silently record "girl".
    @State private var sexChosen = false

    private var age: Int? { Int(ageText) }
    /// Same rule as Android ChildFormScreen: an age of 0 to 120 months, a chosen sex and the parent's consent.
    private var valid: Bool { (age.map { (0...120).contains($0) } ?? false) && sexChosen && consent }

    var body: some View {
        Screen(title: s.t("form_title"), onBack: onBack, backLabel: s.t("back"), symbol: "person.text.rectangle") {
            Card {
                VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("form_age")).font(Fonts.titleMedium)
                    TextField("24", text: $ageText).keyboardType(.numberPad).font(Fonts.title).padding(14)
                        .onChange(of: ageText) { v in   // digits only, 3 at most (as Android)
                            let d = String(v.filter(\.isNumber).prefix(3)); if d != v { ageText = d }
                        }
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                    if let a = age, !Classifier.isAgeInValidRange(ageMonths: a, config: .default) {
                        Text(s.t("form_age_warning")).font(Fonts.bodyMedium).foregroundColor(Brand.error)
                    }
                    Text(s.t("form_sex")).font(Fonts.titleMedium)
                    HStack {
                        ChoiceChip(title: s.t("form_girl"), selected: sexChosen && child.sex == .f) { child.sex = .f; sexChosen = true }
                        ChoiceChip(title: s.t("form_boy"), selected: sexChosen && child.sex == .m) { child.sex = .m; sexChosen = true }
                    }
                    Text(s.t("form_household")).font(Fonts.titleMedium)
                    TextField("", text: $household).font(Fonts.body).padding(14)
                        .onChange(of: household) { v in if v.count > 40 { household = String(v.prefix(40)) } }   // as Android
                        .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
                }
            }
            Card {
                VStack(alignment: .leading, spacing: 8) {
                    ToggleRow(title: s.t("form_consent"), isOn: $consent)
                    if !consent { Text(s.t("form_consent_required")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft) }
                }
            }
            if researchEnabled {
                // Separate, optional consent: images are kept (encrypted) only with it.
                Card { ToggleRow(title: "🔬 " + s.t("form_research_consent"), isOn: $child.researchConsent) }
            }
            PrimaryButton(title: s.t("form_next"), enabled: valid) {
                child.ageMonths = age ?? 0
                child.household = household.isEmpty ? nil : household
                child.researchConsent = researchEnabled && child.researchConsent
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
    /// Archived research session of this capture (nil outside research): re-written with the oedema and tape.
    var research: ResearchSession? = nil
    var simulated = false
    let onExit: () -> Void
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore
    @State private var oedema: Oedema?
    @State private var recordId: String?
    @State private var tapeText = ""
    @State private var tapeSaved = false
    /// Record built once (same id and time on every retry), saved before the result is shown.
    @State private var pending: MeasurementRecord?
    /// Last save that failed, retried by the "Retry" button; the capture stays on screen meanwhile.
    @State private var failedSave: PendingSave?

    private enum PendingSave { case record, tape(Double) }

    var body: some View {
        switch outcome.result {
        case let .rejected(reason, _):
            RejectedScreen(reason: reason, researchSessionId: research?.id, onExit: onExit)
        case let .success(r):
            if let failed = failedSave {
                // Android: save_failed screen, no way back that would lose the capture.
                Screen(title: s.t("save_failed"), symbol: "exclamationmark.triangle") {
                    Card { Text(s.t("save_retry_help")).font(Fonts.body) }
                    PrimaryButton(title: s.t("save_retry")) { persist(failed) }
                }
            } else if let oedema, recordId != nil {
                ResultScreen(r: r, c: classify(r, oedema), config: config, tapeText: $tapeText, tapeSaved: tapeSaved,
                             onSaveTape: saveTape, onExit: onExit, simulated: simulated)
            } else {
                Screen(title: s.t("result_title"), symbol: "heart.text.square") {
                    Card {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(s.t("oedema_question")).font(Fonts.title)
                            Text(s.t("oedema_help")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                        }
                    }
                    PrimaryButton(title: s.t("oedema_yes")) { answer(.yes, r) }
                    PrimaryButton(title: s.t("oedema_no")) { answer(.no, r) }
                    SecondaryButton(title: s.t("oedema_unknown")) { answer(.unknown, r) }
                }
            }
        }
    }

    /// As on Android (MeasurementFlow): the child's age and a limited fit (semi-axis bound or low coverage) enter the
    /// classification.
    private func classify(_ r: MeasurementSuccess, _ oedema: Oedema) -> Classification {
        Classifier.classify(muacMm: r.correctedMuacMm, oedema: oedema, uncertaintyMm: r.uncertaintyMm, config: config,
                            ageMonths: child.ageMonths, limitedFit: r.boundActive || r.coverageDeg < config.capture.minCoverageDeg || r.mode == .standaloneAruco)
    }

    private func answer(_ o: Oedema, _ r: MeasurementSuccess) {
        oedema = o
        let c = classify(r, o)
        pending = MeasurementRecord(
            id: UUID().uuidString, timestampMs: Int64(Date().timeIntervalSince1970 * 1000), ageMonths: child.ageMonths, sex: child.sex,
            householdCode: child.household, rawMuacMm: r.rawPerimeterMm, correctedMuacMm: r.correctedMuacMm, uncertaintyMm: r.uncertaintyMm,
            nutritionClass: c.nutritionClass.rawValue, color: c.color.code,
            needsTapeCheck: c.needsTapeCheck, oedema: o == .yes ? "YES" : o == .no ? "NO" : "UNKNOWN", mode: r.mode.rawValue,
            model: r.model.rawValue, keyframesUsed: r.keyframesUsed, coverageDeg: r.coverageDeg, fitResidualMm: r.fitResidualMm,
            computeMs: Int64(outcome.timings.totalMs), appVersion: model.appVersion, researchSessionId: research?.id)
        persist(.record)
    }

    /// The result is shown (and spoken) only once it is saved, as on Android.
    private func persist(_ what: PendingSave) {
        do {
            switch what {
            case .record:
                guard let record = pending, let o = oedema, case let .success(r) = outcome.result else { return }
                try archive(oedema: o, tape: nil)
                try model.store.add(record)
                recordId = record.id
                failedSave = nil
                let texts = ResultTexts(classify(r, o))
                model.audio.speakResult(stem: texts.audioKey, text: s.t(texts.title))
            case let .tape(mm):
                guard let id = recordId else { return }
                try archive(oedema: oedema, tape: mm)
                try model.store.setTapeMuac(id: id, mm: mm)
                failedSave = nil
                tapeSaved = true
            }
        } catch {
            failedSave = what
        }
    }

    /// Research: the stored session is re-written with the oedema answer and the tape MUAC (Android archiveWrite).
    private func archive(oedema: Oedema?, tape: Double?) throws {
        guard let research else { return }
        try model.research.save(sessionId: research.id, frames: research.archiveFrames(), mode: research.mode,
                                metadata: ResearchSession.metadata(child: child, outcome: outcome, oedema: oedema, tapeMm: tape),
                                appVersion: model.appVersion)
    }

    private func saveTape() {
        guard let mm = Double(tapeText.replacingOccurrences(of: ",", with: ".")) else { return }
        persist(.tape(mm))
    }
}

/// Title, advice and audio message of a classification (Android FlowScreens.classTexts and ResultScreen.audioKey).
struct ResultTexts {
    let title: String
    let advice: String
    let audioKey: String
    init(_ c: Classification) {
        if c.decidedByOedema { (title, advice) = ("result_oedema", "advice_sam") }
        else {
            switch c.nutritionClass {
            case .sam: (title, advice) = ("result_sam", "advice_sam")
            case .mam: (title, advice) = ("result_mam", "advice_mam")
            case .incomplete: (title, advice) = ("result_incomplete", "advice_incomplete")
            case .outOfRange: (title, advice) = ("result_out_of_range", "advice_out_of_range")
            case .normal: (title, advice) = ("result_normal", "advice_normal")
            }
        }
        audioKey = c.decidedByOedema ? "result_oedema" : "result_" + c.nutritionClass.rawValue.lowercased()
    }
}

struct ResultScreen: View {
    let r: MeasurementSuccess
    let c: Classification
    let config: MeasurementConfig
    @Binding var tapeText: String
    let tapeSaved: Bool
    let onSaveTape: () -> Void
    let onExit: () -> Void
    /// Synthetic arm (team tools): said on the result itself, so a screenshot can never pass for a real measurement.
    var simulated = false
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var s: SettingsStore

    var body: some View {
        let color = Brand.color(c.color)
        let texts = ResultTexts(c)
        Screen(title: s.t("result_title"), symbol: "heart.text.square") {
            Card {
                VStack(alignment: .leading, spacing: 12) {
                    if simulated {
                        Text(s.t("result_simulated")).font(Fonts.label).foregroundColor(Brand.ink)
                            .padding(.horizontal, 12).padding(.vertical, 6)
                            .background(RoundedRectangle(cornerRadius: 10).fill(Brand.line))
                            .accessibilityIdentifier("result_simulated")
                    }
                    // Tenths kept, as on Android (a value just under a threshold must not be rounded onto it).
                    Text(s.t("muac_mm_value", r.correctedMuacMm)).font(.system(size: 56, weight: .black))
                        .lineLimit(1).minimumScaleFactor(0.6).foregroundColor(c.color == .yellow ? Brand.ink : color)
                    Text(s.t(texts.title)).font(Fonts.title)
                    Text(s.t(texts.advice)).font(Fonts.body).foregroundColor(Brand.inkSoft)
                    if c.needsTapeCheck { Label(s.t("tape_check"), systemImage: "exclamationmark.triangle.fill").font(Fonts.label).foregroundColor(Brand.error) }
                    if r.mode == .standaloneAruco { Text(s.t("result_standalone_note")).font(Fonts.bodyMedium).foregroundColor(Brand.error) }
                    // No WHO colour (incomplete, age out of range): no position on the tape.
                    if c.color != .neutral {
                        Text(s.t("result_gauge_label")).font(Fonts.bodyMedium).foregroundColor(Brand.inkSoft)
                        ResultGauge(mm: r.correctedMuacMm, config: config)
                    }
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
                model.audio.speakResult(stem: texts.audioKey, text: s.t(texts.title))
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
    /// Research session of this capture: "Export the session" with the PIN (plan B, Android T5.7).
    var researchSessionId: String? = nil
    let onExit: () -> Void
    @EnvironmentObject var s: SettingsStore
    @EnvironmentObject var model: AppModel
    @State private var pin = ""
    @State private var exportError: String?
    @State private var shareItem: SharedFile?
    var body: some View {
        let key: String = {
            switch reason {
            case .notEnoughKeyframes: return "rejected_keyframes"
            case .notEnoughDepth: return "rejected_depth"
            case .inconsistentWidths: return "rejected_inconsistent"
            case .fitFailed: return "rejected_fit"
            case .inferenceFailed: return "rejected_inference"
            case .calibrationUnavailable: return "rejected_calibration"
            case .armOrCardMoved: return "rejected_moved"
            case .cardTooFar: return "rejected_card_far"
            case .coverageTooSmall: return "rejected_coverage"
            case .implausibleSection: return "rejected_section"
            }
        }()
        Screen(title: s.t("rejected_title"), symbol: "exclamationmark.triangle.fill") {
            Card { VStack(alignment: .leading, spacing: 8) {
                Text(s.t(key)).font(Fonts.title)
                Text(s.t("rejected_use_tape")).font(Fonts.body).foregroundColor(Brand.inkSoft)
            } }
            if let id = researchSessionId {
                Card { VStack(alignment: .leading, spacing: 10) {
                    Text(s.t("export_session")).font(Fonts.titleMedium)
                    PinField(title: s.t("research_pin"), text: $pin)
                    PrimaryButton(title: s.t("export_session"), enabled: PinHasher.isValidPin(pin)) {
                        exportError = nil
                        do {
                            if let url = try model.research.export(pin: pin, only: id) { shareItem = SharedFile(url: url) }
                            else { exportError = "research_wrong_pin" }
                        } catch { exportError = "export_failed" }
                    }
                    if let e = exportError { Text(s.t(e)).font(Fonts.bodyMedium).foregroundColor(Brand.error) }
                } }
            }
            PrimaryButton(title: s.t("finish"), action: onExit)
        }
        .sheet(item: $shareItem) { ShareSheet(url: $0.url) }
        .onDisappear { model.research.clearExports() }
    }
}

/// Masked numeric PIN field (digits only, 12 at most).
struct PinField: View {
    let title: String
    @Binding var text: String
    var body: some View {
        SecureField(title, text: Binding(get: { text }, set: { text = String($0.filter(\.isNumber).prefix(12)) }))
            .keyboardType(.numberPad).textContentType(.oneTimeCode).font(Fonts.title).padding(14)
            .background(RoundedRectangle(cornerRadius: 14).stroke(Brand.line, lineWidth: 2))
    }
}

/// Household code of a simulated record: always starts with "SIMULATION"; a typed code is kept after it (as Android).
func simulationLabel(_ typed: String?) -> String {
    let t = (typed ?? "").trimmingCharacters(in: .whitespaces)
    if t.isEmpty { return "SIMULATION" }
    return t == "SIMULATION" || t.hasPrefix("SIMULATION ") ? t : "SIMULATION \(t)"
}
