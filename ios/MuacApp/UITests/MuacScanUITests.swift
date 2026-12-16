import XCTest

/// Walks the whole flow that works without a camera (simulator): welcome, start, home, settings, test tools,
/// simulated measurement (one case per colour), oedema question, result, history, CSV export. In French, then in Arabic.
/// Each screen is attached as a screenshot to the test result (xcresult) and checked for raw string keys.
final class MuacScanUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    /// Fresh start: onboarding not done, chosen language. The argument domain overrides UserDefaults at launch.
    private func launch(language: String) {
        app.launchArguments = ["-onboarding_done", "NO", "-ui_language", language, "-audio_language", language]
        app.launch()
    }

    // MARK: helpers

    private func button(_ label: String, file: StaticString = #filePath, line: UInt = #line) -> XCUIElement {
        // Tiles read "title, subtitle"; in Arabic the separator is RLM + Arabic comma ("\u{200F}، ").
        app.buttons.matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@ OR label BEGINSWITH %@",
                                         label, label + ",", label + "\u{200F}،")).firstMatch
    }

    /// Scrolls until the element is hittable (screens are scroll views), then taps it.
    private func tap(_ label: String, maxSwipes: Int = 6, file: StaticString = #filePath, line: UInt = #line) {
        let b = button(label)
        XCTAssertTrue(b.waitForExistence(timeout: 5), "button not found: \(label)", file: file, line: line)
        var tries = 0
        while !b.isHittable && tries < maxSwipes { app.swipeUp(velocity: .fast); tries += 1 }
        XCTAssertTrue(b.isHittable, "button not reachable: \(label)", file: file, line: line)
        b.tap()
    }

    private func text(_ contains: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", contains)).firstMatch
    }

    private func expectText(_ contains: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(text(contains).waitForExistence(timeout: 5), "text not found: \(contains)", file: file, line: line)
    }

    /// No visible text may be a raw key such as "home_history" (missing translation).
    private func checkNoRawKeys(file: StaticString = #filePath, line: UInt = #line) {
        let rawKey = NSPredicate(format: "label MATCHES %@", "^[a-z][a-z0-9]*(_[a-z0-9]+)+$")
        let raw = app.staticTexts.matching(rawKey).allElementsBoundByIndex.map(\.label)
            + app.buttons.matching(rawKey).allElementsBoundByIndex.map(\.label)
        XCTAssertTrue(raw.isEmpty, "raw string keys on screen: \(raw)", file: file, line: line)
    }

    private func shot(_ name: String) {
        checkNoRawKeys()
        let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }

    private func back(_ label: String) {
        let b = app.buttons[label].firstMatch
        XCTAssertTrue(b.waitForExistence(timeout: 5), "back button not found: \(label)")
        b.tap()
    }

    // MARK: strings per language

    private struct L {
        let start, settings, tools, simulate, no, unknown, incomplete, finish, back, history, export, newMeasurement: String
        let formTitle, next, instrStart, girl: String
        let cases: [(button: String, mm: String, result: String)]
    }

    private let fr = L(start: "Commencer", settings: "Paramètres", tools: "Outils de test (équipe)", simulate: "Mesure simulée (sans caméra)",
                       no: "Non", unknown: "Je ne sais pas", incomplete: "Évaluation incomplète", finish: "Terminer", back: "Retour", history: "Historique", export: "Exporter (CSV)",
                       newMeasurement: "Nouvelle mesure", formTitle: "Fiche de l'enfant", next: "Continuer", instrStart: "Commencer la mesure", girl: "Fille",
                       cases: [("Bras fin (≈ 110 mm)", "110,0 mm", "Malnutrition aiguë sévère (MAS)"),
                               ("Bras moyen (≈ 120 mm)", "120,0 mm", "Malnutrition aiguë modérée (MAM)"),
                               ("Bras normal (≈ 138 mm)", "138,0 mm", "Normal")])

    private let ar = L(start: "ابدأ", settings: "الإعدادات", tools: "أدوات الاختبار (الفريق)", simulate: "قياس محاكى (بدون كاميرا)",
                       no: "لا", unknown: "لا أعرف", incomplete: "التقييم غير مكتمل", finish: "إنهاء", back: "رجوع", history: "السجل", export: "تصدير (CSV)",
                       newMeasurement: "قياس جديد", formTitle: "بطاقة الطفل", next: "متابعة", instrStart: "ابدأ القياس", girl: "بنت",
                       cases: [("ذراع نحيفة (≈ 110 مم)", "110.0 مم", "سوء تغذية حاد شديد"),
                               ("ذراع متوسطة (≈ 120 مم)", "120.0 مم", "سوء تغذية حاد متوسط"),
                               ("ذراع طبيعية (≈ 138 مم)", "138.0 مم", "طبيعي")])

    // MARK: tests

    func testFullSimulatedFlowFrench() { runFlow(fr, code: "fr") }

    func testFullSimulatedFlowArabic() { runFlow(ar, code: "ar") }

    /// A failed save shows "Échec de l'enregistrement" with "Réessayer"; nothing is in the history until the retry
    /// succeeds, then the result appears and the measurement is saved exactly once (Android MeasurementFlow Step.Saving).
    func testSaveFailureOffersRetry() {
        let l = fr
        app.launchArguments = ["-onboarding_done", "NO", "-ui_language", "fr", "-audio_language", "fr", "-fail_next_save"]
        app.launch()
        tap(l.start)
        tap(l.history)
        let before = historyCount(l)
        back(l.back)
        tap(l.settings)
        tap(l.tools)
        tap(l.simulate)
        tap(l.cases[0].button)
        fillForm(l)
        tap(l.no)
        expectText("Échec de l’enregistrement")
        XCTAssertFalse(text(l.cases[0].result).exists, "no result may be shown before it is saved")
        shot("fr-10-save-failed")
        tap("Réessayer")
        expectText(l.cases[0].mm)
        expectText(l.cases[0].result)
        tap(l.finish)
        back(l.back)
        back(l.back)
        tap(l.history)
        XCTAssertEqual(historyCount(l), before + 1, "saved exactly once after the retry")
    }

    /// Team tools (Android ToolsScreen): distance, object test, stand-alone capture, card capture. Without ARKit (the
    /// simulator) each one shows the "not compatible" message, and Back returns to the tools. The audio card shows the
    /// voice status of the phone (ready or missing), never a raw key.
    func testToolsAndVoiceCheck() {
        for (code, l, notCompatible, ready, missing, tools) in [
            ("fr", fr, "pas compatible ARKit", "Voix prête", "Aucune voix",
             ["Distance (profondeur ARKit)", "Test objet (tube)", "Capture guidée (phase 4)", "Capture guidée — mode carte"]),
            ("ar", ar, "ARKit", "الصوت جاهز", "لا يوجد صوت", [String]()),
        ] {
            launch(language: code)
            tap(l.start)
            tap(l.settings)
            let voice = text(ready).waitForExistence(timeout: 5) || text(missing).exists
            XCTAssertTrue(voice, "voice status not shown (\(code))")
            shot("\(code)-11-voice")
            tap(l.tools)
            shot("\(code)-12-tools")
            for t in tools {
                tap(t)
                expectText(notCompatible)
                shot("fr-13-tool-\(tools.firstIndex(of: t)!)")
                back(l.back)
                XCTAssertTrue(button(l.simulate).waitForExistence(timeout: 5), "back to tools failed after \(t)")
            }
            app.terminate()
        }
    }

    /// Research mode (Android ResearchScreen + MeasurementFlow): PIN, switch on, a measurement WITH the specific research
    /// consent is archived (encrypted), the session count grows by one, and "Export all sessions" opens the share sheet.
    /// The mode is switched off again at the end, so the other tests see the default form.
    func testResearchModeArchivesAndExports() {
        let l = fr, pin = "2468"
        launch(language: "fr")
        tap(l.start)
        tap(l.settings)
        tap("Mode recherche")
        func enterPin(_ field: Int = 0) {
            let f = app.secureTextFields.element(boundBy: field)
            XCTAssertTrue(f.waitForExistence(timeout: 5)); f.tap(); f.typeText(pin)
        }
        if button("Créer le code PIN").waitForExistence(timeout: 3) {
            enterPin(0); enterPin(1)
            tap("Créer le code PIN")
        } else {
            enterPin(); tap("Déverrouiller")
        }
        expectText("Sessions enregistrées")
        func sessions() -> Int { Int(text("Sessions enregistrées").label.filter(\.isNumber)) ?? -1 }
        let before = sessions()
        if !text("Mode recherche activé").exists { toggle(app.switches.firstMatch) }
        expectText("Mode recherche activé")
        shot("fr-14-research-on")
        back(l.back)

        tap(l.tools)
        tap(l.simulate)
        tap(l.cases[1].button)
        expectText("Accord spécifique")   // research consent shown only when the mode is on
        shot("fr-15-research-consent")
        fillForm(l, researchConsent: true)
        tap(l.no)
        expectText(l.cases[1].mm)
        tap(l.finish)
        back(l.back)

        tap("Mode recherche")
        enterPin(); tap("Déverrouiller")
        expectText("Sessions enregistrées")
        XCTAssertEqual(sessions(), before + 1, "the consented session must be archived once")
        tap("Exporter toutes les sessions (ZIP)")
        let appeared = app.otherElements["ActivityListView"].firstMatch.waitForExistence(timeout: 8)
            || app.buttons["Close"].waitForExistence(timeout: 2) || app.buttons["Fermer"].waitForExistence(timeout: 2)
        XCTAssertTrue(appeared, "share sheet for the research export not shown")
        let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot()); a.name = "fr-16-research-export"; a.lifetime = .keepAlways; add(a)
        if app.buttons["Close"].exists { app.buttons["Close"].tap() } else if app.buttons["Fermer"].exists { app.buttons["Fermer"].tap() }
        else { app.swipeDown(velocity: .fast) }
        toggle(app.switches.firstMatch)
        expectText("Mode recherche désactivé")
    }

    /// The language switch on the welcome screen applies immediately, both ways, without a crash.
    func testLanguageSwitchIsImmediate() {
        launch(language: "fr")
        XCTAssertTrue(button(fr.start).waitForExistence(timeout: 10))
        tap("العربية")
        XCTAssertTrue(button(ar.start).waitForExistence(timeout: 3))
        shot("switch-ar")
        tap("Français")
        XCTAssertTrue(button(fr.start).waitForExistence(timeout: 3))
        tap(fr.start)
        XCTAssertTrue(button(fr.newMeasurement).waitForExistence(timeout: 5))
        tap(fr.settings)
        tap("العربية")
        XCTAssertTrue(app.buttons[ar.back].waitForExistence(timeout: 3), "settings did not switch to Arabic")
        expectText(ar.settings)
        shot("settings-ar")
        tap("Français")
        expectText(fr.settings)
        back(fr.back)
        XCTAssertTrue(button(fr.newMeasurement).waitForExistence(timeout: 5))
    }

    /// Real measurement on a device without ARKit (the simulator): consent is mandatory, then the capture screen shows
    /// the "not compatible" message instead of crashing, and Back works.
    func testCaptureWithoutArKitShowsMessage() {
        launch(language: "fr")
        tap(fr.start)
        XCTAssertTrue(button(fr.newMeasurement).waitForExistence(timeout: 5))
        XCTAssertFalse(button("Test sur adulte").exists, "the adult test mode was removed (as on Android)")
        tap(fr.newMeasurement)
        expectText("Fiche de l'enfant")
        let age = app.textFields.firstMatch
        XCTAssertTrue(age.waitForExistence(timeout: 5))
        age.tap(); age.typeText("24")
        app.staticTexts["Fiche de l'enfant"].firstMatch.tap()   // hide the number pad
        // Consent and sex are mandatory: "Continuer" stays disabled until both are given (nothing is pre-selected).
        XCTAssertFalse(app.buttons["✓ Fille"].exists, "no sex may be pre-selected")
        let next = button("Continuer")
        for _ in 0..<4 where !next.isHittable { app.swipeUp() }
        XCTAssertFalse(next.isEnabled, "Continuer must be disabled without consent")
        let consent = app.switches.firstMatch
        XCTAssertTrue(consent.exists)
        consent.switches.firstMatch.exists ? consent.switches.firstMatch.tap() : consent.tap()
        XCTAssertFalse(next.isEnabled, "Continuer must be disabled while the sex is not chosen")
        for _ in 0..<4 where !app.buttons["Fille"].isHittable { app.swipeDown() }
        app.buttons["Fille"].tap()
        for _ in 0..<4 where !next.isHittable { app.swipeUp() }
        XCTAssertTrue(next.isEnabled, "Continuer must be enabled once consent is given and the sex chosen")
        next.tap()
        expectText("Avant la mesure")
        shot("fr-10-instructions")
        tap("Commencer la mesure")
        expectText("pas compatible ARKit")
        shot("fr-11-capture-no-arkit")
        back(fr.back)
        expectText("Avant la mesure")
    }

    /// Settings list the three capture modes with availability and the reason, in French and in Arabic. The simulator
    /// has no camera: the experimental standalone ArUco mode is unavailable ("no back camera") and is NOT offered as a
    /// choice; nothing switches to another mode by itself.
    func testSettingsListModesWithReasons() {
        for (code, title, noCamera, standaloneChoice) in [
            ("fr", "Paramètres", "Aucune caméra arrière trouvée.", "ArUco autonome (expérimental)"),
            ("ar", "الإعدادات", "لم يتم العثور على كاميرا خلفية.", "ArUco مستقل (تجريبي)"),
        ] {
            app.terminate()
            app.launchArguments = ["-onboarding_done", "YES", "-ui_language", code, "-audio_language", code, "-mode", "auto"]
            app.launch()
            tap(title)
            let standalone = app.staticTexts["mode_STANDALONE_ARUCO"]
            for _ in 0..<6 where !standalone.exists || !standalone.isHittable { app.swipeUp() }
            XCTAssertTrue(standalone.waitForExistence(timeout: 5), "standalone mode row missing (\(code))")
            XCTAssertTrue(standalone.label.contains(noCamera), "reason missing (\(code)): \(standalone.label)")
            XCTAssertTrue(app.staticTexts["mode_ARCORE"].exists && app.staticTexts["mode_CARD"].exists)
            XCTAssertFalse(button(standaloneChoice).exists, "an unavailable mode must not be offered (\(code))")
            shot("settings-modes-\(code)")
        }
    }

    /// Relaunching the app keeps the onboarding done and the history (encrypted store reopened).
    func testRelaunchKeepsState() {
        launch(language: "fr")
        tap(fr.start)
        XCTAssertTrue(button(fr.newMeasurement).waitForExistence(timeout: 5))
        app.terminate()
        app.launchArguments = []
        app.launch()
        XCTAssertTrue(button(fr.newMeasurement).waitForExistence(timeout: 10), "home not shown after relaunch")
        tap(fr.history)
        expectText(fr.history)
        shot("relaunch-history")
    }

    private func runFlow(_ l: L, code: String) {
        launch(language: code)
        XCTAssertTrue(button(l.start).waitForExistence(timeout: 10), "welcome screen not shown")
        shot("\(code)-01-welcome")
        tap(l.start)

        XCTAssertTrue(button(l.newMeasurement).waitForExistence(timeout: 5), "home not shown")
        shot("\(code)-02-home")
        // History count before measuring, read from the history screen title "Historique (n)".
        tap(l.history)
        let before = historyCount(l)
        back(l.back)

        tap(l.settings)
        expectText(l.settings)
        shot("\(code)-03-settings")
        tap(l.tools)
        shot("\(code)-04-tools")
        tap(l.simulate)
        shot("\(code)-05-simulate")

        for (i, c) in l.cases.enumerated() {
            tap(c.button)
            fillForm(l)
            XCTAssertTrue(button(l.no).waitForExistence(timeout: 5), "oedema question not shown")
            if i == 0 { shot("\(code)-06-oedema") }
            tap(l.no)
            expectText(c.mm)
            expectText(c.result)
            // A simulated result says so on the result itself (not only in the history).
            XCTAssertTrue(app.staticTexts["result_simulated"].waitForExistence(timeout: 3), "simulated result not labelled")
            shot("\(code)-07-result-\(c.mm.prefix(3))")
            tap(l.finish)
            // Finish goes back to the tools screen: open the simulation again for the next case.
            tap(l.simulate)
        }
        // Oedema unknown above the SAM threshold: incomplete assessment, no WHO class (as on Android).
        tap(l.cases[2].button)
        fillForm(l)
        tap(l.unknown)
        expectText(l.cases[2].mm)
        expectText(l.incomplete)
        shot("\(code)-07-result-incomplete")
        tap(l.finish)

        back(l.back)   // tools -> settings
        back(l.back)   // settings -> home
        XCTAssertTrue(button(l.newMeasurement).waitForExistence(timeout: 5))
        tap(l.history)
        let after = historyCount(l)
        XCTAssertEqual(after, before + 4, "the 4 simulated measurements must be in the history")
        for c in l.cases { expectText(c.mm) }
        expectText(l.incomplete)
        shot("\(code)-08-history")

        tap(l.export, maxSwipes: 60)   // below the whole history, which grows with every run
        // iOS share sheet (works offline: Files, AirDrop...).
        let sheet = app.otherElements["ActivityListView"].firstMatch
        let appeared = sheet.waitForExistence(timeout: 8) || app.navigationBars["UIActivityContentView"].waitForExistence(timeout: 2)
            || app.buttons["Close"].waitForExistence(timeout: 2) || app.buttons["Fermer"].waitForExistence(timeout: 2)
        XCTAssertTrue(appeared, "share sheet for the CSV export not shown")
        let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot()); a.name = "\(code)-09-export"; a.lifetime = .keepAlways; add(a)
    }

    private func toggle(_ sw: XCUIElement) {
        for _ in 0..<4 where !sw.isHittable { app.swipeUp() }
        sw.switches.firstMatch.exists ? sw.switches.firstMatch.tap() : sw.tap()
    }

    /// Child form (age 24 months, mandatory consent, optional research consent), then the instructions.
    private func fillForm(_ l: L, researchConsent: Bool = false, file: StaticString = #filePath, line: UInt = #line) {
        expectText(l.formTitle, file: file, line: line)
        let age = app.textFields.firstMatch
        XCTAssertTrue(age.waitForExistence(timeout: 5), file: file, line: line)
        age.tap(); age.typeText("24")
        app.staticTexts[l.formTitle].firstMatch.tap()   // hide the number pad
        tap(l.girl, file: file, line: line)   // the sex is never pre-selected
        toggle(app.switches.element(boundBy: 0))
        if researchConsent { toggle(app.switches.element(boundBy: 1)) }
        tap(l.next, file: file, line: line)
        tap(l.instrStart, file: file, line: line)
    }

    private func historyCount(_ l: L) -> Int {
        let title = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", l.history + " (")).firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 5), "history title not found")
        let digits = title.label.filter(\.isNumber)
        return Int(String(digits.map { Character(String($0.wholeNumberValue ?? 0)) })) ?? -1
    }
}
