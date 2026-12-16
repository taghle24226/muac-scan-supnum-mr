import Foundation
import MuacCore

/// Time spent in each stage (ms), logged and stored.
struct Timings { var conversionMs = 0, segmentationMs = 0, widthMs = 0, fitMs = 0, totalMs = 0 }

struct MeasurementOutcome {
    var result: MeasurementResult
    var timings: Timings
    /// Median camera-to-arm-surface distance over the keyframes, mm (nil when unknown).
    var distanceMm: Double?
    /// Per captured frame (same order): width, depth and scale found, nil when the frame was not processed
    /// (research archive, Android MeasurementOutcome.diagnostics).
    var diagnostics: [KeyframeDiagnostics?] = []
}

/// Keyframes, MobileSAM masks, widths, KeyFrames, MeasurementPipeline. Budget (< 3 s): the `reducedKeyframes` most spread
/// keyframes are processed first; the others only while the time budget allows. A slow phone falls back to 6 keyframes
/// automatically, a fast one uses all of them.
final class MeasurementOrchestrator {
    private let config: MeasurementConfig
    private let measurer: KeyframeMeasurer
    private let pipeline: MeasurementPipeline

    init(config: MeasurementConfig) {
        self.config = config
        measurer = KeyframeMeasurer(config)
        pipeline = MeasurementPipeline(config)
    }

    func measure(frames: [CapturedFrame], mode: MeasurementMode) async -> MeasurementOutcome {
        await Task.detached(priority: .userInitiated) { self.measureSync(frames: frames, mode: mode) }.value
    }

    /// EXPERIMENTAL standalone ArUco: MobileSAM view by view (never together with another heavy model), arm edges on
    /// each mask, then the multi-view reconstruction (MuacCore StandaloneMeasurement). Mirrors Android.
    func measureStandalone(_ capture: StandaloneCapture) async -> MeasurementOutcome {
        await Task.detached(priority: .userInitiated) { self.measureStandaloneSync(capture) }.value
    }

    private func measureStandaloneSync(_ capture: StandaloneCapture) -> MeasurementOutcome {
        let t0 = Date()
        func ms(_ from: Date) -> Int { Int(Date().timeIntervalSince(from) * 1000) }
        var timings = Timings()
        let sam: ArmSegmenter
        do { sam = try VisionModels.armSegmenter(VisionModels.reference.armSegmentation, config: config) } catch {
            return MeasurementOutcome(result: .rejected(.inferenceFailed, detail: "segmentation model: \(error)"), timings: timings, distanceMm: nil)
        }
        let widths = WidthEstimator(config.geometry)
        var views: [StandaloneAruco.View] = []
        for kv in capture.views {
            let img = kv.payload
            guard !img.resizedArgb.isEmpty,
                  case let .ok(arm) = ArmGeometry.frame(shoulder: kv.shoulder, elbow: kv.elbow, imageHeight: img.height, config: config.landmarks)
            else { continue }
            var t = Date()
            let seg: SamResult
            do {
                seg = try sam.segment(resizedArgb: img.resizedArgb, width: img.width, height: img.height, arm: arm,
                                      prompts: SamTransforms.armPrompts(arm: arm, config: config.landmarks))
            } catch {
                timings.totalMs = ms(t0)
                return MeasurementOutcome(result: .rejected(.inferenceFailed, detail: "\(error)"), timings: timings, distanceMm: nil)
            }
            timings.segmentationMs += ms(t)
            t = Date()
            let v = StandaloneAruco.viewFrom(corners: kv.corners, mask: seg.softMask, arm: arm, widths: widths)
            timings.widthMs += ms(t)
            if let v { views.append(v) }
        }
        let t = Date()
        let result = StandaloneMeasurement.run(views, capture.calibration, config: config)
        timings.fitMs = ms(t)
        timings.totalMs = ms(t0)
        NSLog("MuacScan standalone measurement: \(timings), \(views.count)/\(capture.views.count) views")
        return MeasurementOutcome(result: result, timings: timings, distanceMm: nil)
    }

