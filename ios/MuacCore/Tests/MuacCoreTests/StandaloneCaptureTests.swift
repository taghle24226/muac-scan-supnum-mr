import Foundation
import XCTest
@testable import MuacCore

/// Standalone ArUco live capture on SIMULATED scenes (same scene and expectations as the Kotlin
/// StandaloneCaptureSessionTest). Logic only: not a physical validation.
final class StandaloneCaptureTests: XCTestCase {
    enum Scene {
        static let k = StandaloneAruco.Calibration(fx: 1000, fy: 1000, cx: 640, cy: 480, distortion: [0.05, -0.02, 0, 0.0005, -0.0003], source: .factory)
        static let w = 1280, h = 960
        static let shoulder = [90.0, 80, 20], elbow = [90.0, -90, 20]
        static let radius = 25.0

        static func camera(_ deg: Double, dist: Double = 420) -> ([Double], [Double]) {
            let a = deg * .pi / 180
            let c = [90 + dist * sin(a), -5, 20 + dist * cos(a)]
            let f = unit(sub([50, -5, 10], c))
            let x = unit(cross(f, [0, 1, 0]))
            let y = cross(f, x)
            return (x + y + f, c)
        }
        static func project(_ p: [Double], _ cam: ([Double], [Double])) -> Point2 {
            let (r, c) = cam
            let d = sub(p, c)
            let pc = (0..<3).map { i in (0..<3).reduce(0.0) { $0 + r[3 * i + $1] * d[$1] } }
            return StandaloneAruco.project(pc, k)
        }
        static func edges(_ cam: ([Double], [Double])) -> (Point2, Point2) {
            let c = cam.1, mid = [90.0, -5, 20]
            let dx = c[0] - mid[0], dz = c[2] - mid[2]
            let d = (dx * dx + dz * dz).squareRoot(), base = atan2(dz, dx), off = acos(radius / d)
            let p = [base + off, base - off].map { [mid[0] + radius * cos($0), mid[1], mid[2] + radius * sin($0)] }
            return (project(p[0], cam), project(p[1], cam))
        }
        static func frame(_ deg: Double, _ t: Int64, cardShift: [Double] = [0, 0, 0], calibration: StandaloneAruco.Calibration? = k,
                          brightness: Double? = 120, blur: Double? = 300, sleeve: Double? = 0, corners: Bool = true,
                          shoulderOffsetPx: Double = 0, elbowVisibility: Double = 0.95, dist: Double = 420) -> StandaloneFrame {
            let cam = camera(deg, dist: dist)
            let s = project(shoulder, cam)
            let cs = corners ? StandaloneAruco.markerObjectPoints(50).map { project(add($0, cardShift), cam) } : nil
            return StandaloneFrame(timestampMs: t, imageWidth: w, imageHeight: h, calibration: calibration, corners: cs,
                                   shoulder: Landmark(point: Point2(s.x, s.y + shoulderOffsetPx), visibility: 0.95),
                                   elbow: Landmark(point: project(elbow, cam), visibility: elbowVisibility),
                                   brightness: brightness, blurVariance: blur, sleeveFraction: sleeve)
        }
        static func sub(_ a: [Double], _ b: [Double]) -> [Double] { (0..<3).map { a[$0] - b[$0] } }
        static func add(_ a: [Double], _ b: [Double]) -> [Double] { (0..<3).map { a[$0] + b[$0] } }
        static func cross(_ a: [Double], _ b: [Double]) -> [Double] { [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]] }
        static func unit(_ a: [Double]) -> [Double] { let n = a.reduce(0) { $0 + $1 * $1 }.squareRoot(); return a.map { $0 / n } }
    }

    private func session(_ cfg: MeasurementConfig = MeasurementConfig()) -> StandaloneCaptureSession<Double> { StandaloneCaptureSession(config: cfg) }

    func testFullSweepEndsWithRealCountsAndMeasures() throws {
        let s = session()
        var live = StandaloneLive(), t: Int64 = 0
        for deg in stride(from: -25.0, through: 25.0, by: 5.0) { live = s.onFrame(Scene.frame(deg, t)) { deg }; t += 200 }
        XCTAssertTrue(live.done)
        XCTAssertEqual(live.validViews, 10)
        XCTAssertTrue((40.0...50.0).contains(live.coverageDeg!), "\(String(describing: live.coverageDeg))")
        XCTAssertTrue((300.0...500.0).contains(live.cameraToCardMm!))
        let views = s.views.map { v -> StandaloneAruco.View in
            let (l, r) = Scene.edges(Scene.camera(v.payload))
            return StandaloneAruco.View(corners: v.corners, edgeLeft: l, edgeRight: r, shoulder: v.shoulder.point, elbow: v.elbow.point)
        }
        guard case .success(let ok) = StandaloneMeasurement.run(views, s.sessionCalibration!) else { return XCTFail("rejected") }
        XCTAssertEqual(ok.rawPerimeterMm, 2 * .pi * Scene.radius, accuracy: 0.5)
        XCTAssertEqual(ok.mode, .standaloneAruco)
        XCTAssertGreaterThanOrEqual(ok.uncertaintyMm, MeasurementConfig().uncertainty.standaloneFloorMm)
    }

    func testCoverageUnknownBeforeTwoViews() {
        let live = session().onFrame(Scene.frame(0, 0)) { 0 }
        XCTAssertEqual(live.validViews, 1)
        XCTAssertNil(live.coverageDeg)
        XCTAssertEqual(live.instruction, .turnAround)
    }

    func testMissingMarkerKeepsNothing() {
        let live = session().onFrame(Scene.frame(0, 0, corners: false)) { 0 }
        XCTAssertEqual(live.instruction, .showCard)
        XCTAssertFalse(live.markerFound)
        XCTAssertNil(live.cameraToCardMm)
        XCTAssertEqual(live.validViews, 0)
    }

    func testCardMovedIsRefusedThenFails() {
        let s = session()
        var t: Int64 = 0
        for deg in [-25.0, -20, -15, -10] { _ = s.onFrame(Scene.frame(deg, t)) { deg }; t += 200 }
        var live = StandaloneLive()
        for (n, deg) in [-5.0, 0, 5, 10, 15].enumerated() {
            live = s.onFrame(Scene.frame(deg, t, cardShift: [0, 30, 0])) { deg }; t += 200
            if n < 4 { XCTAssertEqual(live.instruction, .keepArmStill) }
        }
        XCTAssertEqual(s.views.count, 4)
        XCTAssertEqual(live.failure, .armOrCardMoved)
    }

    func testSubjectMotionRefusesTheView() {
        let s = session()
        _ = s.onFrame(Scene.frame(-10, 0)) { -10 }
        _ = s.onFrame(Scene.frame(-5, 200)) { -5 }
        XCTAssertEqual(s.onFrame(Scene.frame(0, 400, shoulderOffsetPx: 60)) { 0 }.instruction, .keepArmStill)
        XCTAssertEqual(s.views.count, 2)
    }

    func testClothedPartialDarkBlurredAreRefused() {
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, sleeve: 0.6)) { 0 }.instruction, .uncoverArm)
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, sleeve: nil)) { 0 }.instruction, .uncoverArm)
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, elbowVisibility: 0.1)) { 0 }.instruction, .showArm)
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, brightness: 20)) { 0 }.instruction, .moreLight)
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, brightness: 250)) { 0 }.instruction, .goToShade)
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, blur: 10)) { 0 }.instruction, .holdStill)
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, dist: 1100)) { 0 }.instruction, .moveCloser)
    }

    func testSameAngleNotCountedTwiceAndCoverageFailure() {
        let s = session()
        for i in 0..<10 { _ = s.onFrame(Scene.frame(0, Int64(i) * 200)) { 0 } }
        XCTAssertEqual(s.views.count, 1)
        var cfg = MeasurementConfig(); cfg.standalone.maxViews = 3
        let s2 = session(cfg)
        var live = StandaloneLive()
        for (i, deg) in [0.0, 5, 10, 15].enumerated() { live = s2.onFrame(Scene.frame(deg, Int64(i) * 200)) { deg } }
        XCTAssertEqual(live.failure, .coverageTooSmall)
    }

    func testCalibrationInterruptionTimeout() {
        XCTAssertEqual(session().onFrame(Scene.frame(0, 0, calibration: nil)) { 0 }.failure, .calibrationUnavailable)
        let s = session()
        _ = s.onFrame(Scene.frame(0, 0)) { 0 }
        var z = Scene.k; z.fx *= 1.02; z.fy *= 1.02
        XCTAssertEqual(s.onFrame(Scene.frame(5, 200, calibration: z)) { 5 }.failure, .calibrationChanged)
        let s2 = session()
        _ = s2.onFrame(Scene.frame(0, 0)) { 0 }
        XCTAssertEqual(s2.interrupt().failure, .interrupted)
        XCTAssertEqual(s2.views.count, 0)
        XCTAssertEqual(s2.onFrame(Scene.frame(10, 400)) { 10 }.failure, .interrupted)
        s2.reset()
        XCTAssertEqual(s2.onFrame(Scene.frame(10, 600)) { 10 }.validViews, 1)
        let s3 = session()
        _ = s3.onFrame(Scene.frame(0, 0, corners: false)) { 0 }
        XCTAssertEqual(s3.onFrame(Scene.frame(0, MeasurementConfig().standalone.timeoutMs + 1, corners: false)) { 0 }.failure, .timeout)
    }

    func testModes() {
        let noAr = DeviceCapabilities(arSupported: false, arDepth: nil, calibration: .available, segmentation: true)
        let o = CaptureModes.options(noAr)
        XCTAssertEqual(o.first { $0.mode == .arkit }?.reasons, [.arNotSupported])
        XCTAssertTrue(o.first { $0.mode == .standaloneAruco }!.available)
        XCTAssertNil(CaptureModes.resolve(.auto, o), "auto never selects the experimental mode")
        XCTAssertEqual(CaptureModes.resolve(.standaloneAruco, o), .standaloneAruco)
        let noCal = CaptureModes.options(DeviceCapabilities(arSupported: true, arDepth: false, calibration: .noDistortion, segmentation: true))
        XCTAssertEqual(noCal.first { $0.mode == .standaloneAruco }?.reasons, [.noFactoryDistortion])
        XCTAssertEqual(CaptureModes.resolve(.auto, noCal), .card)
        XCTAssertNil(CaptureModes.resolve(.standaloneAruco, noCal))
        let noSam = CaptureModes.options(DeviceCapabilities(arSupported: true, arDepth: true, calibration: .available, segmentation: false))
        XCTAssertTrue(noSam.allSatisfy { $0.reasons.contains(.segmentationMissing) })
    }

    func testStreamIntrinsicsAndPhoneCalibration() {
        let k = CameraCalibration.toStream(fx: 3000, fy: 3000, cx: 2016, cy: 1512, refW: 4032, refH: 3024, streamW: 1920, streamH: 1080)
        let s = 1920.0 / 4032, offY = (3024 - 4032 * 9.0 / 16) / 2
        for (a, b) in zip(k, [3000 * s, 3000 * s, 2016 * s, (1512 - offY) * s]) { XCTAssertEqual(a, b, accuracy: 1e-9) }
        let n = CameraCalibration.toStream(fx: 1000, fy: 1000, cx: 600, cy: 400, refW: 1200, refH: 800, streamW: 600, streamH: 600)
        for (a, b) in zip(n, [750.0, 750, 300, 300]) { XCTAssertEqual(a, b, accuracy: 1e-9) }
        let cfg = MeasurementConfig().standalone, d = [0.1, -0.2, 0.05, 0.001, 0]
        XCTAssertEqual(CameraCalibration.fromPhone(intrinsics: nil, distortion: d, correctionApplied: false, refW: 4000, refH: 3000, streamW: 1280, streamH: 960, cfg: cfg).status, .noIntrinsics)
        XCTAssertEqual(CameraCalibration.fromPhone(intrinsics: [3000, 3000, 2000, 1500, 0], distortion: nil, correctionApplied: false, refW: 4000, refH: 3000, streamW: 1280, streamH: 960, cfg: cfg).status, .noDistortion)
        XCTAssertEqual(CameraCalibration.fromPhone(intrinsics: [3000, 3000, 2000, 1500, 3], distortion: d, correctionApplied: false, refW: 4000, refH: 3000, streamW: 1280, streamH: 960, cfg: cfg).status, .skewed)
        let ok = CameraCalibration.fromPhone(intrinsics: [3000, 3000, 2000, 1500, 0], distortion: d, correctionApplied: false, refW: 4000, refH: 3000, streamW: 1280, streamH: 960, cfg: cfg)
        XCTAssertEqual(ok.status, .available)
        XCTAssertEqual(ok.calibration!.fx, 960, accuracy: 1e-9)
    }

    /// Apple lens table generated from a known radial Brown-Conrady about the principal point → coefficients recovered.
    func testLensTableConversion() throws {
        let (w, h, fx, cx, cy) = (4032, 3024, 3000.0, 2016.0, 1512.0)
        let (k1, k2, k3) = (0.08, -0.15, 0.06)
        let centre = Point2(cx, cy)
        let rMax = Point2(0, 0).distance(to: centre)
        let table = (0..<42).map { i -> Double in
            let r = rMax * Double(i) / 41 / fx
            let r2 = r * r
            return k1 * r2 + k2 * r2 * r2 + k3 * r2 * r2 * r2
        }
        let fit = try XCTUnwrap(CameraCalibration.fromLensTable(table, distortionCentre: centre, fx: fx, fy: fx, cx: cx, cy: cy, width: w, height: h))
        XCTAssertLessThan(fit.maxErrorPx, 0.3)
        XCTAssertEqual(fit.coefficients[0], k1, accuracy: 0.01)
        XCTAssertEqual(fit.coefficients[3], 0, accuracy: 1e-4)
        // Distortion centre far from the principal point: Brown-Conrady about (cx, cy) cannot follow → large error reported.
        let off = try XCTUnwrap(CameraCalibration.fromLensTable(table.map { $0 * 4 }, distortionCentre: Point2(cx + 300, cy - 200), fx: fx, fy: fx, cx: cx, cy: cy, width: w, height: h))
        XCTAssertGreaterThan(off.maxErrorPx, MeasurementConfig().standalone.maxDistortionConversionErrorPx)
    }

    func testRejectionsBecomeRefusals() {
        guard case .rejected(let r, _) = StandaloneMeasurement.run([], Scene.k) else { return XCTFail() }
        XCTAssertEqual(r, .notEnoughKeyframes)
        let unknown = StandaloneAruco.Calibration(fx: 1000, fy: 1000, cx: 640, cy: 480, distortion: nil, source: .unknown)
        guard case .rejected(let r2, _) = StandaloneMeasurement.run([], unknown) else { return XCTFail() }
        XCTAssertEqual(r2, .calibrationUnavailable)
    }
}
