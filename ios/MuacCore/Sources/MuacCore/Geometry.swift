import Foundation

/// Soft or binary mask, row-major, values in [0, 1]. Pixel (i, j) covers [i, i+1) x [j, j+1)
/// and its value is located at its centre (i + 0.5, j + 0.5). Outside the image the mask is 0.
public struct FloatMask {
    public let width: Int
    public let height: Int
    public let data: [Float]

    public init(width: Int, height: Int, data: [Float]) {
        precondition(width > 0 && height > 0, "empty mask")
        precondition(data.count == width * height, "data size \(data.count) != \(width)x\(height)")
        self.width = width
        self.height = height
        self.data = data
    }

    public subscript(x: Int, y: Int) -> Float {
        if x < 0 || x >= width || y < 0 || y >= height { return 0 }
        return data[y * width + x]
    }

    /// Bilinear interpolation between pixel centres.
    public func sample(_ x: Double, _ y: Double) -> Double {
        let gx = x - 0.5
        let gy = y - 0.5
        let x0 = Int(floor(gx))
        let y0 = Int(floor(gy))
        let tx = gx - Double(x0)
        let ty = gy - Double(y0)
        let v00 = Double(self[x0, y0])
        let v10 = Double(self[x0 + 1, y0])
        let v01 = Double(self[x0, y0 + 1])
        let v11 = Double(self[x0 + 1, y0 + 1])
        return (v00 * (1 - tx) + v10 * tx) * (1 - ty) + (v01 * (1 - tx) + v11 * tx) * ty
    }

    public static func fromBooleans(width: Int, height: Int, inside: (Int, Int) -> Bool) -> FloatMask {
        var d = [Float](repeating: 0, count: width * height)
        for y in 0..<height { for x in 0..<width where inside(x, y) { d[y * width + x] = 1 } }
        return FloatMask(width: width, height: height, data: d)
    }

    /// Anti-aliased mask: each pixel holds the fraction of ss x ss sub-samples inside.
    public static func supersampled(width: Int, height: Int, ss: Int = 8, inside: (Double, Double) -> Bool) -> FloatMask {
        var d = [Float](repeating: 0, count: width * height)
        let inv = 1.0 / Double(ss)
        for y in 0..<height {
            for x in 0..<width {
                var c = 0
                for j in 0..<ss { for i in 0..<ss {
                    if inside(Double(x) + (Double(i) + 0.5) * inv, Double(y) + (Double(j) + 0.5) * inv) { c += 1 }
                } }
                d[y * width + x] = Float(c) / Float(ss * ss)
            }
        }
        return FloatMask(width: width, height: height, data: d)
    }
}

public struct WidthMeasurement {
    /// Median width over valid scan lines, in pixels.
    public var widthPx: Double
    /// Width of every scan line (nil when the line did not cross the mask properly).
    public var lineWidthsPx: [Double?]
    public var validLines: Int { lineWidthsPx.compactMap { $0 }.count }
}

/// Measures the arm width in the mask along the normal n at M: scanLineCount parallel lines spread
/// along u, sub-pixel edges found by bisection on the bilinearly interpolated mask, median of valid lines.
public struct WidthEstimator {
    private let config: MeasurementConfig.Geometry
    public init(_ config: MeasurementConfig.Geometry) { self.config = config }

    /// - Parameter halfSpreadPx: scan lines sit at offsets in [-halfSpreadPx, +halfSpreadPx] along u.
    /// - Returns: nil if fewer than minValidScanLines lines are valid.
    public func measure(mask: FloatMask, mid: Point2, axis: Point2, normal: Point2, halfSpreadPx: Double) -> WidthMeasurement? {
        let u = axis.normalized()
        let n = normal.normalized()
        let count = config.scanLineCount
        let offsets: [Double] = count == 1 ? [0.0] :
            (0..<count).map { -halfSpreadPx + 2 * halfSpreadPx * Double($0) / Double(count - 1) }
        let maxDist = Double(mask.width * mask.width + mask.height * mask.height).squareRoot()
        let widths = offsets.map { t in lineWidth(mask, mid + u * t, n, maxDist) }
        let valid = widths.compactMap { $0 }
        if valid.count < config.minValidScanLines { return nil }
        return WidthMeasurement(widthPx: Stats.median(valid), lineWidthsPx: widths)
    }

