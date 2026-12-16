import Foundation

/// EXPERIMENTAL standalone ArUco measurement, for iPhones without LiDAR / ARKit depth. Port of the Python reference
/// research/muac/aruco_standalone.py and of android/core/.../card/StandaloneAruco.kt (report:
/// docs/pre_anthrovision/ARUCO_STANDALONE_REPORT.md).
///
/// The card is used ONLY to know where the camera is in each view (planar pose from its 4 corners); it is never assumed
/// to give the arm's scale. The arm is reconstructed from several views: shoulder/elbow triangulated → arm axis; each
/// silhouette edge at M → a line tangent to the cross-section; ellipse fitted to the tangents → perimeter (Ramanujan).
/// Missing geometric information gives `.rejected` with a reason, never a guess.
///
/// Validated on SYNTHETIC scenes only (StandaloneArucoParityTests: same data as Python and Kotlin). No physical or
/// clinical validation: any result must stay labelled experimental.
public enum StandaloneAruco {

    /// Proposed thresholds, identical to the Python reference (checked by the parity test); to confirm physically.
    public struct Config: Equatable {
        public var markerSideMm = 50.0
        public var minViews = 6
        public var minMarkerSidePx = 60.0
        public var maxReprojectionPx = 1.0
        public var minAmbiguityRatio = 2.0
        public var maxAmbiguousCentreMm = 3.0
        public var maxMarkerTiltDeg = 70.0
        public var minCoverageDeg = 30.0
        public var maxAxisResidualMm = 15.0
        public var maxTangentRmsMm = 1.0
        public var minSemiAxisMm = 11.0
        public var maxSemiAxisMm = 60.0
        public var maxCardArmDistanceMm = 250.0
        public init() {}
    }

    /// Only the phone's factory calibration (AVCameraCalibrationData) is accepted; nothing is ever guessed.
    public enum CalibrationSource { case factory, unknown }

    /// Intrinsics in pixels of the analysed image. `distortion`: Brown-Conrady (k1, k2, k3, p1, p2); nil = unknown.
    public struct Calibration {
        public var fx, fy, cx, cy: Double
        public var distortion: [Double]?
        public var source: CalibrationSource
        public init(fx: Double, fy: Double, cx: Double, cy: Double, distortion: [Double]?, source: CalibrationSource) {
            self.fx = fx; self.fy = fy; self.cx = cx; self.cy = cy; self.distortion = distortion; self.source = source
        }
    }

    /// One image: marker corners (TL, TR, BR, BL of the printed marker), silhouette borders at M, shoulder, elbow.
    public struct View {
        public var corners: [Point2]
        public var edgeLeft, edgeRight, shoulder, elbow: Point2
        public init(corners: [Point2], edgeLeft: Point2, edgeRight: Point2, shoulder: Point2, elbow: Point2) {
            self.corners = corners; self.edgeLeft = edgeLeft; self.edgeRight = edgeRight
            self.shoulder = shoulder; self.elbow = elbow
        }
    }

    public enum ViewRejection: String { case MARKER_TOO_SMALL, REPROJECTION, POSE_AMBIGUOUS, MARKER_TILT }

    public enum Rejection: String {
        case INTRINSICS_UNKNOWN, NOT_ENOUGH_VIEWS, AXIS_INCONSISTENT, CARD_TOO_FAR, COVERAGE_TOO_SMALL, FIT_FAILED
        case IMPLAUSIBLE_SECTION, INCONSISTENT_VIEWS
    }

    public struct Success {
        public var perimeterMm, aMm, bMm, coverageDeg, tangentRmsMm: Double
        public var viewsUsed: Int
        public var rejectedViews: [Int: ViewRejection]
    }

    public enum Result {
        case success(Success)
        case rejected(Rejection, detail: String, rejectedViews: [Int: ViewRejection])

        public var rejectedViews: [Int: ViewRejection] {
            switch self {
            case .success(let s): return s.rejectedViews
            case .rejected(_, _, let r): return r
            }
        }
    }

    /// Card → camera rotation `r` (row-major 3×3), card origin in camera frame `t` (mm).
    public struct Pose {
        public var r: [Double], t: [Double]
        public var reprojectionPx, ambiguityRatio, tiltDeg, alternativeCentreMm: Double
        public var cameraCentre: [Double] { neg(mtv(r, t)) }
    }

