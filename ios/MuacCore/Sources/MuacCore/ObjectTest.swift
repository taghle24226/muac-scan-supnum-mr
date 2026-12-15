import Foundation

public struct ObjectTestResult: Equatable {
    public var widthPx: Double
    public var zSurfaceMm: Double
    public var focalPx: Double
    /// Plain w_px x Z / f with the surface depth.
    public var diameterPinholeMm: Double
    /// With the surface to axis correction (ScaleConverter.depthWidthMm).
    public var diameterMm: Double
    public var perimeterPinholeMm: Double
    public var perimeterMm: Double
    public var reliableDepthPixels: Int
    public var depthSigmaMm: Double
    /// False when fewer than MeasurementConfig.Depth.minReliablePixels depth pixels were found.
    public var depthReliable: Bool
}

/// Phase 1 feasibility test: the user taps the two edges of a cylinder on screen; the diameter is w_px x Z / f and
/// the perimeter pi x d. Edge points are in CPU-image pixel coordinates (same frame as Intrinsics).
public struct ObjectTestCalculator {
    private let config: MeasurementConfig
    private let sampler: DepthSampler
    private let scale: ScaleConverter

    public init(_ config: MeasurementConfig = .default) {
        self.config = config
        sampler = DepthSampler(config.depth, edgeThreshold: config.geometry.edgeThreshold)
        scale = ScaleConverter(config.geometry)
    }

    public func compute(edgeA: Point2, edgeB: Point2, depth: DepthMap, intrinsics: Intrinsics) -> ObjectTestResult? {
        let widthPx = edgeA.distance(to: edgeB)
        if widthPx <= 0 { return nil }
        let n = (edgeB - edgeA) / widthPx
        let u = n.perpendicular()
        let mid = (edgeA + edgeB) / 2.0
        let across = config.objectTest.depthAcrossFraction * widthPx
        let along = config.objectTest.depthAlongFraction * widthPx
        guard let sample = sampler.sampleRegion(depth, imageWidth: intrinsics.width, imageHeight: intrinsics.height, inRegion: { x, y in
            let rel = Point2(x - mid.x, y - mid.y)
            return abs(rel.dot(n)) <= across && abs(rel.dot(u)) <= along
        }) else { return nil }
        let f = ScaleConverter.focalAlong(n, intrinsics)
        let dPinhole = scale.pinholeMm(widthPx: widthPx, zMm: sample.medianMm, focalPx: f)
        let d = scale.depthWidthMm(widthPx: widthPx, zSurfaceMm: sample.medianMm, focalPx: f)
        return ObjectTestResult(widthPx: widthPx, zSurfaceMm: sample.medianMm, focalPx: f, diameterPinholeMm: dPinhole,
                                diameterMm: d, perimeterPinholeMm: Perimeter.circle(diameter: dPinhole),
                                perimeterMm: Perimeter.circle(diameter: d), reliableDepthPixels: sample.reliablePixels,
                                depthSigmaMm: sample.robustSigmaMm,
                                depthReliable: sample.reliablePixels >= config.depth.minReliablePixels)
    }
}
