import Foundation

/// Diagnostics of one keyframe, kept for logs and the research mode.
public struct KeyframeDiagnostics {
    public var widthPx: Double?
    public var validScanLines: Int
    public var zSurfaceMm: Double?
    public var reliableDepthPixels: Int
    public var mmPerPx: Double?
}

/// Arm mask of one keyframe to a KeyFrame for the pipeline. Depth is re-sampled INSIDE the MobileSAM mask
/// (+/- sampleHalfSpreadMm along the axis around M); the live, unmasked estimate `initialZMm` is only used to
/// convert mm spreads into pixels.
public struct KeyframeMeasurer {
    private let config: MeasurementConfig
    private let scaleConverter: ScaleConverter
    private let widths: WidthEstimator
    private let sampler: DepthSampler

    public init(_ config: MeasurementConfig = .default) {
        self.config = config
        scaleConverter = ScaleConverter(config.geometry)
        widths = WidthEstimator(config.geometry)
        sampler = DepthSampler(config.depth, edgeThreshold: config.geometry.edgeThreshold)
    }

    public func measure(mask: FloatMask, arm: ArmFrame, intrinsics: Intrinsics, thetaRad: Double, quality: QualityFlags,
                        depth: DepthMap?, initialZMm: Double?, cardMmPerPx: Double?) -> (KeyFrame?, KeyframeDiagnostics) {
        let f = ScaleConverter.focalAlong(arm.normal, intrinsics)
        func width(_ pxPerMm: Double) -> WidthMeasurement? {
            widths.measure(mask: mask, mid: arm.mid, axis: arm.axis, normal: arm.normal,
                           halfSpreadPx: config.geometry.scanHalfSpreadMm * pxPerMm)
        }
        let missing = KeyframeDiagnostics(widthPx: nil, validScanLines: 0, zSurfaceMm: nil, reliableDepthPixels: 0, mmPerPx: cardMmPerPx)
        let initialScale: Double
        if let mm = cardMmPerPx { initialScale = 1.0 / mm }
        else if let z = initialZMm { initialScale = f / z }
        else { return (nil, missing) }
        guard let initialWidth = width(initialScale) else { return (nil, missing) }
        if let mm = cardMmPerPx {
            let ratio = scaleConverter.cardDepthRatio(widthPx: initialWidth.widthPx, mmPerPx: mm, focalPx: f)
            var q = quality
            q.depthOk = true
            var diag = missing
            diag.widthPx = initialWidth.widthPx
            diag.validScanLines = initialWidth.validLines
            return (KeyFrame(widthPx: initialWidth.widthPx, scale: .card(mmPerPx: mm, armToMarkerDepthRatio: ratio),
                             thetaRad: thetaRad, quality: q), diag)
        }
        guard let d = depth,
              let sample = sampler.sample(d, mask: mask, arm: arm, halfSpreadPx: config.depth.sampleHalfSpreadMm * initialScale,
                                          coreHalfWidthPx: 0.5 * initialWidth.widthPx * config.depth.coreWidthFraction)
        else { return (nil, missing) }
        let z = sample.medianMm
        let reliable = sample.reliablePixels
        let scale = ScaleSource.depth(zSurfaceMm: z, focalPx: f, reliablePixels: reliable, dense: sample.dense)
        let w = width(f / z)
        let diag = KeyframeDiagnostics(widthPx: w?.widthPx, validScanLines: w?.validLines ?? 0, zSurfaceMm: z,
                                       reliableDepthPixels: reliable, mmPerPx: cardMmPerPx)
        guard let wm = w else { return (nil, diag) }
        var q = quality
        q.depthOk = reliable >= config.depth.minReliablePixels
        return (KeyFrame(widthPx: wm.widthPx, scale: scale, thetaRad: thetaRad, quality: q), diag)
    }
}

/// Picks `n` keyframes spread as evenly as possible over the covered angles (fallback to 6 when processing is slow).
public enum KeyframeSubset {
    public static func select(thetasRad: [Double], n: Int) -> [Int] {
        if thetasRad.count <= n { return Array(thetasRad.indices) }
        let c = Angles.circularMean(thetasRad)
        let order = thetasRad.indices.sorted { Angles.wrap(thetasRad[$0] - c) < Angles.wrap(thetasRad[$1] - c) }
        var picked: [Int] = []
        for i in 0..<n {
            let idx = order[Int((Double(i) * Double(order.count - 1) / Double(n - 1) + 0.5).rounded(.down))]
            if !picked.contains(idx) { picked.append(idx) }
        }
        return picked
    }
}