    struct Failure: Error { let message: String }

    /// Builds one `View` from what the app already has per keyframe: the 4 marker corners (ArucoDetector), the arm mask
    /// (MobileSAM) and the arm frame (pose detector). nil when the mask has no clear border at M.
    public static func viewFrom(corners: [Point2], mask: FloatMask, arm: ArmFrame, widths: WidthEstimator) -> View? {
        guard corners.count == 4, let (l, r) = widths.edgesAlongNormal(mask, arm.mid, arm.normal) else { return nil }
        return View(corners: corners, edgeLeft: l, edgeRight: r, shoulder: arm.shoulder, elbow: arm.elbow)
    }

    // MARK: camera model

    static func distort(_ x: Double, _ y: Double, _ d: [Double]) -> (Double, Double) {
        let (k1, k2, k3, p1, p2) = (d[0], d[1], d[2], d[3], d[4])
        let r2 = x * x + y * y
        let radial = 1 + k1 * r2 + k2 * r2 * r2 + k3 * r2 * r2 * r2
        return (x * radial + 2 * p1 * x * y + p2 * (r2 + 2 * x * x), y * radial + p1 * (r2 + 2 * y * y) + 2 * p2 * x * y)
    }

    /// Pixel → undistorted normalised coordinates (x/z, y/z): fixed-point inversion of Brown-Conrady.
    public static func undistort(_ p: Point2, _ k: Calibration) -> [Double] {
        let xd = (p.x - k.cx) / k.fx, yd = (p.y - k.cy) / k.fy
        guard let d = k.distortion, d.contains(where: { $0 != 0 }) else { return [xd, yd] }
        var x = xd, y = yd
        for _ in 0..<30 {
            let q = distort(x, y, d)
            x -= q.0 - xd
            y -= q.1 - yd
        }
        return [x, y]
    }

    public static func project(_ p: [Double], _ k: Calibration) -> Point2 {
        var x = p[0] / p[2], y = p[1] / p[2]
        if let d = k.distortion, d.contains(where: { $0 != 0 }) { (x, y) = distort(x, y, d) }
        return Point2(k.fx * x + k.cx, k.fy * y + k.cy)
    }

    // MARK: marker pose

    public static func markerObjectPoints(_ side: Double) -> [[Double]] {
        let h = side / 2
        return [[-h, h, 0], [h, h, 0], [h, -h, 0], [-h, -h, 0]]
    }

    static func homography(_ obj: [[Double]], _ xn: [[Double]]) throws -> [Double] {
        var a = [[Double]](), b = [Double]()
        for i in 0..<4 {
            let (X, Y, x, y) = (obj[i][0], obj[i][1], xn[i][0], xn[i][1])
            a.append([X, Y, 1, 0, 0, 0, -x * X, -x * Y]); b.append(x)
            a.append([0, 0, 0, X, Y, 1, -y * X, -y * Y]); b.append(y)
        }
        guard let h = LinAlg.solve(a, b) else { throw Failure(message: "degenerate marker corners") }
        return h + [1]
    }

    static func reprojRms(_ r: [Double], _ t: [Double], _ obj: [[Double]], _ xn: [[Double]]) -> Double {
        var s = 0.0
        for i in obj.indices {
            let p = add(mv(r, obj[i]), t)
            let dx = p[0] / p[2] - xn[i][0], dy = p[1] / p[2] - xn[i][1]
            s += dx * dx + dy * dy
        }
        return (s / Double(obj.count)).squareRoot()
    }

