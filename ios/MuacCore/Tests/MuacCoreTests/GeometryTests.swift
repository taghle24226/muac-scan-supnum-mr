import XCTest
@testable import MuacCore

final class GeometryTests: XCTestCase {
    func testRamanujanCircleIsTwoPiR() {
        XCTAssertEqual(Perimeter.ramanujan(20, 20), 2 * Double.pi * 20, accuracy: 1e-6)
    }

    func testDepthWidthIsExactForPerfectCylinder() {
        // Arm of radius r seen from surface depth Z_s with focal f: width_px = 2 f r / sqrt(Zs^2 + 2 Zs r).
        let conv = ScaleConverter(MeasurementConfig().geometry)
        let r = 20.0, zs = 600.0, f = 1500.0
        let widthPx = 2 * f * r / (zs * zs + 2 * zs * r).squareRoot()
        XCTAssertEqual(conv.depthWidthMm(widthPx: widthPx, zSurfaceMm: zs, focalPx: f), 2 * r, accuracy: 0.01)
    }

    func testWidthEstimatorOnRectangle() {
        let mask = FloatMask.fromBooleans(width: 200, height: 200) { x, y in x >= 60 && x < 140 && y >= 20 && y < 180 }
        let est = WidthEstimator(MeasurementConfig().geometry)
        let m = est.measure(mask: mask, mid: Point2(100, 100), axis: Point2(0, 1), normal: Point2(1, 0), halfSpreadPx: 10)
        XCTAssertNotNil(m)
        XCTAssertEqual(m!.widthPx, 80, accuracy: 0.01)
        XCTAssertEqual(m!.validLines, 5)
    }

    /// Kotlin: `returns null when the mask touches no edge (fills the image)`.
    func testWidthEstimatorRejectsMaskCutByImageBorder() {
        let est = WidthEstimator(MeasurementConfig().geometry)
        let full = FloatMask.fromBooleans(width: 50, height: 50) { _, _ in true }
        XCTAssertNil(est.measure(mask: full, mid: Point2(25, 25), axis: Point2(0, 1), normal: Point2(1, 0), halfSpreadPx: 5))
        let clipped = FloatMask.fromBooleans(width: 50, height: 50) { x, _ in x >= 1 && x <= 35 }
        XCTAssertNil(est.measure(mask: clipped, mid: Point2(20, 25), axis: Point2(0, 1), normal: Point2(1, 0), halfSpreadPx: 5))
    }

    func testViewAngleSweepsAroundAxis() {
        // Arm along +Y in world; camera moves on a circle around it at 600 mm.
        let est = ViewAngleEstimator(armStart: Point3(0, -100, 0), armEnd: Point3(0, 100, 0),
                                     referenceDirection: Point3(600, 0, 0))
        var angles: [Double] = []
        for deg in stride(from: 0.0, through: 60.0, by: 15.0) {
            let a = Angles.toRad(deg)
            let pose = Pose(translation: Point3(600 * cos(a), 0, 600 * sin(a)), rotation: .identity)
            angles.append(est.thetaRad(pose))
        }
        XCTAssertEqual(Angles.toDeg(Angles.coverage(angles)), 60, accuracy: 1e-6)
    }

    func testArmGeometryRejectsLowVisibilityAndShortArm() {
        let cfg = MeasurementConfig().landmarks
        let s = Landmark(point: Point2(100, 100), visibility: 0.9)
        let eLow = Landmark(point: Point2(100, 400), visibility: 0.2)
        XCTAssertEqual(ArmGeometry.frame(shoulder: s, elbow: eLow, imageHeight: 1000, config: cfg), .lowVisibility)
        let eShort = Landmark(point: Point2(100, 120), visibility: 0.9)
        XCTAssertEqual(ArmGeometry.frame(shoulder: s, elbow: eShort, imageHeight: 1000, config: cfg), .armTooShort)
        let eOk = Landmark(point: Point2(100, 400), visibility: 0.9)
        guard case let .ok(frame) = ArmGeometry.frame(shoulder: s, elbow: eOk, imageHeight: 1000, config: cfg) else {
            return XCTFail("expected an arm frame")
        }
        XCTAssertEqual(frame.mid, Point2(100, 250))
        XCTAssertEqual(frame.lengthPx, 300, accuracy: 1e-9)
    }
}
