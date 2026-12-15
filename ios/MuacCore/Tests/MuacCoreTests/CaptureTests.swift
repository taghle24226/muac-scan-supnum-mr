import XCTest
@testable import MuacCore

final class CaptureTests: XCTestCase {
    private let cfg = MeasurementConfig().capture

    private func report(green: Bool, failed: Set<QualityCheck> = []) -> QualityReport {
        green ? QualityReport(message: .perfect, failed: [])
              : QualityReport(message: .holdStill, failed: failed.isEmpty ? [.blur] : failed)
    }

    func testSelectorKeepsSpacedFramesOnly() {
        let s = KeyFrameSelector<Int>(cfg)
        XCTAssertTrue(s.offer(thetaRad: 0, payload: 0))
        XCTAssertFalse(s.offer(thetaRad: Angles.toRad(2), payload: 1))
        XCTAssertTrue(s.offer(thetaRad: Angles.toRad(5), payload: 2))
        XCTAssertEqual(s.count, 2)
    }

    func testSelectorStopsAtMaxKeyframes() {
        let s = KeyFrameSelector<Int>(cfg)
        for i in 0..<20 { s.offer(thetaRad: Angles.toRad(Double(i) * 6), payload: i) }
        XCTAssertEqual(s.count, cfg.maxKeyframes)
        XCTAssertTrue(s.isFull)
    }

    func testMachineGoesThroughReadyCapturingProcessing() {
        let m = CaptureStateMachine<Int>(cfg)
        var t: Int64 = 0
        XCTAssertEqual(m.onFrame(report(green: true), nowMs: t, thetaRad: 0, payload: { 0 }), .ready(greenSinceMs: 0, misses: 0))
        t += cfg.greenHoldMs
        guard case .capturing = m.onFrame(report(green: true), nowMs: t, thetaRad: 0, payload: { 0 }) else {
            return XCTFail("capture should start after the green hold")
        }
        // 12 frames, 6 degrees apart (66 degrees > target coverage 60): completes before the time limit.
        var last = m.state
        for i in 1...12 {
            t += 50
            last = m.onFrame(report(green: true), nowMs: t, thetaRad: Angles.toRad(Double(i) * 6), payload: { i })
            if last == .processing { break }
        }
        XCTAssertEqual(last, .processing)
        XCTAssertEqual(m.onProcessingFinished(success: true), .done)
    }

    func testOneFlickeringFrameDoesNotRestartTheHold() {
        let m = CaptureStateMachine<Int>(cfg)
        m.onFrame(report(green: true), nowMs: 0, thetaRad: 0, payload: { 0 })
        let s = m.onFrame(report(green: false), nowMs: 100, thetaRad: 0, payload: { 0 })
        XCTAssertEqual(s, .ready(greenSinceMs: 0, misses: 1))
        // A second non-green frame exceeds the grace: back to adjusting.
        let s2 = m.onFrame(report(green: false), nowMs: 200, thetaRad: 0, payload: { 0 })
        if case .adjusting = s2 {} else { XCTFail("expected adjusting, got \(s2)") }
    }

    func testTrackingLostDuringCaptureFails() {
        let m = CaptureStateMachine<Int>(cfg)
        m.onFrame(report(green: true), nowMs: 0, thetaRad: 0, payload: { 0 })
        m.onFrame(report(green: true), nowMs: cfg.greenHoldMs, thetaRad: 0, payload: { 0 })
        let s = m.onFrame(report(green: false, failed: [.tracking]), nowMs: cfg.greenHoldMs + 50, thetaRad: nil, payload: { 0 })
        XCTAssertEqual(s, .failed(.trackingLost))
    }

    func testSearchTimeout() {
        let m = CaptureStateMachine<Int>(cfg)
        m.onFrame(report(green: false, failed: [.armVisible]), nowMs: 0, thetaRad: nil, payload: { 0 })
        let s = m.onFrame(report(green: false, failed: [.armVisible]), nowMs: cfg.searchTimeoutMs, thetaRad: nil, payload: { 0 })
        XCTAssertEqual(s, .failed(.searchTimeout))
    }

    func testAnnouncerRespectsIntervalAndRepeat() {
        let a = GuidanceAnnouncer(MeasurementConfig().guidance)
        XCTAssertEqual(a.offer(.moveCloser, nowMs: 0), .moveCloser)
        XCTAssertNil(a.offer(.moveBack, nowMs: 1000))      // within the 2 s interval
        XCTAssertNil(a.offer(.moveCloser, nowMs: 3000))    // same message before 6 s
        XCTAssertEqual(a.offer(.moveBack, nowMs: 3000), .moveBack)
        XCTAssertEqual(a.offer(.moveBack, nowMs: 9100), .moveBack)
    }

    func testArmTargetGuidePlacement() {
        let cfg = MeasurementConfig()
        let zone = TargetZone(center: Point2(500, 800), lengthPx: 400, widthPx: 160)
        XCTAssertEqual(ArmTargetGuide.placement(zone: zone, shoulder: nil, elbow: nil, config: cfg), .none)
        XCTAssertEqual(ArmTargetGuide.placement(zone: zone, shoulder: Point2(500, 600), elbow: Point2(505, 1000), config: cfg), .ok)
        XCTAssertEqual(ArmTargetGuide.placement(zone: zone, shoulder: Point2(100, 100), elbow: Point2(105, 500), config: cfg), .offCenter)
        XCTAssertEqual(ArmTargetGuide.placement(zone: zone, shoulder: Point2(300, 700), elbow: Point2(700, 900), config: cfg), .tilted)
    }

    func testKeyframeSubsetSpreadsEvenly() {
        let thetas = (0..<12).map { Angles.toRad(Double($0) * 6) }
        let idx = KeyframeSubset.select(thetasRad: thetas, n: 6)
        XCTAssertEqual(idx.count, 6)
        XCTAssertEqual(idx.first, 0)
        XCTAssertEqual(idx.last, 11)
    }
}