    /// Gauss-Newton on the normalised reprojection error, rotation updated on the left (R ← exp(w) R).
    static func refine(_ r0: [Double], _ t0: [Double], _ obj: [[Double]], _ xn: [[Double]]) -> ([Double], [Double]) {
        var r = r0, t = t0
        for _ in 0..<30 {
            var res = [Double](repeating: 0, count: 2 * obj.count)
            var j = [[Double]](repeating: [Double](repeating: 0, count: 6), count: 2 * obj.count)
            for i in obj.indices {
                let p = add(mv(r, obj[i]), t)
                let (X, Y, Z) = (p[0], p[1], p[2])
                res[2 * i] = X / Z - xn[i][0]
                res[2 * i + 1] = Y / Z - xn[i][1]
                let dproj = [[1 / Z, 0, -X / (Z * Z)], [0, 1 / Z, -Y / (Z * Z)]]
                let skew = [[0, Z, -Y], [-Z, 0, X], [Y, -X, 0]]
                for row in 0..<2 {
                    for c in 0..<3 {
                        j[2 * i + row][c] = (0..<3).reduce(0.0) { $0 + dproj[row][$1] * skew[$1][c] }
                        j[2 * i + row][3 + c] = dproj[row][c]
                    }
                }
            }
            let delta = LinAlg.leastSquares(j, res.map { -$0 })
            r = mm(rodrigues(Array(delta[0..<3])), r)
            t = add(t, Array(delta[3..<6]))
            if norm(delta) < 1e-12 { break }
        }
        return (r, t)
    }

    public static func markerPose(_ corners: [Point2], _ k: Calibration, sideMm: Double) throws -> Pose {
        let obj = markerObjectPoints(sideMm)
        let xn = corners.map { undistort($0, k) }
        let h = try homography(obj, xn)
        func col(_ c: Int) -> [Double] { [h[c], h[3 + c], h[6 + c]] }
        var r1 = col(0), r2 = col(1), t = col(2)
        let lam = 2.0 / (norm(r1) + norm(r2))
        r1 = scale(r1, lam); r2 = scale(r2, lam); t = scale(t, lam)
        if t[2] < 0 { r1 = neg(r1); r2 = neg(r2); t = neg(t) }
        let r3 = cross(r1, r2)
        let rInit = LinAlg.nearestRotation([r1[0], r2[0], r3[0], r1[1], r2[1], r3[1], r1[2], r2[2], r3[2]])
        var candidates = [refine(rInit, t, obj, xn)]
        let (ra, ta) = candidates[0]
        // Second planar solution: card normal mirrored about the line of sight (the classic planar ambiguity).
        let v = scale(ta, 1 / norm(ta))
        let n1 = [ra[2], ra[5], ra[8]]
        let n2 = sub(scale(v, 2 * dot(n1, v)), n1)
        let axis = cross(n1, n2)
        let s = norm(axis)
        if s > 1e-9 {
            let ang = atan2(s, dot(n1, n2))
            candidates.append(refine(mm(rodrigues(scale(axis, ang / s)), ra), ta, obj, xn))
        }
        let errs = candidates.map { reprojRms($0.0, $0.1, obj, xn) }
        let order = errs.indices.sorted { errs[$0] < errs[$1] }
        let (rb, tb) = candidates[order[0]]
        let best = errs[order[0]]
        let second = errs.count > 1 ? errs[order[1]] : Double.infinity
        var gap = 0.0
        if candidates.count > 1 {
            let (ro, to) = candidates[order[1]]
            gap = norm(sub(neg(mtv(rb, tb)), neg(mtv(ro, to))))
        }
        let f = 0.5 * (k.fx + k.fy)
        let viewDir = scale(tb, 1 / norm(tb))
        let tilt = acos(min(1.0, abs(dot([rb[2], rb[5], rb[8]], viewDir)))) * 180 / .pi
        return Pose(r: rb, t: tb, reprojectionPx: best * f, ambiguityRatio: second / max(best, 1e-12), tiltDeg: tilt,
                    alternativeCentreMm: gap)
    }

    // MARK: multi-view geometry

    static func rayInCard(_ pose: Pose, _ p: Point2, _ k: Calibration) -> ([Double], [Double]) {
        let xn = undistort(p, k)
        let d = mtv(pose.r, [xn[0], xn[1], 1])
        return (pose.cameraCentre, scale(d, 1 / norm(d)))
    }

    /// Least-squares point closest to all rays (origin, unit direction) and RMS distance of the rays to it (mm).
    public static func triangulate(_ rays: [([Double], [Double])]) throws -> ([Double], Double) {
        var a = [[Double]](repeating: [0, 0, 0], count: 3), b = [0.0, 0, 0]
        for (o, d) in rays {
            let p = projector(d)
            for i in 0..<3 {
                for j in 0..<3 { a[i][j] += p[3 * i + j] }
                b[i] += (0..<3).reduce(0.0) { $0 + p[3 * i + $1] * o[$1] }
            }
        }
        guard let x = LinAlg.solve(a, b) else { throw Failure(message: "parallel rays") }
        let res = rays.map { norm(mv(projector($0.1), sub(x, $0.0))) }
        return (x, (res.reduce(0) { $0 + $1 * $1 } / Double(res.count)).squareRoot())
    }

