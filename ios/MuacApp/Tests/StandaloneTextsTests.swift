import XCTest
import MuacCore
@testable import MuacScan

/// Every standalone ArUco instruction, failure, refusal and mode reason has a French and an Arabic text (no raw key
/// shown), and the simulator (no camera) reports the mode as unavailable with its reason, never as available.
final class StandaloneTextsTests: XCTestCase {
    private func strings(_ lang: String) -> [String: String] {
        let path = Bundle(for: Self.self).path(forResource: lang, ofType: "lproj")
            ?? Bundle.main.path(forResource: lang, ofType: "lproj")!
        return NSDictionary(contentsOfFile: path + "/Localizable.strings") as! [String: String]
    }

    func testEveryKeyIsTranslated() {
        let instructions: [StandaloneInstruction] = [.showCard, .cardUnreliable, .moveCloser, .moveBack, .showArm, .moreLight,
                                                     .goToShade, .holdStill, .uncoverArm, .keepArmStill, .turnAround, .done, .failed]
        let failures: [StandaloneFailure] = [.timeout, .armOrCardMoved, .calibrationChanged, .calibrationUnavailable, .interrupted, .coverageTooSmall]
        let reasons: [ModeUnavailable] = [.arNotSupported, .arNotChecked, .noDepth, .depthNotChecked, .noCamera, .calibrationNotChecked,
                                          .noFactoryIntrinsics, .noFactoryDistortion, .distortionCorrectionForced, .calibrationSkewed,
                                          .distortionConversionImprecise, .segmentationMissing]
        var keys = instructions.map(StandaloneTexts.instructionKey) + failures.map(StandaloneTexts.failureKey) + reasons.map(ModeTexts.reasonKey)
        keys += [MeasurementMode.arkit, .card, .standaloneAruco].map(ModeTexts.nameKey)
        keys += ["rejected_calibration", "rejected_moved", "rejected_card_far", "rejected_coverage", "rejected_section", "result_standalone_note"]
        for lang in ["fr", "ar"] {
            let table = strings(lang)
            for k in keys { XCTAssertFalse((table[k] ?? "").isEmpty, "\(lang): \(k) missing") }
        }
    }

    func testSimulatorHasNoStandaloneCamera() {
        #if targetEnvironment(simulator)
        let info = StandaloneCameraInfo.probe()
        XCTAssertEqual(info.status, .noCamera)
        let o = ModeTexts.detect().first { $0.mode == .standaloneAruco }!
        XCTAssertFalse(o.available)
        XCTAssertEqual(ModeTexts.calibrationReasonKey(.noCamera), "mode_reason_no_camera")
        XCTAssertEqual(ModeTexts.calibrationReasonKey(.conversionImprecise), "mode_reason_conversion")
        #endif
    }
}
