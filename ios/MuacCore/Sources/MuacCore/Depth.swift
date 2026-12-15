import Foundation

/// Depth at the depth-image resolution: raw depth + confidence (sparse, precise where confident) and,
/// optionally, the smoothed full depth `denseMm` (same resolution, every pixel). Millimetres, 0 = missing.
/// On iOS: ARKit `sceneDepth.depthMap` (Float32 metres, to convert) and `confidenceMap` (0, 1, 2 mapped to 0..255).
public struct DepthMap {
    public let width: Int
    public let height: Int
    public let depthMm: [Int]
    public let confidence: [Int]
    public let denseMm: [Int]?
    /// Normalized CPU image -> normalized depth UV (depth u = origin + scale x image u). Identity when the depth
    /// map covers exactly the camera image, as ARKit's sceneDepth does for capturedImage.
    public let uvOriginX: Double
    public let uvOriginY: Double
    public let uvScaleX: Double
    public let uvScaleY: Double

    public init(width: Int, height: Int, depthMm: [Int], confidence: [Int], denseMm: [Int]? = nil,
                uvOriginX: Double = 0, uvOriginY: Double = 0, uvScaleX: Double = 1, uvScaleY: Double = 1) {
        precondition(depthMm.count == width * height && confidence.count == width * height, "size mismatch")
        precondition(denseMm == nil || denseMm!.count == width * height, "dense size mismatch")
        self.width = width; self.height = height
        self.depthMm = depthMm; self.confidence = confidence; self.denseMm = denseMm
        self.uvOriginX = uvOriginX; self.uvOriginY = uvOriginY; self.uvScaleX = uvScaleX; self.uvScaleY = uvScaleY
    }
}

/// `dense` is true when the value comes from the smoothed full depth (raw depth too sparse there).
public struct DepthSample: Equatable {
    public var medianMm: Double
    public var reliablePixels: Int
    public var robustSigmaMm: Double
    public var dense: Bool = false
}

/// Median surface depth of the arm around M. The depth map has a much lower resolution than the camera
/// image; each depth pixel centre is mapped to camera-image coordinates through the UV transform, then kept if it
/// falls inside the region and has a high confidence.
public struct DepthSampler {
    private let config: MeasurementConfig.Depth
    private let edgeThreshold: Double

    public init(_ config: MeasurementConfig.Depth, edgeThreshold: Double) {
        self.config = config
        self.edgeThreshold = edgeThreshold
    }

    public func sample(_ depth: DepthMap, mask: FloatMask, arm: ArmFrame, halfSpreadPx: Double,
                       coreHalfWidthPx: Double? = nil) -> DepthSample? {
        var inCore: ((Double, Double) -> Bool)?
        if let core = coreHalfWidthPx, core > 0 {
            inCore = { x, y in abs(Point2(x - arm.mid.x, y - arm.mid.y).dot(arm.normal)) <= core }
        }
        return sampleRegions(depth, mask.width, mask.height, inCore) { ix, iy in
            let rel = Point2(ix - arm.mid.x, iy - arm.mid.y)
            return abs(rel.dot(arm.axis)) <= halfSpreadPx && mask.sample(ix, iy) >= edgeThreshold
        }
    }

    /// Median of confident, valid depth pixels whose centre, mapped to camera-image coordinates
    /// (imageWidth x imageHeight), satisfies `inRegion`.
    public func sampleRegion(_ depth: DepthMap, imageWidth: Int, imageHeight: Int,
                             inRegion: (Double, Double) -> Bool) -> DepthSample? {
        sampleRegions(depth, imageWidth, imageHeight, nil, inRegion)
    }

    private func sampleRegions(_ depth: DepthMap, _ imageWidth: Int, _ imageHeight: Int,
                               _ inCore: ((Double, Double) -> Bool)?, _ inRegion: (Double, Double) -> Bool) -> DepthSample? {
        func values(dense: Bool) -> [Double] {
            if let core = inCore {
                let c = collect(depth, imageWidth, imageHeight, { x, y in core(x, y) && inRegion(x, y) }, dense)
                if c.count >= config.minReliablePixels { return c }
            }
            return collect(depth, imageWidth, imageHeight, inRegion, dense)
        }
        let raw = values(dense: false)
        // Raw depth is sparse: when the agent holds still on a thin child arm, fall back to the smoothed depth.
        if raw.count < config.minReliablePixels, depth.denseMm != nil {
            let dense = values(dense: true)
            if dense.count > raw.count {
                return DepthSample(medianMm: Stats.median(dense), reliablePixels: dense.count,
                                   robustSigmaMm: Stats.robustSigma(dense), dense: true)
            }
        }
        if raw.isEmpty { return nil }
        return DepthSample(medianMm: Stats.median(raw), reliablePixels: raw.count, robustSigmaMm: Stats.robustSigma(raw))
    }

    private func collect(_ depth: DepthMap, _ imageWidth: Int, _ imageHeight: Int,
                         _ inRegion: (Double, Double) -> Bool, _ dense: Bool) -> [Double] {
        guard depth.uvScaleX.isFinite, depth.uvScaleY.isFinite, depth.uvScaleX > 0, depth.uvScaleY > 0 else { return [] }
        let source = dense ? depth.denseMm! : depth.depthMm
        var values: [Double] = []
        for dy in 0..<depth.height {
            let iy = ((Double(dy) + 0.5) / Double(depth.height) - depth.uvOriginY) / depth.uvScaleY * Double(imageHeight)
            if !(iy >= 0 && iy < Double(imageHeight)) { continue }
            for dx in 0..<depth.width {
                let idx = dy * depth.width + dx
                if !dense && depth.confidence[idx] < config.minConfidence { continue }
                let z = source[idx]
                if z < config.minValidDepthMm || z > config.maxValidDepthMm { continue }
                let ix = ((Double(dx) + 0.5) / Double(depth.width) - depth.uvOriginX) / depth.uvScaleX * Double(imageWidth)
                if !(ix >= 0 && ix < Double(imageWidth)) || !inRegion(ix, iy) { continue }
                values.append(Double(z))
            }
        }
        return values
    }

    /// Median depth in a square window of +/- halfWindowPx (image pixels) around a point.
    public func sampleAround(_ depth: DepthMap, imageWidth: Int, imageHeight: Int, center: Point2,
                             halfWindowPx: Double) -> DepthSample? {
        sampleRegion(depth, imageWidth: imageWidth, imageHeight: imageHeight) { x, y in
            abs(x - center.x) <= halfWindowPx && abs(y - center.y) <= halfWindowPx
        }
    }
}