    /// Smallest arc containing all angles (radians in, degrees out).
    public static func coverageDeg(_ angles: [Double]) -> Double {
        let twoPi = 2 * Double.pi
        let a = angles.map { (($0.truncatingRemainder(dividingBy: twoPi)) + twoPi).truncatingRemainder(dividingBy: twoPi) }.sorted()
        guard a.count >= 2 else { return 0 }
        let gaps = (0..<(a.count - 1)).map { a[$0 + 1] - a[$0] } + [a[0] + twoPi - a[a.count - 1]]
        return (twoPi - gaps.max()!) * 180 / .pi
    }

    public static func ramanujan(_ a: Double, _ b: Double) -> Double {
        let h = pow((a - b) / (a + b), 2)
        return .pi * (a + b) * (1 + 3 * h / (10 + (4 - 3 * h).squareRoot()))
    }

    struct Line { let nx, nz, d: Double }

    static func lineResiduals(_ lines: [Line], _ p: [Double]) -> [Double] {
        let c = cos(p[4]), s = sin(p[4])
        return lines.map { l in
            let na = l.nx * c + l.nz * s, nb = -l.nx * s + l.nz * c
            return abs(l.d - (l.nx * p[0] + l.nz * p[1])) - (pow(p[2] * na, 2) + pow(p[3] * nb, 2)).squareRoot()
        }
    }

    /// Dual-conic linear fit, then Gauss-Newton on the geometric tangent distance. Returns (cx, cz, a, b, phi) and RMS.
    static func fitEllipseToTangents(_ lines: [Line]) throws -> ([Double], Double) {
        let ds = lines.map { abs($0.d) }.sorted()
        let median = ds.count % 2 == 1 ? ds[ds.count / 2] : 0.5 * (ds[ds.count / 2 - 1] + ds[ds.count / 2])
        let sc = max(1.0, median)
        let rows = lines.map { l -> [Double] in
            let (u, w, z) = (l.nx, l.nz, -l.d / sc)
            return [u * u, 2 * u * w, w * w, 2 * u * z, 2 * w * z, z * z]
        }
        let q = LinAlg.smallestRightSingularVector(rows)
        let (c00, c01, c11) = (q[0], q[1], q[2])
        let (c02, c12, c22) = (q[3] / sc, q[4] / sc, q[5] / (sc * sc))
        if abs(c22) < 1e-15 { throw Failure(message: "degenerate tangent set") }
        let cx = c02 / c22, cz = c12 / c22
        let m00 = cx * cx - c00 / c22, m01 = cx * cz - c01 / c22, m11 = cz * cz - c11 / c22
        let (w, vecs) = LinAlg.symmetricEigen([[m00, m01], [m01, m11]])
        if w.contains(where: { $0 <= 0 }) { throw Failure(message: "tangent lines are not compatible with an ellipse") }
        var p = [cx, cz, w[1].squareRoot(), w[0].squareRoot(), atan2(vecs[1][1], vecs[0][1])]
        for _ in 0..<50 {
            let r = lineResiduals(lines, p)
            var j = [[Double]](repeating: [Double](repeating: 0, count: 5), count: lines.count)
            for k in 0..<5 {
                var pp = p, pm = p
                pp[k] += 1e-6; pm[k] -= 1e-6
                let rp = lineResiduals(lines, pp), rm = lineResiduals(lines, pm)
                for i in lines.indices { j[i][k] = (rp[i] - rm[i]) / 2e-6 }
            }
            let delta = LinAlg.leastSquares(j, r.map { -$0 })
            p = (0..<5).map { p[$0] + delta[$0] }
            if norm(delta) < 1e-10 { break }
        }
        let res = lineResiduals(lines, p)
        let rms = (res.reduce(0) { $0 + $1 * $1 } / Double(res.count)).squareRoot()
        if p[3] > p[2] { p = [p[0], p[1], p[3], p[2], p[4] + .pi / 2] }
        return (p, rms)
    }