    /// Width of the mask along the line c + s n, or nil if c is outside or an edge is not found.
    func lineWidth(_ mask: FloatMask, _ c: Point2, _ n: Point2, _ maxDist: Double) -> Double? {
        let thr = config.edgeThreshold
        if mask.sample(c.x, c.y) < thr { return nil }
        guard let plus = findEdge(mask, c, n, maxDist, thr),
              let minus = findEdge(mask, c, n * -1.0, maxDist, thr) else { return nil }
        // An edge found on the image border is the end of the image, not of the arm.
        func inside(_ p: Point2) -> Bool {
            p.x >= 2 && p.x <= Double(mask.width) - 2 && p.y >= 2 && p.y <= Double(mask.height) - 2
        }
        if !inside(c + n * plus) || !inside(c - n * minus) { return nil }
        return plus + minus
    }

    /// The two silhouette points of the mask on the line through `c` along `normal`, with the same edge search as
    /// `measure`; nil if c is outside the mask or an edge is not found. Used by the experimental standalone ArUco mode.
    public func edgesAlongNormal(_ mask: FloatMask, _ c: Point2, _ normal: Point2) -> (Point2, Point2)? {
        let n = normal.normalized()
        let thr = config.edgeThreshold
        let maxDist = hypot(Double(mask.width), Double(mask.height))
        if mask.sample(c.x, c.y) < thr { return nil }
        guard let plus = findEdge(mask, c, n, maxDist, thr),
              let minus = findEdge(mask, c, n * -1.0, maxDist, thr) else { return nil }
        func inside(_ p: Point2) -> Bool {
            p.x >= 2 && p.x <= Double(mask.width) - 2 && p.y >= 2 && p.y <= Double(mask.height) - 2
        }
        let a = c - n * minus, b = c + n * plus
        if !inside(a) || !inside(b) { return nil }
        return (a, b)
    }

    private func findEdge(_ mask: FloatMask, _ c: Point2, _ dir: Point2, _ maxDist: Double, _ thr: Double) -> Double? {
        let step = config.marchStepPx
        var sIn = 0.0
        var s = step
        while s <= maxDist {
            let p = c + dir * s
            if mask.sample(p.x, p.y) < thr { return bisect(mask, c, dir, sIn, s, thr) }
            sIn = s
            s += step
        }
        return nil
    }

    private func bisect(_ mask: FloatMask, _ c: Point2, _ dir: Point2, _ inside: Double, _ outside: Double, _ thr: Double) -> Double {
        var lo = inside
        var hi = outside
        while hi - lo > config.edgeTolerancePx {
            let mid = (lo + hi) / 2
            let p = c + dir * mid
            if mask.sample(p.x, p.y) >= thr { lo = mid } else { hi = mid }
        }
        return (lo + hi) / 2
    }
}

/// Pixel to millimetre conversion.
///
/// Depth mode: the measured surface depth Z_s is the closest point of the arm, not its axis.
/// For a locally cylindrical arm of radius r whose axis lies at D = Z_s + r, the silhouette seen by a
/// pinhole camera has half-width f r / sqrt(D^2 - r^2) = f r / sqrt(Z_s^2 + 2 Z_s r), solved for r by
/// fixed-point iteration.
public struct ScaleConverter {
    private let config: MeasurementConfig.Geometry
    public init(_ config: MeasurementConfig.Geometry) { self.config = config }

    /// Plain pinhole conversion w_mm = w_px x Z / f.
    public func pinholeMm(widthPx: Double, zMm: Double, focalPx: Double) -> Double { widthPx * zMm / focalPx }

