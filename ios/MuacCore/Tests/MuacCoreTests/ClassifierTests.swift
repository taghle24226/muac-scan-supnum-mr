import XCTest
@testable import MuacCore

final class ClassifierTests: XCTestCase {
    private let cfg = MeasurementConfig()

    /// Same table as the Kotlin ClassifierTest: (MUAC mm, class, tape check).
    func testWhoThresholdsAndBorderlineBand() {
        let rows: [(Double, NutritionClass, Bool)] = [
            (110.0, .sam, false), (111.9, .sam, false), (112.0, .sam, true), (114.0, .sam, true),
            (115.0, .mam, true), (117.0, .mam, true), (118.0, .mam, true), (118.1, .mam, false),
            (121.9, .mam, false), (122.0, .mam, true), (124.0, .mam, true), (125.0, .normal, true),
            (128.0, .normal, true), (128.1, .normal, false), (140.0, .normal, false),
        ]
        for (muac, expected, tape) in rows {
            let r = Classifier.classify(muacMm: muac, oedema: .no, uncertaintyMm: 1.0, config: cfg)
            XCTAssertEqual(r.nutritionClass, expected, "\(muac) mm")
            XCTAssertEqual(r.needsTapeCheck, tape, "\(muac) mm tape check")
            XCTAssertEqual(r.color, Classifier.colorOf(expected))
            XCTAssertFalse(r.decidedByOedema)
        }
    }

    func testColors() {
        XCTAssertEqual(Classifier.classify(muacMm: 100, oedema: .no, uncertaintyMm: 0, config: cfg).color, .red)
        XCTAssertEqual(Classifier.classify(muacMm: 120, oedema: .no, uncertaintyMm: 0, config: cfg).color, .yellow)
        XCTAssertEqual(Classifier.classify(muacMm: 140, oedema: .no, uncertaintyMm: 0, config: cfg).color, .green)
    }

    func testBilateralOedemaOverridesMuac() {
        let r = Classifier.classify(muacMm: 150, oedema: .yes, uncertaintyMm: 10, config: cfg)
        XCTAssertEqual(r.nutritionClass, .sam)
        XCTAssertEqual(r.color, .red)
        XCTAssertTrue(r.decidedByOedema)
        XCTAssertTrue(r.needsTapeCheck)
        XCTAssertFalse(r.incompleteAssessment)
    }

    /// Kotlin: `age and oedema determine eligibility before the MUAC thresholds`.
    func testAgeAndOedemaDetermineEligibilityBeforeThresholds() {
        for age in [5, 60] {
            XCTAssertEqual(Classifier.classify(muacMm: 105, oedema: .unknown, uncertaintyMm: 1, config: cfg, ageMonths: age).nutritionClass, .outOfRange)
            XCTAssertEqual(Classifier.classify(muacMm: 140, oedema: .yes, uncertaintyMm: 1, config: cfg, ageMonths: age).nutritionClass, .sam)
        }
        for age in [6, 59] {
            let pending = Classifier.classify(muacMm: 115, oedema: .unknown, uncertaintyMm: 1, config: cfg, ageMonths: age)
            XCTAssertTrue(pending.incompleteAssessment && pending.needsTapeCheck)
            XCTAssertEqual(pending.color, .neutral)
            XCTAssertEqual(Classifier.classify(muacMm: 114.9, oedema: .unknown, uncertaintyMm: 1, config: cfg, ageMonths: age).nutritionClass, .sam)
        }
        XCTAssertTrue(Classifier.classify(muacMm: 145, oedema: .no, uncertaintyMm: 1, config: cfg, limitedFit: true).needsTapeCheck)
    }

    func testHighUncertaintyAsksForTape() {
        let r = Classifier.classify(muacMm: 140, oedema: .no, uncertaintyMm: 6, config: cfg)
        XCTAssertTrue(r.needsTapeCheck)
        XCTAssertTrue(r.tapeCheckReasons.contains(.highUncertainty))
    }

    func testAgeRange() {
        XCTAssertTrue(Classifier.isAgeInValidRange(ageMonths: 6, config: cfg))
        XCTAssertTrue(Classifier.isAgeInValidRange(ageMonths: 59, config: cfg))
        XCTAssertFalse(Classifier.isAgeInValidRange(ageMonths: 5, config: cfg))
        XCTAssertFalse(Classifier.isAgeInValidRange(ageMonths: 60, config: cfg))
    }
}
