import Foundation

/// 2D point or vector in image pixel coordinates (x right, y down; pixel i covers [i, i+1)).
public struct Point2: Equatable {
    public var x: Double
    public var y: Double
    public init(_ x: Double, _ y: Double) { self.x = x; self.y = y }

    public static func + (a: Point2, b: Point2) -> Point2 { Point2(a.x + b.x, a.y + b.y) }
    public static func - (a: Point2, b: Point2) -> Point2 { Point2(a.x - b.x, a.y - b.y) }
    public static func * (a: Point2, k: Double) -> Point2 { Point2(a.x * k, a.y * k) }
    public static func / (a: Point2, k: Double) -> Point2 { Point2(a.x / k, a.y / k) }
    public func dot(_ o: Point2) -> Double { x * o.x + y * o.y }
    public func norm() -> Double { (x * x + y * y).squareRoot() }
    public func normalized() -> Point2 { self / norm() }
    /// Rotation by +90 degrees (counter-clockwise in a y-up frame).
    public func perpendicular() -> Point2 { Point2(-y, x) }
    public func distance(to o: Point2) -> Double { (self - o).norm() }
}

/// 3D point or vector, millimetres unless stated otherwise.
public struct Point3: Equatable {
    public var x: Double
    public var y: Double
    public var z: Double
    public init(_ x: Double, _ y: Double, _ z: Double) { self.x = x; self.y = y; self.z = z }

    public static let zero = Point3(0, 0, 0)
    public static func + (a: Point3, b: Point3) -> Point3 { Point3(a.x + b.x, a.y + b.y, a.z + b.z) }
    public static func - (a: Point3, b: Point3) -> Point3 { Point3(a.x - b.x, a.y - b.y, a.z - b.z) }
    public static func * (a: Point3, k: Double) -> Point3 { Point3(a.x * k, a.y * k, a.z * k) }
    public static func / (a: Point3, k: Double) -> Point3 { Point3(a.x / k, a.y / k, a.z / k) }
    public static prefix func - (a: Point3) -> Point3 { Point3(-a.x, -a.y, -a.z) }
    public func dot(_ o: Point3) -> Double { x * o.x + y * o.y + z * o.z }
    public func cross(_ o: Point3) -> Point3 {
        Point3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    }
    public func norm() -> Double { dot(self).squareRoot() }
    public func normalized() -> Point3 { self / norm() }
}

/// Pinhole intrinsics of the CPU image, in pixels. On iOS these come from `ARCamera.intrinsics`.
public struct Intrinsics: Equatable {
    public var fx: Double, fy: Double, cx: Double, cy: Double
    public var width: Int, height: Int
    public init(fx: Double, fy: Double, cx: Double, cy: Double, width: Int, height: Int) {
        self.fx = fx; self.fy = fy; self.cx = cx; self.cy = cy; self.width = width; self.height = height
    }
}

/// Unit quaternion (x, y, z, w).
public struct Quaternion: Equatable {
    public var x: Double, y: Double, z: Double, w: Double
    public init(x: Double, y: Double, z: Double, w: Double) { self.x = x; self.y = y; self.z = z; self.w = w }

    public static let identity = Quaternion(x: 0, y: 0, z: 0, w: 1)

    public func rotate(_ v: Point3) -> Point3 {
        // v' = v + 2w(q x v) + 2 q x (q x v)
        let q = Point3(x, y, z)
        let t = q.cross(v) * 2.0
        return v + t * w + q.cross(t)
    }

    public static func fromAxisAngle(axis: Point3, angleRad: Double) -> Quaternion {
        let a = axis.normalized()
        let s = sin(angleRad / 2)
        return Quaternion(x: a.x * s, y: a.y * s, z: a.z * s, w: cos(angleRad / 2))
    }
}

/// Rigid transform camera to world. Same convention as ARCore: camera looks along its local -Z,
/// +X right, +Y up. ARKit uses the same camera axes (see ios/docs: ArKitBridge).
public struct Pose: Equatable {
    public var translation: Point3
    public var rotation: Quaternion
    public init(translation: Point3, rotation: Quaternion) { self.translation = translation; self.rotation = rotation }

    public func transformPoint(_ p: Point3) -> Point3 { rotation.rotate(p) + translation }
    public func transformVector(_ v: Point3) -> Point3 { rotation.rotate(v) }
    /// Optical axis direction in world coordinates.
    public func forward() -> Point3 { transformVector(Point3(0, 0, -1)) }
}

