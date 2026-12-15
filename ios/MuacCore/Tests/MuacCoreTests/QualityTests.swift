import XCTest
@testable import MuacCore

final class QualityTests: XCTestCase {
    private let checker = QualityChecker(MeasurementConfig())

    private func good() -> LiveFrameInput {
        LiveFrameInput(tracking: true, brightness: 130, armDetected: true, sleeveFraction: 0.05,
                       distanceMm: 600, obliquityDeg: 10, blurVariance: 300)
    }

    func testAllGreenIsPerfect() {
        let r = checker.evaluate(good(), mode: .arkit)
        XCTAssertTrue(r.allGreen)
        XCTAssertEqual(r.message, .perfect)
    }

    func testPriorityTrackingBeforeEverything() {
        var i = good()
        i.tracking = false
        i.brightness = 10
        i.blurVariance = 1
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .notTracking)
    }

    func testMissingValuesAreFailures() {
        var i = good()
        i.distanceMm = nil
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .noDepth)
        i = good()
        i.blurVariance = nil
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .holdStill)
    }

    func testDistanceMessages() {
        var i = good()
        i.distanceMm = 800
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .moveCloser)
        i.distanceMm = 400
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .moveBack)
    }

    func testPreciseArmMessages() {
        var i = good()
        i.armDetected = false
        i.armProblem = .wrongArm
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .wrongArm)
        i.armProblem = .elbowHidden
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .showElbow)
        i.armProblem = nil
        XCTAssertEqual(checker.evaluate(i, mode: .arkit).message, .showLeftArm)
    }

    func testCardModeNeedsMarker() {
        var i = good()
        i.distanceMm = nil
        XCTAssertEqual(checker.evaluate(i, mode: .card).message, .showCard)
        i.markerDetected = true
        XCTAssertTrue(checker.evaluate(i, mode: .card).allGreen)
    }

    func testAdultConfigOnlyChangesArmSize() {
        let a = MeasurementConfig.adultTestConfig
        let d = MeasurementConfig.default
        XCTAssertFalse(a.landmarks.useNegativePrompts)
        XCTAssertEqual(a.fit.maxSemiAxisMm, 90)
        XCTAssertEqual(a.guidance.guideUpperArmMm, 300)
        XCTAssertEqual(a.quality, d.quality)
        XCTAssertEqual(a.calibration, d.calibration)
    }
}
