import XCTest
@testable import MuacCore

/// Mask + arm frame → standalone view (same cases as the Kotlin StandaloneArucoViewTest).
final class StandaloneArucoViewTests: XCTestCase {
    private let widths = WidthEstimator(MeasurementConfig.default.geometry)
    private let arm = ArmFrame(shoulder: Point2(130, 20), elbow: Point2(130, 180), mid: Point2(130, 100),
                               axis: Point2(0, 1), normal: Point2(1, 0), lengthPx: 160)
    private let corners = [Point2(10, 10), Point2(70, 10), Point2(70, 70), Point2(10, 70)]

    func testEdgesOfAVerticalBand() throws {
        let mask = FloatMask.supersampled(width: 240, height: 200) { x, _ in x >= 100.3 && x <= 160.7 }
        let v = try XCTUnwrap(StandaloneAruco.viewFrom(corners: corners, mask: mask, arm: arm, widths: widths))
        XCTAssertEqual(v.edgeLeft.x, 100.3, accuracy: 0.25) // pixel-sampled mask, as WidthEstimator
        XCTAssertEqual(v.edgeRight.x, 160.7, accuracy: 0.25)
        XCTAssertEqual(v.edgeLeft.y, 100, accuracy: 1e-9)
        XCTAssertEqual(v.shoulder, arm.shoulder)
        XCTAssertEqual(v.elbow, arm.elbow)
    }

    func testNoViewWithoutBorderOrMarker() {
        let empty = FloatMask.supersampled(width: 240, height: 200) { _, _ in false }
        XCTAssertNil(StandaloneAruco.viewFrom(corners: corners, mask: empty, arm: arm, widths: widths))
        let full = FloatMask.supersampled(width: 240, height: 200) { _, _ in true }
        XCTAssertNil(StandaloneAruco.viewFrom(corners: corners, mask: full, arm: arm, widths: widths))
        let band = FloatMask.supersampled(width: 240, height: 200) { x, _ in x >= 100.3 && x <= 160.7 }
        XCTAssertNil(StandaloneAruco.viewFrom(corners: Array(corners.prefix(3)), mask: band, arm: arm, widths: widths))
    }
}