    // MARK: full measurement

    public static func measure(_ views: [View], _ k: Calibration, _ cfg: Config = Config()) -> Result {
        guard k.source == .factory, let d = k.distortion, d.count == 5 else {
            return .rejected(.INTRINSICS_UNKNOWN, detail: "factory calibration unavailable: no value is assumed", rejectedViews: [:])
        }
        var poses = [Pose](), kept = [View](), rejected = [Int: ViewRejection]()
        for (i, v) in views.enumerated() {
            let side = (0..<4).map { j -> Double in let dd = v.corners[j] - v.corners[(j + 1) % 4]; return hypot(dd.x, dd.y) }
                .reduce(0, +) / 4
            if side < cfg.minMarkerSidePx { rejected[i] = .MARKER_TOO_SMALL; continue }
            guard let p = try? markerPose(v.corners, k, sideMm: cfg.markerSideMm) else { rejected[i] = .REPROJECTION; continue }
            if !(p.reprojectionPx <= cfg.maxReprojectionPx) {
                rejected[i] = .REPROJECTION
            } else if p.ambiguityRatio < cfg.minAmbiguityRatio && p.alternativeCentreMm > cfg.maxAmbiguousCentreMm {
                rejected[i] = .POSE_AMBIGUOUS
            } else if p.tiltDeg > cfg.maxMarkerTiltDeg {
                rejected[i] = .MARKER_TILT
            } else {
                poses.append(p); kept.append(v)
            }
        }
        func reject(_ r: Rejection, _ detail: String) -> Result { .rejected(r, detail: detail, rejectedViews: rejected) }
        if kept.count < cfg.minViews { return reject(.NOT_ENOUGH_VIEWS, "\(kept.count) valid views of \(views.count)") }

        guard let (s, sRes) = try? triangulate(poses.indices.map { rayInCard(poses[$0], kept[$0].shoulder, k) }),
              let (e, eRes) = try? triangulate(poses.indices.map { rayInCard(poses[$0], kept[$0].elbow, k) }) else {
            return reject(.AXIS_INCONSISTENT, "shoulder/elbow rays are parallel")
        }
        if max(sRes, eRes) > cfg.maxAxisResidualMm {
            return reject(.AXIS_INCONSISTENT, String(format: "shoulder %.1f mm, elbow %.1f mm", sRes, eRes))
        }
        let axis = scale(sub(e, s), 1 / norm(sub(e, s)))
        let mid = scale(add(s, e), 0.5)
        let toCard = neg(s)
        let cardToAxis = norm(sub(toCard, scale(axis, dot(toCard, axis))))
        if cardToAxis > cfg.maxCardArmDistanceMm {
            return reject(.CARD_TOO_FAR, String(format: "%.0f mm between the card and the arm axis", cardToAxis))
        }
        var e1 = cross(axis, [0, 0, 1])
        if norm(e1) < 1e-6 { e1 = cross(axis, [1, 0, 0]) }
        e1 = scale(e1, 1 / norm(e1))
        let e2 = cross(axis, e1)
        func to2d(_ x: [Double]) -> [Double] { let y = sub(x, mid); return [dot(y, e1), dot(y, e2)] }

        var lines = [Line](), angles = [Double]()
        for i in poses.indices {
            let c2 = to2d(poses[i].cameraCentre)
            angles.append(atan2(c2[1], c2[0]))
            for px in [kept[i].edgeLeft, kept[i].edgeRight] {
                let dir = rayInCard(poses[i], px, k).1
                var dx = dot(dir, e1), dz = dot(dir, e2)
                let n = hypot(dx, dz); dx /= n; dz /= n
                var nx = -dz, nz = dx
                var dist = nx * c2[0] + nz * c2[1]
                if dist < 0 { nx = -nx; nz = -nz; dist = -dist }
                lines.append(Line(nx: nx, nz: nz, d: dist))
            }
        }
        let cov = coverageDeg(angles)
        if cov < cfg.minCoverageDeg {
            return reject(.COVERAGE_TOO_SMALL, String(format: "%.0f° around the arm (minimum %.0f°)", cov, cfg.minCoverageDeg))
        }
        let prm: [Double], rms: Double
        do { (prm, rms) = try fitEllipseToTangents(lines) } catch {
            return reject(.FIT_FAILED, (error as? Failure)?.message ?? "fit failed")
        }
        var a = abs(prm[2]), b = abs(prm[3])
        if b > a { swap(&a, &b) }
        if !(cfg.minSemiAxisMm <= b && b <= a && a <= cfg.maxSemiAxisMm) {
            return reject(.IMPLAUSIBLE_SECTION, String(format: "semi-axes %.1f / %.1f mm", a, b))
        }
        if rms > cfg.maxTangentRmsMm {
            return reject(.INCONSISTENT_VIEWS, String(format: "tangents %.2f mm from the ellipse (card or arm moved?)", rms))
        }
        return .success(Success(perimeterMm: ramanujan(a, b), aMm: a, bMm: b, coverageDeg: cov, tangentRmsMm: rms,
                                viewsUsed: kept.count, rejectedViews: rejected))
    }