/// A 2D landmark with its visibility score.
public struct Landmark: Equatable {
    public var point: Point2
    public var visibility: Double
    public init(point: Point2, visibility: Double) { self.point = point; self.visibility = visibility }
}

/// How millimetres are recovered for one keyframe.
public enum ScaleSource: Equatable {
    /// Depth sensor: Z of the arm surface near M and focal length along n.
    /// `dense` is true when Z comes from smoothed full depth (raw depth too sparse).
    case depth(zSurfaceMm: Double, focalPx: Double, reliablePixels: Int, dense: Bool = false)
    /// ArUco card: millimetres per pixel at the marker plane, with optional depth ratio arm/marker.
    case card(mmPerPx: Double, armToMarkerDepthRatio: Double = 1.0)
}

/// Result of the live / per-frame quality checks for one keyframe.
public struct QualityFlags: Equatable {
    public var blurOk = true
    public var brightnessOk = true
    public var distanceOk = true
    public var angleOk = true
    public var sleeveOk = true
    public var depthOk = true
    public init(blurOk: Bool = true, brightnessOk: Bool = true, distanceOk: Bool = true,
                angleOk: Bool = true, sleeveOk: Bool = true, depthOk: Bool = true) {
        self.blurOk = blurOk; self.brightnessOk = brightnessOk; self.distanceOk = distanceOk
        self.angleOk = angleOk; self.sleeveOk = sleeveOk; self.depthOk = depthOk
    }
    public var allOk: Bool { blurOk && brightnessOk && distanceOk && angleOk && sleeveOk && depthOk }
}

/// One selected keyframe, reduced to what the geometry needs.
public struct KeyFrame: Equatable {
    public var widthPx: Double
    public var scale: ScaleSource
    public var thetaRad: Double
    public var quality: QualityFlags
    public var timestampMs: Int64
    public init(widthPx: Double, scale: ScaleSource, thetaRad: Double,
                quality: QualityFlags = QualityFlags(), timestampMs: Int64 = 0) {
        self.widthPx = widthPx; self.scale = scale; self.thetaRad = thetaRad
        self.quality = quality; self.timestampMs = timestampMs
    }
}

/// arkit: ARKit depth (stored as "ARCORE", the Android name). card: ARKit tracking + ArUco card.
/// standaloneAruco: EXPERIMENTAL, camera only (no ARKit): the card gives the camera pose, the arm comes from several views.
public enum MeasurementMode: String { case arkit = "ARCORE", card = "CARD", standaloneAruco = "STANDALONE_ARUCO" }

public enum PerimeterModel: String { case ellipse = "ELLIPSE", circle = "CIRCLE" }

/// Why a measurement could not be produced. Never show a number in these cases.
public enum RejectionReason: String {
    case notEnoughKeyframes = "NOT_ENOUGH_KEYFRAMES"
    case notEnoughDepth = "NOT_ENOUGH_DEPTH"
    case inconsistentWidths = "INCONSISTENT_WIDTHS"
    case fitFailed = "FIT_FAILED"
    case inferenceFailed = "INFERENCE_FAILED"
    /// Standalone ArUco: no usable factory camera calibration (no value is ever assumed).
    case calibrationUnavailable = "CALIBRATION_UNAVAILABLE"
    /// Standalone ArUco: the views do not agree (the arm or the card moved).
    case armOrCardMoved = "ARM_OR_CARD_MOVED"
    case cardTooFar = "CARD_TOO_FAR"
    case coverageTooSmall = "COVERAGE_TOO_SMALL"
    case implausibleSection = "IMPLAUSIBLE_SECTION"
}

public struct MeasurementSuccess: Equatable {
    /// Perimeter from the geometric model, before correction.
    public var rawPerimeterMm: Double
    /// alpha x P + beta.
    public var correctedMuacMm: Double
    /// Estimated standard deviation of correctedMuacMm.
    public var uncertaintyMm: Double
    public var model: PerimeterModel
    public var semiAxisAMm: Double
    public var semiAxisBMm: Double
    public var orientationRad: Double
    public var coverageDeg: Double
    public var fitResidualMm: Double
    public var keyframesUsed: Int
    public var widthsMm: [Double]
    public var mode: MeasurementMode
    /// The ellipse fit sits on a semi-axis bound: the perimeter is limited by the bounds (tape check advised).
    public var boundActive: Bool = false
}

public enum MeasurementResult: Equatable {
    case success(MeasurementSuccess)
    case rejected(RejectionReason, detail: String)
}
