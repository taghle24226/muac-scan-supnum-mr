import XCTest
@testable import MuacCore

final class MaskAndDepthTests: XCTestCase {
    func testEllipseKernelMatchesOpenCv() {
        // OpenCV MORPH_ELLIPSE: 3x3 is a cross (5 offsets), 5x5 has 17 (values computed from the OpenCV formula).
        XCTAssertEqual(MaskOps.ellipseKernel(size: 3).count, 5)
        XCTAssertEqual(MaskOps.ellipseKernel(size: 5).count, 17)
        XCTAssertEqual(MaskOps.ellipseKernel(size: 1).count, 1)
    }

    func testOpeningRemovesIsolatedPixelAndKeepsComponentAtMid() {
        let w = 40, h = 40
        var m = [Bool](repeating: false, count: w * h)
        for y in 10..<30 { for x in 12..<28 { m[y * w + x] = true } }   // arm
        m[2 * w + 2] = true                                           // speck
        let c = MaskOps.clean(m, w, h, mid: Point2(20, 20), kernelSize: 5)
        XCTAssertFalse(c[2 * w + 2])
        XCTAssertTrue(c[20 * w + 20])
    }

    func testComponentFallsBackToLargestWhenPointIsBackground() {
        let w = 30, h = 10
        var m = [Bool](repeating: false, count: w * h)
        for x in 2..<6 { m[5 * w + x] = true }       // 4 px
        for x in 15..<25 { m[5 * w + x] = true }     // 10 px
        let c = MaskOps.componentContaining(m, w, h, point: Point2(0, 0))
        XCTAssertFalse(c[5 * w + 3])
        XCTAssertTrue(c[5 * w + 20])
    }

    func testSoftMaskKeepsInteriorAboveEdgeThreshold() {
        let w = 10, h = 10
        let clean = [Bool](repeating: true, count: w * h)
        let logits = [Float](repeating: -5, count: w * h)   // sigmoid ~ 0.007, would break scan lines
        let soft = MaskOps.softMaskFromLogits(logits: logits, cleanMask: clean, width: w, height: h)
        XCTAssertGreaterThan(soft[5, 5], 0.5)
    }

    func testSamPromptsAndPadding() {
        let arm = ArmFrame(shoulder: Point2(100, 100), elbow: Point2(100, 400), mid: Point2(100, 250),
                           axis: Point2(0, 1), normal: Point2(-1, 0), lengthPx: 300)
        let p = SamTransforms.armPrompts(arm: arm, config: MeasurementConfig().landmarks)
        XCTAssertEqual(p.points.count, 5)
        XCTAssertEqual(p.labels.filter { $0 == SamTransforms.labelNegative }.count, 2)
        XCTAssertEqual(SamTransforms.resizedSize(width: 2000, height: 1000, target: 1024).0, 1024)
        XCTAssertEqual(SamTransforms.resizedSize(width: 2000, height: 1000, target: 1024).1, 512)
    }

    func testDepthSamplerMedianAndDenseFallback() {
        let w = 20, h = 20
        let sampler = DepthSampler(MeasurementConfig().depth, edgeThreshold: 0.5)
        // Confident raw depth of 600 mm everywhere.
        let raw = DepthMap(width: w, height: h, depthMm: [Int](repeating: 600, count: w * h),
                           confidence: [Int](repeating: 255, count: w * h))
        let s = sampler.sampleRegion(raw, imageWidth: 200, imageHeight: 200) { _, _ in true }
        XCTAssertEqual(s?.medianMm, 600)
        XCTAssertEqual(s?.dense, false)
        // No confident raw pixels: falls back to the dense map.
        let sparse = DepthMap(width: w, height: h, depthMm: [Int](repeating: 600, count: w * h),
                              confidence: [Int](repeating: 0, count: w * h), denseMm: [Int](repeating: 620, count: w * h))
        let d = sampler.sampleRegion(sparse, imageWidth: 200, imageHeight: 200) { _, _ in true }
        XCTAssertEqual(d?.medianMm, 620)
        XCTAssertEqual(d?.dense, true)
    }

    /// Kotlin DepthSamplerTest: `off centre strip inside centred crop samples the arm and excludes the background`.
    func testDepthUvMappingOffCentreStrip() {
        let sampler = DepthSampler(MeasurementConfig().depth, edgeThreshold: 0.5)
        // Four depth columns cover image x=[25,75), with centres at 31.25, 43.75, 56.25, 68.75.
        let depth = DepthMap(width: 4, height: 2, depthMm: [600, 900, 900, 900, 600, 900, 900, 900],
                             confidence: [Int](repeating: 255, count: 8), uvOriginX: -0.5, uvScaleX: 2)
        let arm = sampler.sampleAround(depth, imageWidth: 100, imageHeight: 2, center: Point2(31.25, 1), halfWindowPx: 1)
        XCTAssertEqual(arm?.medianMm, 600)
        XCTAssertEqual(arm?.reliablePixels, 2)
        XCTAssertNil(sampler.sampleAround(depth, imageWidth: 100, imageHeight: 2, center: Point2(12.5, 1), halfWindowPx: 1))
    }

    /// Kotlin DepthSamplerTest: `invalid scale and out of image depth samples are excluded`.
    func testDepthUvInvalidScaleAndOutOfImage() {
        let sampler = DepthSampler(MeasurementConfig().depth, edgeThreshold: 0.5)
        func map(_ scale: Double) -> DepthMap {
            DepthMap(width: 4, height: 1, depthMm: [900, 600, 600, 900], confidence: [Int](repeating: 255, count: 4),
                     uvOriginX: 0.25, uvScaleX: scale)
        }
        XCTAssertNil(sampler.sampleRegion(map(0), imageWidth: 100, imageHeight: 10) { _, _ in true })
        XCTAssertEqual(sampler.sampleRegion(map(0.5), imageWidth: 100, imageHeight: 10) { _, _ in true }?.reliablePixels, 2)
    }

    func testImageQualityFlatVersusSharp() {
        let w = 20, h = 20
        let flat = [Float](repeating: 100, count: w * h)
        XCTAssertEqual(ImageQuality.laplacianVariance(gray: flat, width: w, height: h, roi: Roi(0, 0, w, h)) ?? -1, 0, accuracy: 1e-9)
        var sharp = flat
        for y in 0..<h { for x in 0..<w where (x + y) % 2 == 0 { sharp[y * w + x] = 200 } }
        XCTAssertGreaterThan(ImageQuality.laplacianVariance(gray: sharp, width: w, height: h, roi: Roi(0, 0, w, h)) ?? 0, 1000)
        XCTAssertEqual(ImageQuality.meanBrightness(gray: flat, width: w, height: h, roi: Roi(0, 0, w, h)) ?? 0, 100, accuracy: 1e-9)
    }

    func testObjectTestOnSyntheticDepth() {
        let w = 40, h = 40
        let depth = DepthMap(width: w, height: h, depthMm: [Int](repeating: 600, count: w * h),
                             confidence: [Int](repeating: 255, count: w * h))
        let intr = Intrinsics(fx: 1500, fy: 1500, cx: 200, cy: 200, width: 400, height: 400)
        let r = ObjectTestCalculator().compute(edgeA: Point2(160, 200), edgeB: Point2(240, 200), depth: depth, intrinsics: intr)
        XCTAssertNotNil(r)
        XCTAssertEqual(r!.diameterPinholeMm, 80 * 600 / 1500, accuracy: 1e-9)
        XCTAssertGreaterThan(r!.diameterMm, r!.diameterPinholeMm)  // axis correction increases the width
    }
}