    /// Width in mm from the pixel width, the surface depth and the focal length along n.
    public func depthWidthMm(widthPx: Double, zSurfaceMm: Double, focalPx: Double) -> Double {
        precondition(widthPx > 0 && zSurfaceMm > 0 && focalPx > 0, "invalid inputs")
        let k = widthPx / (2 * focalPx)
        var r = k * zSurfaceMm
        for _ in 0..<config.axisDepthIterations {
            r = k * (zSurfaceMm * zSurfaceMm + 2 * zSurfaceMm * r).squareRoot()
        }
        return 2 * r
    }

    public func cardDepthRatio(widthPx: Double, mmPerPx: Double, focalPx: Double) -> Double {
        if widthPx <= 0 || mmPerPx <= 0 || focalPx <= 0 { return 1.0 }
        return depthWidthMm(widthPx: widthPx, zSurfaceMm: focalPx * mmPerPx, focalPx: focalPx) / (widthPx * mmPerPx)
    }

    /// Distance from the camera to the arm axis for a given surface depth and width.
    public func axisDepthMm(zSurfaceMm: Double, widthMm: Double) -> Double { zSurfaceMm + widthMm / 2 }

    /// Card mode: w_mm = w_px x (marker side mm / marker side px) x depth ratio arm/marker.
    public func cardWidthMm(widthPx: Double, mmPerPx: Double, armToMarkerDepthRatio: Double = 1.0) -> Double {
        widthPx * mmPerPx * armToMarkerDepthRatio
    }

    public func widthMm(widthPx: Double, scale: ScaleSource) -> Double {
        switch scale {
        case let .depth(z, focal, _, _): return depthWidthMm(widthPx: widthPx, zSurfaceMm: z, focalPx: focal)
        case let .card(mmPerPx, ratio): return cardWidthMm(widthPx: widthPx, mmPerPx: mmPerPx, armToMarkerDepthRatio: ratio)
        }
    }

    /// Approximate pixels per millimetre at the arm, used to place scan lines and bands.
    public func pxPerMm(_ scale: ScaleSource) -> Double {
        switch scale {
        case let .depth(z, focal, _, _): return focal / z
        case let .card(mmPerPx, ratio): return 1.0 / (mmPerPx * ratio)
        }
    }

    /// Effective focal length for a length measured along the pixel direction n.
    public static func focalAlong(_ n: Point2, _ intrinsics: Intrinsics) -> Double {
        let u = n.normalized()
        let gx = u.x / intrinsics.fx
        let gy = u.y / intrinsics.fy
        return 1.0 / (gx * gx + gy * gy).squareRoot()
    }

    /// mm per pixel from the four marker corners (ordered around the square).
    public static func mmPerPxFromMarker(corners: [Point2], markerSideMm: Double) -> Double {
        precondition(corners.count == 4, "a marker has 4 corners")
        let sidePx = (0..<4).reduce(0.0) { $0 + corners[$1].distance(to: corners[($1 + 1) % 4]) } / 4
        precondition(sidePx > 0, "degenerate marker")
        return markerSideMm / sidePx
    }
}

/// View angle theta of each keyframe around the 3D arm axis. The arm axis is estimated in world
/// coordinates from S and E; each camera centre is projected onto the plane perpendicular to the axis
/// through M, and theta is the polar angle of that projection in a fixed basis (e1, e2) of the plane.
public struct ViewAngleEstimator {
    public let axis: Point3
    public let mid: Point3
    private let e1: Point3
    private let e2: Point3

    public init(armStart: Point3, armEnd: Point3, referenceDirection: Point3? = nil) {
        let ax = (armEnd - armStart).normalized()
        axis = ax
        mid = (armStart + armEnd) / 2.0
        func project(_ v: Point3) -> Point3 { v - ax * v.dot(ax) }
        var ref: Point3?
        if let r = referenceDirection {
            let p = project(r)
            if p.norm() > 1e-9 { ref = p }
        }
        let base = ref ?? ViewAngleEstimator.anyPerpendicular(ax)
        e1 = base.normalized()
        e2 = ax.cross(e1).normalized()
    }

    private func projectOnPlane(_ v: Point3) -> Point3 { v - axis * v.dot(axis) }