    // MARK: small vector helpers (3-D)

    static func add(_ a: [Double], _ b: [Double]) -> [Double] { zip(a, b).map { $0 + $1 } }
    static func sub(_ a: [Double], _ b: [Double]) -> [Double] { zip(a, b).map { $0 - $1 } }
    static func neg(_ a: [Double]) -> [Double] { a.map { -$0 } }
    static func scale(_ a: [Double], _ s: Double) -> [Double] { a.map { $0 * s } }
    static func dot(_ a: [Double], _ b: [Double]) -> Double { zip(a, b).reduce(0) { $0 + $1.0 * $1.1 } }
    static func norm(_ a: [Double]) -> Double { dot(a, a).squareRoot() }
    static func cross(_ a: [Double], _ b: [Double]) -> [Double] {
        [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
    }
    static func mv(_ m: [Double], _ v: [Double]) -> [Double] { (0..<3).map { i in (0..<3).reduce(0.0) { $0 + m[3 * i + $1] * v[$1] } } }
    static func mtv(_ m: [Double], _ v: [Double]) -> [Double] { (0..<3).map { i in (0..<3).reduce(0.0) { $0 + m[3 * $1 + i] * v[$1] } } }
    static func mm(_ a: [Double], _ b: [Double]) -> [Double] {
        (0..<9).map { idx in let i = idx / 3, j = idx % 3; return (0..<3).reduce(0.0) { $0 + a[3 * i + $1] * b[3 * $1 + j] } }
    }
    static func projector(_ d: [Double]) -> [Double] { (0..<9).map { (($0 / 3 == $0 % 3) ? 1.0 : 0.0) - d[$0 / 3] * d[$0 % 3] } }
    static func rodrigues(_ w: [Double]) -> [Double] {
        let th = norm(w)
        if th < 1e-12 { return [1, 0, 0, 0, 1, 0, 0, 0, 1] }
        let (x, y, z) = (w[0] / th, w[1] / th, w[2] / th)
        let kx = [0, -z, y, z, 0, -x, -y, x, 0]
        let kk = mm(kx, kx)
        return (0..<9).map { ($0 % 4 == 0 ? 1.0 : 0.0) + sin(th) * kx[$0] + (1 - cos(th)) * kk[$0] }
    }

    /// Dense linear algebra for the small systems above (≤ 9 unknowns), same algorithms as the Kotlin port.
    enum LinAlg {
        static func solve(_ a0: [[Double]], _ b0: [Double]) -> [Double]? {
            let n = b0.count
            var a = a0, b = b0
            for c in 0..<n {
                let p = (c..<n).max { abs(a[$0][c]) < abs(a[$1][c]) }!
                if abs(a[p][c]) < 1e-300 { return nil }
                a.swapAt(c, p); b.swapAt(c, p)
                for r in (c + 1)..<max(c + 1, n) {
                    let f = a[r][c] / a[c][c]
                    for k in c..<n { a[r][k] -= f * a[c][k] }
                    b[r] -= f * b[c]
                }
            }
            var x = [Double](repeating: 0, count: n)
            for r in stride(from: n - 1, through: 0, by: -1) {
                x[r] = (b[r] - ((r + 1)..<max(r + 1, n)).reduce(0.0) { $0 + a[r][$1] * x[$1] }) / a[r][r]
            }
            return x
        }

        /// Cyclic Jacobi: eigenvalues ascending, eigenvectors as COLUMNS (vecs[row][col]).
        static func symmetricEigen(_ m: [[Double]]) -> ([Double], [[Double]]) {
            let n = m.count
            var a = m
            var v = (0..<n).map { i in (0..<n).map { j in i == j ? 1.0 : 0.0 } }
            for _ in 0..<100 {
                var off = 0.0
                for i in 0..<n { for j in (i + 1)..<max(i + 1, n) { off += a[i][j] * a[i][j] } }
                if off < 1e-300 { break }
                for p in 0..<n {
                    for q in (p + 1)..<max(p + 1, n) {
                        if abs(a[p][q]) < 1e-300 { continue }
                        let theta = (a[q][q] - a[p][p]) / (2 * a[p][q])
                        let t = (theta >= 0 ? 1.0 : -1.0) / (abs(theta) + (theta * theta + 1).squareRoot())
                        let c = 1 / (t * t + 1).squareRoot(), s = t * c
                        for k in 0..<n {
                            let akp = a[k][p], akq = a[k][q]
                            a[k][p] = c * akp - s * akq; a[k][q] = s * akp + c * akq
                        }
                        for k in 0..<n {
                            let apk = a[p][k], aqk = a[q][k]
                            a[p][k] = c * apk - s * aqk; a[q][k] = s * apk + c * aqk
                        }
                        for k in 0..<n {
                            let vkp = v[k][p], vkq = v[k][q]
                            v[k][p] = c * vkp - s * vkq; v[k][q] = s * vkp + c * vkq
                        }
                    }
                }
            }
            let order = (0..<n).sorted { a[$0][$0] < a[$1][$1] }
            return (order.map { a[$0][$0] }, (0..<n).map { r in order.map { v[r][$0] } })
        }

        /// argmin ||J x - r|| with tiny singular directions dropped (as numpy lstsq on a rank-deficient J).
        static func leastSquares(_ j: [[Double]], _ r: [Double]) -> [Double] {
            let n = j[0].count
            let jtj = (0..<n).map { a in (0..<n).map { b in j.reduce(0.0) { $0 + $1[a] * $1[b] } } }
            let jtr = (0..<n).map { a in j.indices.reduce(0.0) { $0 + j[$1][a] * r[$1] } }
            let (w, v) = symmetricEigen(jtj)
            let cutoff = 1e-13 * w[n - 1]
            var x = [Double](repeating: 0, count: n)
            for k in 0..<n where w[k] > cutoff {
                let coef = (0..<n).reduce(0.0) { $0 + v[$1][k] * jtr[$1] } / w[k]
                for i in 0..<n { x[i] += coef * v[i][k] }
            }
            return x
        }

        /// Unit vector minimising ||A q|| (smallest eigenvector of A^T A).
        static func smallestRightSingularVector(_ a: [[Double]]) -> [Double] {
            let n = a[0].count
            let ata = (0..<n).map { p in (0..<n).map { q in a.reduce(0.0) { $0 + $1[p] * $1[q] } } }
            let (_, v) = symmetricEigen(ata)
            return (0..<n).map { v[$0][0] }
        }

        /// Rotation closest to M (polar decomposition R = M (M^T M)^-1/2, determinant forced to +1).
        static func nearestRotation(_ m: [Double]) -> [Double] {
            let mt = (0..<3).map { i in (0..<3).map { j in (0..<3).reduce(0.0) { $0 + m[3 * $1 + i] * m[3 * $1 + j] } } }
            let (w, v) = symmetricEigen(mt)
            let det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
            let inv = (0..<3).map { k in (k == 0 && det < 0 ? -1.0 : 1.0) / max(w[k], 1e-300).squareRoot() }
            let s = (0..<9).map { idx -> Double in
                let i = idx / 3, j = idx % 3
                return (0..<3).reduce(0.0) { $0 + v[i][$1] * inv[$1] * v[j][$1] }
            }
            return (0..<9).map { idx -> Double in
                let i = idx / 3, j = idx % 3
                return (0..<3).reduce(0.0) { $0 + m[3 * i + $1] * s[3 * $1 + j] }
            }
        }
    }
}
