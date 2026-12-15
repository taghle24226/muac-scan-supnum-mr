import XCTest
@testable import MuacCore

/// Ports of the Kotlin EllipseFitterTest and MeasurementPipelineTest cases added on main (December 2026):
/// semi-axis bounds, coverage, linear solver tolerance, minimum number of views.
final class FitAndPipelineTests: XCTestCase {
    private let cfg = MeasurementConfig()
    private var fitter: EllipseFitter { EllipseFitter(fit: cfg.fit, capture: cfg.capture, uncertainty: cfg.uncertainty) }

    /// Orthographic width of an ellipse seen from angle t (Kotlin Synthetic.orthoWidth).
    private func orthoWidth(_ a: Double, _ b: Double, _ phi: Double, _ t: Double) -> Double {
        let c = cos(t - phi), s = sin(t - phi)
        return 2 * (a * a * c * c + b * b * s * s).squareRoot()
    }

    private func observations(_ a: Double, _ b: Double, _ phi: Double, _ fromDeg: Double, _ toDeg: Double, _ n: Int) -> [WidthObservation] {
        (0..<n).map { i in
            let t = Angles.toRad(fromDeg + (toDeg - fromDeg) * Double(i) / Double(n - 1))
            return WidthObservation(thetaRad: t, widthMm: orthoWidth(a, b, phi, t))
        }
    }

    func testSmallCircularAndEccentricPhantomsStayInsideFitRange() {
        let scale = 92.0 / Perimeter.ramanujan(17, 12)
        for (a, b, truth) in [(14.324, 14.324, 90.0), (17 * scale, 12 * scale, 92.0)] {
            let fit = fitter.fit(observations(a, b, 0.3, -60, 90, 12))
            XCTAssertEqual(fit.perimeterMm, truth, accuracy: 0.05)
            XCTAssertFalse(fit.boundActive)
        }
    }

    func testConstraintsKeepSemiAxesInRangeAndFlagTheBound() {
        // Both axes of this phantom are below the configured floor.
        let fit = fitter.fit(observations(10, 8, 0, 0, 90, 8))
        XCTAssertTrue(fit.b >= cfg.fit.minSemiAxisMm - 1e-12 && fit.a <= cfg.fit.maxSemiAxisMm + 1e-12)
        XCTAssertTrue(fit.b <= fit.a)
        XCTAssertTrue(fit.boundActive && fit.perimeterSigmaMm >= cfg.uncertainty.circularModelPenaltyMm)
    }

    func testLinearSolverToleranceIsRelative() {
        for scale in [1e-18, 1e18] {
            var diagonal = (0..<3).map { i in (0..<3).map { j in i == j ? scale : 0.0 } }
            let rhs = [scale, scale, scale]
            XCTAssertTrue(Linear.solve3(diagonal, rhs)!.allSatisfy { abs($0 - 1) < 1e-12 })
            diagonal[2][2] *= 1e-13
            XCTAssertNil(Linear.solve3(diagonal, rhs))
        }
        XCTAssertNil(Linear.solve3([[1, 2, 3], [2, 4, 6], [0, 0, 1]], [1, 2, 3]))
    }

    /// Kotlin: half the views fail quality -> fewer than the minimum number of views -> rejected.
    func testFilteredViewsBelowMinimumAreRejected() {
        let r = 20.0, focal = 1450.0, axis = 620.0
        let zs = axis - r
        let widthPx = 2 * focal * r / (zs * zs + 2 * zs * r).squareRoot()
        let frames = (0..<10).map { i in
            KeyFrame(widthPx: widthPx, scale: .depth(zSurfaceMm: zs, focalPx: focal, reliablePixels: 120),
                     thetaRad: Angles.toRad(Double(i) * 80 / 9), quality: QualityFlags(blurOk: i < 5))
        }
        guard case let .rejected(reason, _) = MeasurementPipeline().run(frames, mode: .arkit) else { return XCTFail("accepted") }
        XCTAssertEqual(reason, .notEnoughKeyframes)
        guard case .success = MeasurementPipeline().run(frames.map { var k = $0; k.quality = QualityFlags(); return k }, mode: .arkit)
        else { return XCTFail("10 good views must succeed") }
    }
}