    /// theta (radians) of a camera centre around the arm axis.
    public func thetaRad(_ cameraPose: Pose) -> Double {
        let v = projectOnPlane(cameraPose.translation - mid)
        return atan2(v.dot(e2), v.dot(e1))
    }

    /// Obliquity (degrees) = angle between the optical axis and the plane perpendicular to the arm.
    /// 0 degrees when the camera looks straight at the arm, perpendicular to its axis.
    public func obliquityDeg(_ cameraPose: Pose) -> Double {
        let f = cameraPose.forward().normalized()
        let angleToAxis = Angles.toDeg(acos(min(max(f.dot(axis), -1.0), 1.0)))
        return abs(90.0 - angleToAxis)
    }

    /// Builds the estimator with the first keyframe's camera position as theta = 0 reference.
    public static func withFirstCamera(armStart: Point3, armEnd: Point3, firstCamera: Pose) -> ViewAngleEstimator {
        ViewAngleEstimator(armStart: armStart, armEnd: armEnd,
                           referenceDirection: firstCamera.translation - (armStart + armEnd) / 2.0)
    }

    /// Unprojects an image point with its depth into world coordinates (camera frame: +X right,
    /// +Y up, camera looks along -Z; image y points down).
    public static func unproject(pixel: Point2, depthMm: Double, intrinsics: Intrinsics, cameraPose: Pose) -> Point3 {
        let xc = (pixel.x - intrinsics.cx) * depthMm / intrinsics.fx
        let yc = -(pixel.y - intrinsics.cy) * depthMm / intrinsics.fy
        return cameraPose.transformPoint(Point3(xc, yc, -depthMm))
    }

    private static func anyPerpendicular(_ a: Point3) -> Point3 {
        let trial = abs(a.x) < 0.9 ? Point3(1, 0, 0) : Point3(0, 1, 0)
        return trial - a * trial.dot(a)
    }
}

/// Anatomical frame of the upper arm in one image.
public struct ArmFrame: Equatable {
    public var shoulder: Point2
    public var elbow: Point2
    /// Mid-arm point M = S + midArmFraction x (E - S).
    public var mid: Point2
    /// Unit vector u from shoulder to elbow.
    public var axis: Point2
    /// Unit vector n perpendicular to u.
    public var normal: Point2
    public var lengthPx: Double

    /// Points along S to E at the given fractions (MobileSAM positive prompts).
    public func pointsAlong(_ fractions: [Double]) -> [Point2] { fractions.map { shoulder + (elbow - shoulder) * $0 } }

    /// Negative prompts on both sides of M along n.
    public func negativePrompts(estimatedWidthPx: Double, factor: Double) -> [Point2] {
        let d = normal * (factor * estimatedWidthPx)
        return [mid + d, mid - d]
    }

    /// Axis-aligned box around S-E enlarged by a margin, as (left, top, right, bottom).
    public func boundingBox(marginFraction: Double) -> [Double] {
        let m = lengthPx * marginFraction
        return [min(shoulder.x, elbow.x) - m, min(shoulder.y, elbow.y) - m,
                max(shoulder.x, elbow.x) + m, max(shoulder.y, elbow.y) + m]
    }
}

public enum ArmFrameResult: Equatable {
    case ok(ArmFrame)
    case lowVisibility
    case armTooShort
}

public enum ArmGeometry {
    public static func frame(shoulder: Landmark, elbow: Landmark, imageHeight: Int,
                             config: MeasurementConfig.Landmarks) -> ArmFrameResult {
        if shoulder.visibility < config.minVisibility || elbow.visibility < config.minVisibility {
            return .lowVisibility
        }
        let s = shoulder.point
        let e = elbow.point
        let len = s.distance(to: e)
        if len < config.minArmLengthFractionOfHeight * Double(imageHeight) { return .armTooShort }
        let u = (e - s) / len
        return .ok(ArmFrame(shoulder: s, elbow: e, mid: s + (e - s) * config.midArmFraction,
                            axis: u, normal: u.perpendicular(), lengthPx: len))
    }
}