    private func measureSync(frames: [CapturedFrame], mode: MeasurementMode) -> MeasurementOutcome {
        let t0 = Date()
        func ms(_ from: Date) -> Int { Int(Date().timeIntervalSince(from) * 1000) }
        var timings = Timings()
        let sam: ArmSegmenter
        do { sam = try VisionModels.armSegmenter(VisionModels.reference.armSegmentation, config: config) } catch {
            // As on Android: any model error is an inference failure, never a silently shorter capture.
            return MeasurementOutcome(result: .rejected(.inferenceFailed, detail: "segmentation model: \(error)"), timings: timings, distanceMm: nil)
        }
        var keyframes: [KeyFrame] = []
        var distances: [Double] = []
        var diags = [KeyframeDiagnostics?](repeating: nil, count: frames.count)
        let first = KeyframeSubset.select(thetasRad: frames.map { $0.thetaRad }, n: config.capture.reducedKeyframes)
        let order = first + frames.indices.filter { !first.contains($0) }
        for (n, i) in order.enumerated() {
            let elapsed = ms(t0)
            if n >= first.count && n > 0 && elapsed + elapsed / n > Int(config.capture.processingBudgetMs) {
                NSLog("MuacScan time budget reached after \(n) keyframes (\(elapsed) ms)")
                break
            }
            let f = frames[i]
            guard let arm = f.evaluation.arm, !f.resizedArgb.isEmpty else { continue }
            if mode == .card && f.cardMmPerPx == nil { continue }   // marker hidden on this keyframe
            var t = Date()
            let prompts = SamTransforms.armPrompts(arm: arm, config: config.landmarks)
            let seg: SamResult
            do {
                seg = try sam.segment(resizedArgb: f.resizedArgb, width: f.imageWidth, height: f.imageHeight, arm: arm, prompts: prompts)
            } catch {
                timings.totalMs = ms(t0)
                return MeasurementOutcome(result: .rejected(.inferenceFailed, detail: "\(error)"), timings: timings, distanceMm: nil)
            }
            timings.segmentationMs += ms(t)
            t = Date()
            let (kf, diag) = measurer.measure(mask: seg.softMask, arm: arm, intrinsics: f.intrinsics, thetaRad: f.thetaRad,
                                              quality: QualityFlags(), depth: f.depth, initialZMm: f.evaluation.zSurfaceMm,
                                              cardMmPerPx: f.cardMmPerPx)
            timings.widthMs += ms(t)
            diags[i] = diag
            if let z = diag.zSurfaceMm { distances.append(z) }
            if let kf = kf { keyframes.append(kf) }
        }
        let t = Date()
        let result = pipeline.run(keyframes, mode: mode)
        timings.fitMs = ms(t)
        timings.totalMs = ms(t0)
        NSLog("MuacScan measurement: \(timings), \(keyframes.count) keyframes")
        return MeasurementOutcome(result: result, timings: timings, distanceMm: distances.isEmpty ? nil : Stats.median(distances),
                                  diagnostics: diags)
    }
}

/// Simulated measurement for the iOS Simulator (no camera, no ARKit): a synthetic cylindrical arm is "seen" from 10
/// angles with the pinhole model, then the same MuacCore pipeline runs. It exercises the result, history and export
/// screens; it does NOT exercise MobileSAM, the pose detector or the depth sensor.
enum SimulatedMeasurement {
    enum Case: String, CaseIterable, Identifiable {
        case sam, mam, normal
        var id: String { rawValue }
        var perimeterMm: Double { self == .sam ? 110 : self == .mam ? 120 : 138 }
        var titleKey: String { "simulate_case_\(rawValue)" }
    }

    static func run(_ c: Case, config: MeasurementConfig) -> MeasurementOutcome {
        let r = c.perimeterMm / (2 * Double.pi)
        let axisDistance = 620.0, focal = 1500.0
        let zs = axisDistance - r
        let widthPx = 2 * focal * r / (zs * zs + 2 * zs * r).squareRoot()
        let frames: [KeyFrame] = (0..<10).map { i in
            KeyFrame(widthPx: widthPx, scale: .depth(zSurfaceMm: zs, focalPx: focal, reliablePixels: 150),
                     thetaRad: Angles.toRad(Double(i) * 8))
        }
        let t0 = Date()
        let result = MeasurementPipeline(config).run(frames, mode: .arkit)
        return MeasurementOutcome(result: result, timings: Timings(fitMs: Int(Date().timeIntervalSince(t0) * 1000)), distanceMm: axisDistance - r)
    }
}
