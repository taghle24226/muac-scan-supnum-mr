import XCTest
import MuacCore
@testable import MuacScan

/// Without ONNX Runtime (pods not built, see ios/scripts/setup_ios.sh), the app must REFUSE a camera measurement with a
/// visible reason, never return a number. Run in a build without ONNX Runtime (MUAC_ORT_PODS pointing to an empty folder);
/// with ONNX Runtime present, the test checks the opposite (MobileSAM is reported available).
final class MissingRuntimeTests: XCTestCase {
    func testMeasurementIsRefusedWithoutSegmentationRuntime() async throws {
        let config = MeasurementConfig.default
        let status = VisionModels.unavailableReason(ModelCatalog.byId(ModelCatalog.mobileSam)!)
        if SamSegmenter.runtimeAvailable {
            XCTAssertNil(status, "ONNX Runtime present: MobileSAM must be reported available")
            return
        }
        XCTAssertNotNil(status, "the diagnostic screen must say why MobileSAM is unavailable")
        let outcome = await MeasurementOrchestrator(config: config).measure(frames: [], mode: .arkit)
        guard case .rejected(let reason, let detail) = outcome.result else {
            return XCTFail("a measurement was produced without the segmentation model: \(outcome.result)")
        }
        XCTAssertEqual(reason, .inferenceFailed)
        print("MISSING_RUNTIME refused: \(reason.rawValue) — \(detail)")
    }
}
