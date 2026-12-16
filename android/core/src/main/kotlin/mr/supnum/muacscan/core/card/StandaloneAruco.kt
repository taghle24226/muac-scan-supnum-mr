package mr.supnum.muacscan.core.card

import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.geometry.FloatMask
import mr.supnum.muacscan.core.geometry.WidthEstimator
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * EXPERIMENTAL standalone ArUco measurement, for phones without ARCore depth (port of the Python reference
 * research/muac/aruco_standalone.py; report docs/pre_anthrovision/ARUCO_STANDALONE_REPORT.md).
 *
 * The card is used ONLY to know where the camera is in each view (planar pose from its 4 corners). It is never assumed
 * to give the arm's scale: a card 20 mm in front of or behind the arm changes a single-view scale by ~3 %. The arm is
 * reconstructed from several views: shoulder/elbow triangulated → arm axis; each silhouette edge at M → a line
 * tangent to the cross-section; ellipse fitted to the tangents → perimeter (Ramanujan, as the ARCore pipeline).
 * Any missing geometric information is a [Result.Rejected] with a reason, never a guess.
 *
 * Validated on SYNTHETIC scenes only (StandaloneArucoParityTest, same data as Python and Swift). No physical or clinical
 * validation: the result must stay labelled experimental.
 *
 * Conventions: card frame in mm, origin at the marker centre, x right, y up (printed arrow), z out of the card.
 * Camera frame: x right, y down, z forward. Pixels (u, v).
 */
object StandaloneAruco {

    /** Proposed thresholds, identical to the Python reference (checked by the parity test); to confirm physically. */
    data class Config(
        val markerSideMm: Double = 50.0,
        val minViews: Int = 6,
        val minMarkerSidePx: Double = 60.0,
        val maxReprojectionPx: Double = 1.0,
        val minAmbiguityRatio: Double = 2.0,
        val maxAmbiguousCentreMm: Double = 3.0,
        val maxMarkerTiltDeg: Double = 70.0,
        val minCoverageDeg: Double = 30.0,
        val maxAxisResidualMm: Double = 15.0,
        val maxTangentRmsMm: Double = 1.0,
        val minSemiAxisMm: Double = 11.0,
        val maxSemiAxisMm: Double = 60.0,
        val maxCardArmDistanceMm: Double = 250.0,
    )

    /** Where the intrinsics come from. Only the phone's factory calibration is accepted; nothing is ever guessed. */
    enum class CalibrationSource { FACTORY, UNKNOWN }

    /**
     * Camera intrinsics in pixels of the analysed image. [distortion]: Brown-Conrady in Android LENS_DISTORTION order
     * (k1, k2, k3, p1, p2); null = unknown (NOT zero) → measurement refused.
     */
    class Calibration(
        val fx: Double, val fy: Double, val cx: Double, val cy: Double,
        val distortion: DoubleArray?,
        val source: CalibrationSource,
    )

    /** One image: marker corners (TL, TR, BR, BL of the printed marker), silhouette borders at M, shoulder, elbow. */
    data class View(
        val corners: List<Point2>,
        val edgeLeft: Point2,
        val edgeRight: Point2,
        val shoulder: Point2,
        val elbow: Point2,
    )

    enum class ViewRejection { MARKER_TOO_SMALL, REPROJECTION, POSE_AMBIGUOUS, MARKER_TILT }

    enum class Rejection {
        INTRINSICS_UNKNOWN, NOT_ENOUGH_VIEWS, AXIS_INCONSISTENT, CARD_TOO_FAR, COVERAGE_TOO_SMALL, FIT_FAILED,
        IMPLAUSIBLE_SECTION, INCONSISTENT_VIEWS,
    }

    sealed interface Result {
        val rejectedViews: Map<Int, ViewRejection>

        data class Success(
            val perimeterMm: Double, val aMm: Double, val bMm: Double, val coverageDeg: Double,
            val tangentRmsMm: Double, val viewsUsed: Int, override val rejectedViews: Map<Int, ViewRejection>,
        ) : Result

        data class Rejected(
            val reason: Rejection, val detail: String, override val rejectedViews: Map<Int, ViewRejection>,
        ) : Result
    }

    /** Card → camera rotation [r] (row-major 3×3), card origin in camera frame [t] (mm). */
    class Pose(
        val r: DoubleArray, val t: DoubleArray, val reprojectionPx: Double, val ambiguityRatio: Double,
        val tiltDeg: Double, val alternativeCentreMm: Double,
    ) {
        val cameraCentre: DoubleArray get() = neg(mtv(r, t))
    }

    /**
     * Builds one [View] from what the app already has per keyframe: the 4 marker corners (ArucoDetector), the arm mask
     * (MobileSAM) and the arm frame (pose detector). The silhouette points are the mask borders on the normal through M.
     * Null when the mask has no clear border at M (the view is then not used).
     */
    fun viewFrom(corners: List<Point2>, mask: FloatMask, arm: ArmFrame, widths: WidthEstimator): View? {
        if (corners.size != 4) return null
        val (left, right) = widths.edgesAlongNormal(mask, arm.mid, arm.normal) ?: return null
        return View(corners, left, right, arm.shoulder, arm.elbow)
    }

    // ------------------------------------------------------------------------------------------------ camera model

    private fun distort(x: Double, y: Double, d: DoubleArray): DoubleArray {
        val (k1, k2, k3) = Triple(d[0], d[1], d[2])
        val (p1, p2) = d[3] to d[4]
        val r2 = x * x + y * y
        val radial = 1 + k1 * r2 + k2 * r2 * r2 + k3 * r2 * r2 * r2
        return doubleArrayOf(
            x * radial + 2 * p1 * x * y + p2 * (r2 + 2 * x * x),
            y * radial + p1 * (r2 + 2 * y * y) + 2 * p2 * x * y,
        )
    }

    /** Pixel → undistorted normalised coordinates (x/z, y/z): fixed-point inversion of Brown-Conrady. */
    fun undistort(p: Point2, k: Calibration): DoubleArray {
        val xd = (p.x - k.cx) / k.fx
        val yd = (p.y - k.cy) / k.fy
        val d = k.distortion
        if (d == null || d.all { it == 0.0 }) return doubleArrayOf(xd, yd)
        var x = xd
        var y = yd
        repeat(30) {
            val q = distort(x, y, d)
            x -= q[0] - xd
            y -= q[1] - yd
        }
        return doubleArrayOf(x, y)
    }

    fun project(pCam: DoubleArray, k: Calibration): Point2 {
        var x = pCam[0] / pCam[2]
        var y = pCam[1] / pCam[2]
        val d = k.distortion
        if (d != null && d.any { it != 0.0 }) distort(x, y, d).let { x = it[0]; y = it[1] }
        return Point2(k.fx * x + k.cx, k.fy * y + k.cy)
    }

    // ------------------------------------------------------------------------------------------------- marker pose

    fun markerObjectPoints(sideMm: Double): List<DoubleArray> {
        val h = sideMm / 2
        return listOf(doubleArrayOf(-h, h, 0.0), doubleArrayOf(h, h, 0.0), doubleArrayOf(h, -h, 0.0), doubleArrayOf(-h, -h, 0.0))
    }

    private fun homography(obj: List<DoubleArray>, xn: List<DoubleArray>): DoubleArray {
        // 4 correspondences, h33 = 1: an 8×8 linear system.
        val a = Array(8) { DoubleArray(8) }
        val b = DoubleArray(8)
        for (i in 0 until 4) {
            val (X, Y) = obj[i][0] to obj[i][1]
            val (x, y) = xn[i][0] to xn[i][1]
            a[2 * i] = doubleArrayOf(X, Y, 1.0, 0.0, 0.0, 0.0, -x * X, -x * Y); b[2 * i] = x
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, X, Y, 1.0, -y * X, -y * Y); b[2 * i + 1] = y
        }
        val h = LinAlg.solve(a, b) ?: throw ArithmeticException("degenerate marker corners")
        return h + 1.0
    }

    private fun reprojRms(r: DoubleArray, t: DoubleArray, obj: List<DoubleArray>, xn: List<DoubleArray>): Double {
        var s = 0.0
        for (i in obj.indices) {
            val p = add(mv(r, obj[i]), t)
            val dx = p[0] / p[2] - xn[i][0]
            val dy = p[1] / p[2] - xn[i][1]
            s += dx * dx + dy * dy
        }
        return sqrt(s / obj.size)
    }

    /** Gauss-Newton on the normalised reprojection error, rotation updated on the left (R ← exp(w) R). */
    private fun refine(r0: DoubleArray, t0: DoubleArray, obj: List<DoubleArray>, xn: List<DoubleArray>): Pair<DoubleArray, DoubleArray> {
        var r = r0
        var t = t0
        for (it in 0 until 30) {
            val res = DoubleArray(2 * obj.size)
            val j = Array(2 * obj.size) { DoubleArray(6) }
            for (i in obj.indices) {
                val p = add(mv(r, obj[i]), t)
                val (X, Y, Z) = Triple(p[0], p[1], p[2])
                res[2 * i] = X / Z - xn[i][0]
                res[2 * i + 1] = Y / Z - xn[i][1]
                val dproj = arrayOf(doubleArrayOf(1 / Z, 0.0, -X / (Z * Z)), doubleArrayOf(0.0, 1 / Z, -Y / (Z * Z)))
                val skew = arrayOf(doubleArrayOf(0.0, Z, -Y), doubleArrayOf(-Z, 0.0, X), doubleArrayOf(Y, -X, 0.0))
                for (row in 0..1) for (c in 0..2) {
                    j[2 * i + row][c] = (0..2).sumOf { dproj[row][it] * skew[it][c] }
                    j[2 * i + row][3 + c] = dproj[row][c]
                }
            }
            val delta = LinAlg.leastSquares(j, res.map { -it }.toDoubleArray())
            r = mm(rodrigues(delta.copyOfRange(0, 3)), r)
            t = add(t, delta.copyOfRange(3, 6))
            if (norm(delta) < 1e-12) break
        }
        return r to t
    }

    fun markerPose(corners: List<Point2>, k: Calibration, sideMm: Double): Pose {
        val obj = markerObjectPoints(sideMm)
        val xn = corners.map { undistort(it, k) }
        val h = homography(obj, xn)
        val col = { c: Int -> doubleArrayOf(h[c], h[3 + c], h[6 + c]) }
        var r1 = col(0)
        var r2 = col(1)
        var t = col(2)
        val lam = 2.0 / (norm(r1) + norm(r2))
        r1 = scale(r1, lam); r2 = scale(r2, lam); t = scale(t, lam)
        if (t[2] < 0) { r1 = neg(r1); r2 = neg(r2); t = neg(t) }
        val r3 = cross(r1, r2)
        val rInit = LinAlg.nearestRotation(doubleArrayOf(r1[0], r2[0], r3[0], r1[1], r2[1], r3[1], r1[2], r2[2], r3[2]))
        val candidates = ArrayList<Pair<DoubleArray, DoubleArray>>()
        val (ra, ta) = refine(rInit, t, obj, xn)
        candidates += ra to ta
        // Second planar solution: card normal mirrored about the line of sight (the classic planar ambiguity).
        val v = scale(ta, 1 / norm(ta))
        val n1 = doubleArrayOf(ra[2], ra[5], ra[8])
        val n2 = sub(scale(v, 2 * dot(n1, v)), n1)
        val axis = cross(n1, n2)
        val s = norm(axis)
        if (s > 1e-9) {
            val ang = atan2(s, dot(n1, n2))
            candidates += refine(mm(rodrigues(scale(axis, ang / s)), ra), ta, obj, xn)
        }
        val errs = candidates.map { reprojRms(it.first, it.second, obj, xn) }
        val order = errs.indices.sortedBy { errs[it] }
        val (rb, tb) = candidates[order[0]]
        val best = errs[order[0]]
        val second = if (errs.size > 1) errs[order[1]] else Double.POSITIVE_INFINITY
        val gap = if (candidates.size > 1) {
            val (ro, to) = candidates[order[1]]
            norm(sub(neg(mtv(rb, tb)), neg(mtv(ro, to))))
        } else 0.0
        val f = 0.5 * (k.fx + k.fy)
        val viewDir = scale(tb, 1 / norm(tb))
        val tilt = Math.toDegrees(acos(min(1.0, abs(dot(doubleArrayOf(rb[2], rb[5], rb[8]), viewDir)))))
        return Pose(rb, tb, best * f, second / max(best, 1e-12), tilt, gap)
    }

    // ------------------------------------------------------------------------------------------ multi-view geometry

    internal fun rayInCard(pose: Pose, p: Point2, k: Calibration): Pair<DoubleArray, DoubleArray> {
        val xn = undistort(p, k)
        val d = mtv(pose.r, doubleArrayOf(xn[0], xn[1], 1.0))
        return pose.cameraCentre to scale(d, 1 / norm(d))
    }

    /** Least-squares point closest to all rays (origin, unit direction) and RMS distance of the rays to it (mm). */
    fun triangulate(rays: List<Pair<DoubleArray, DoubleArray>>): Pair<DoubleArray, Double> {
        val a = Array(3) { DoubleArray(3) }
        val b = DoubleArray(3)
        for ((o, d) in rays) {
            val p = projector(d)
            for (i in 0..2) {
                for (j in 0..2) a[i][j] += p[3 * i + j]
                b[i] += (0..2).sumOf { p[3 * i + it] * o[it] }
            }
        }
        val x = LinAlg.solve(a, b) ?: throw ArithmeticException("parallel rays")
        val res = rays.map { (o, d) -> norm(mv(projector(d), sub(x, o))) }
        return x to sqrt(res.sumOf { it * it } / res.size)
    }

    /** Smallest arc containing all angles (radians in, degrees out). */
    fun coverageDeg(angles: List<Double>): Double {
        val a = angles.map { ((it % (2 * PI)) + 2 * PI) % (2 * PI) }.sorted()
        if (a.size < 2) return 0.0
        val gaps = (0 until a.size - 1).map { a[it + 1] - a[it] } + (a[0] + 2 * PI - a.last())
        return Math.toDegrees(2 * PI - gaps.max())
    }

    fun ramanujan(a: Double, b: Double): Double {
        val h = ((a - b) / (a + b)).let { it * it }
        return PI * (a + b) * (1 + 3 * h / (10 + sqrt(4 - 3 * h)))
    }

    private class Line(val nx: Double, val nz: Double, val d: Double)

    /** p = (cx, cz, a, b, phi). Signed distance of each tangent line to the ellipse. */
    private fun lineResiduals(lines: List<Line>, p: DoubleArray): DoubleArray {
        val c = cos(p[4])
        val s = sin(p[4])
        return DoubleArray(lines.size) { i ->
            val l = lines[i]
            val na = l.nx * c + l.nz * s
            val nb = -l.nx * s + l.nz * c
            abs(l.d - (l.nx * p[0] + l.nz * p[1])) - sqrt((p[2] * na).let { it * it } + (p[3] * nb).let { it * it })
        }
    }

    /** Dual-conic linear fit, then Gauss-Newton on the geometric tangent distance. Returns (cx, cz, a, b, phi) and RMS. */
    private fun fitEllipseToTangents(lines: List<Line>): Pair<DoubleArray, Double> {
        val sc = max(1.0, lines.map { abs(it.d) }.sorted().let { v -> if (v.size % 2 == 1) v[v.size / 2] else 0.5 * (v[v.size / 2 - 1] + v[v.size / 2]) })
        val rows = lines.map { l ->
            val (u, w, z) = Triple(l.nx, l.nz, -l.d / sc)
            doubleArrayOf(u * u, 2 * u * w, w * w, 2 * u * z, 2 * w * z, z * z)
        }
        val q = LinAlg.smallestRightSingularVector(rows.toTypedArray())
        // Back to mm: C = S Cs S with S = diag(1, 1, 1/sc).
        val c00 = q[0]; val c01 = q[1]; val c11 = q[2]
        val c02 = q[3] / sc; val c12 = q[4] / sc; val c22 = q[5] / (sc * sc)
        if (abs(c22) < 1e-15) throw ArithmeticException("degenerate tangent set")
        // Normalised dual conic of (x-c)^T M^-1 (x-c) = 1: [[c c^T - M, c], [c^T, 1]].
        val cx = c02 / c22
        val cz = c12 / c22
        val m00 = cx * cx - c00 / c22
        val m01 = cx * cz - c01 / c22
        val m11 = cz * cz - c11 / c22
        val (w, vecs) = LinAlg.symmetricEigen(arrayOf(doubleArrayOf(m00, m01), doubleArrayOf(m01, m11)))
        if (w.any { it <= 0 }) throw ArithmeticException("tangent lines are not compatible with an ellipse")
        // w ascending; eigenvector of the largest eigenvalue gives the major axis.
        var p = doubleArrayOf(cx, cz, sqrt(w[1]), sqrt(w[0]), atan2(vecs[1][1], vecs[0][1]))
        for (iter in 0 until 50) {
            val r = lineResiduals(lines, p)
            val j = Array(lines.size) { DoubleArray(5) }
            for (k in 0 until 5) {
                val pp = p.copyOf().also { it[k] += 1e-6 }
                val pm = p.copyOf().also { it[k] -= 1e-6 }
                val rp = lineResiduals(lines, pp)
                val rm = lineResiduals(lines, pm)
                for (i in lines.indices) j[i][k] = (rp[i] - rm[i]) / 2e-6
            }
            val delta = LinAlg.leastSquares(j, r.map { -it }.toDoubleArray())
            p = DoubleArray(5) { p[it] + delta[it] }
            if (norm(delta) < 1e-10) break
        }
        val res = lineResiduals(lines, p)
        val rms = sqrt(res.sumOf { it * it } / res.size)
        if (p[3] > p[2]) p = doubleArrayOf(p[0], p[1], p[3], p[2], p[4] + PI / 2)
        return p to rms
    }

    // ------------------------------------------------------------------------------------------ full measurement

    fun measure(views: List<View>, k: Calibration, cfg: Config = Config()): Result {
        if (k.source != CalibrationSource.FACTORY || k.distortion == null || k.distortion.size != 5) {
            return Result.Rejected(Rejection.INTRINSICS_UNKNOWN, "factory calibration unavailable: no value is assumed", emptyMap())
        }
        val poses = ArrayList<Pose>()
        val kept = ArrayList<View>()
        val rejected = LinkedHashMap<Int, ViewRejection>()
        views.forEachIndexed { i, v ->
            val side = (0 until 4).map { (v.corners[it] - v.corners[(it + 1) % 4]).let { d -> hypot(d.x, d.y) } }.average()
            if (side < cfg.minMarkerSidePx) {
                rejected[i] = ViewRejection.MARKER_TOO_SMALL
                return@forEachIndexed
            }
            val p = try { markerPose(v.corners, k, cfg.markerSideMm) } catch (e: ArithmeticException) {
                rejected[i] = ViewRejection.REPROJECTION
                return@forEachIndexed
            }
            when {
                !(p.reprojectionPx <= cfg.maxReprojectionPx) -> rejected[i] = ViewRejection.REPROJECTION
                p.ambiguityRatio < cfg.minAmbiguityRatio && p.alternativeCentreMm > cfg.maxAmbiguousCentreMm ->
                    rejected[i] = ViewRejection.POSE_AMBIGUOUS
                p.tiltDeg > cfg.maxMarkerTiltDeg -> rejected[i] = ViewRejection.MARKER_TILT
                else -> { poses += p; kept += v }
            }
        }
        fun reject(reason: Rejection, detail: String) = Result.Rejected(reason, detail, rejected)
        if (kept.size < cfg.minViews) return reject(Rejection.NOT_ENOUGH_VIEWS, "${kept.size} valid views of ${views.size}")

        val (s, sRes) = triangulate(poses.indices.map { rayInCard(poses[it], kept[it].shoulder, k) })
        val (e, eRes) = triangulate(poses.indices.map { rayInCard(poses[it], kept[it].elbow, k) })
        if (max(sRes, eRes) > cfg.maxAxisResidualMm) {
            return reject(Rejection.AXIS_INCONSISTENT, "shoulder %.1f mm, elbow %.1f mm".format(sRes, eRes))
        }
        val axis = scale(sub(e, s), 1 / norm(sub(e, s)))
        val mid = scale(add(s, e), 0.5)
        val toCard = neg(s)
        val cardToAxis = norm(sub(toCard, scale(axis, dot(toCard, axis))))
        if (cardToAxis > cfg.maxCardArmDistanceMm) {
            return reject(Rejection.CARD_TOO_FAR, "%.0f mm between the card and the arm axis".format(cardToAxis))
        }
        var e1 = cross(axis, doubleArrayOf(0.0, 0.0, 1.0))
        if (norm(e1) < 1e-6) e1 = cross(axis, doubleArrayOf(1.0, 0.0, 0.0))
        e1 = scale(e1, 1 / norm(e1))
        val e2 = cross(axis, e1)
        fun to2d(x: DoubleArray) = sub(x, mid).let { doubleArrayOf(dot(it, e1), dot(it, e2)) }

        val lines = ArrayList<Line>()
        val angles = ArrayList<Double>()
        for (i in poses.indices) {
            val c2 = to2d(poses[i].cameraCentre)
            angles += atan2(c2[1], c2[0])
            for (px in listOf(kept[i].edgeLeft, kept[i].edgeRight)) {
                val d = rayInCard(poses[i], px, k).second
                var dx = dot(d, e1)
                var dz = dot(d, e2)
                val n = hypot(dx, dz); dx /= n; dz /= n
                var nx = -dz
                var nz = dx
                var dist = nx * c2[0] + nz * c2[1]
                if (dist < 0) { nx = -nx; nz = -nz; dist = -dist }
                lines += Line(nx, nz, dist)
            }
        }
        val cov = coverageDeg(angles)
        if (cov < cfg.minCoverageDeg) {
            return reject(Rejection.COVERAGE_TOO_SMALL, "%.0f° around the arm (minimum %.0f°)".format(cov, cfg.minCoverageDeg))
        }
        val (prm, rms) = try { fitEllipseToTangents(lines) } catch (ex: ArithmeticException) {
            return reject(Rejection.FIT_FAILED, ex.message ?: "fit failed")
        }
        var a = abs(prm[2])
        var b = abs(prm[3])
        if (b > a) { val tmp = a; a = b; b = tmp }
        if (!(cfg.minSemiAxisMm <= b && b <= a && a <= cfg.maxSemiAxisMm)) {
            return reject(Rejection.IMPLAUSIBLE_SECTION, "semi-axes %.1f / %.1f mm".format(a, b))
        }
        if (rms > cfg.maxTangentRmsMm) {
            return reject(Rejection.INCONSISTENT_VIEWS, "tangents %.2f mm from the ellipse (card or arm moved?)".format(rms))
        }
        return Result.Success(ramanujan(a, b), a, b, cov, rms, kept.size, rejected)
    }

    // ------------------------------------------------------------------------------- small vector helpers (3-D)

    private fun add(a: DoubleArray, b: DoubleArray) = DoubleArray(a.size) { a[it] + b[it] }
    private fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(a.size) { a[it] - b[it] }
    private fun neg(a: DoubleArray) = DoubleArray(a.size) { -a[it] }
    private fun scale(a: DoubleArray, s: Double) = DoubleArray(a.size) { a[it] * s }
    private fun dot(a: DoubleArray, b: DoubleArray) = a.indices.sumOf { a[it] * b[it] }
    private fun norm(a: DoubleArray) = sqrt(dot(a, a))
    private fun cross(a: DoubleArray, b: DoubleArray) =
        doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun mv(m: DoubleArray, v: DoubleArray) = DoubleArray(3) { i -> (0..2).sumOf { m[3 * i + it] * v[it] } }
    private fun mtv(m: DoubleArray, v: DoubleArray) = DoubleArray(3) { i -> (0..2).sumOf { m[3 * it + i] * v[it] } }
    private fun mm(a: DoubleArray, b: DoubleArray) =
        DoubleArray(9) { idx -> val i = idx / 3; val j = idx % 3; (0..2).sumOf { a[3 * i + it] * b[3 * it + j] } }
    private fun projector(d: DoubleArray) = DoubleArray(9) { idx -> (if (idx / 3 == idx % 3) 1.0 else 0.0) - d[idx / 3] * d[idx % 3] }

    private fun rodrigues(w: DoubleArray): DoubleArray {
        val th = norm(w)
        if (th < 1e-12) return doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        val (x, y, z) = Triple(w[0] / th, w[1] / th, w[2] / th)
        val kx = doubleArrayOf(0.0, -z, y, z, 0.0, -x, -y, x, 0.0)
        val kk = mm(kx, kx)
        return DoubleArray(9) { (if (it % 4 == 0) 1.0 else 0.0) + sin(th) * kx[it] + (1 - cos(th)) * kk[it] }
    }

    /** Dense linear algebra for the small systems above (≤ 9 unknowns). */
    internal object LinAlg {
        /** Gaussian elimination with partial pivoting; null if singular. */
        fun solve(a0: Array<DoubleArray>, b0: DoubleArray): DoubleArray? {
            val n = b0.size
            val a = Array(n) { a0[it].copyOf() }
            val b = b0.copyOf()
            for (c in 0 until n) {
                val p = (c until n).maxBy { abs(a[it][c]) }
                if (abs(a[p][c]) < 1e-300) return null
                a[c] = a[p].also { a[p] = a[c] }
                b[c] = b[p].also { b[p] = b[c] }
                for (r in c + 1 until n) {
                    val f = a[r][c] / a[c][c]
                    for (k in c until n) a[r][k] -= f * a[c][k]
                    b[r] -= f * b[c]
                }
            }
            val x = DoubleArray(n)
            for (r in n - 1 downTo 0) x[r] = (b[r] - (r + 1 until n).sumOf { a[r][it] * x[it] }) / a[r][r]
            return x
        }

        /** Cyclic Jacobi: eigenvalues ascending, eigenvectors as COLUMNS of the returned matrix (vecs[row][col]). */
        fun symmetricEigen(m: Array<DoubleArray>): Pair<DoubleArray, Array<DoubleArray>> {
            val n = m.size
            val a = Array(n) { m[it].copyOf() }
            val v = Array(n) { i -> DoubleArray(n) { j -> if (i == j) 1.0 else 0.0 } }
            for (sweep in 0 until 100) {
                var off = 0.0
                for (i in 0 until n) for (j in i + 1 until n) off += a[i][j] * a[i][j]
                if (off < 1e-300) break
                for (p in 0 until n) for (q in p + 1 until n) {
                    if (abs(a[p][q]) < 1e-300) continue
                    val theta = (a[q][q] - a[p][p]) / (2 * a[p][q])
                    val t = (if (theta >= 0) 1.0 else -1.0) / (abs(theta) + sqrt(theta * theta + 1))
                    val c = 1 / sqrt(t * t + 1)
                    val s = t * c
                    for (k in 0 until n) {
                        val akp = a[k][p]; val akq = a[k][q]
                        a[k][p] = c * akp - s * akq; a[k][q] = s * akp + c * akq
                    }
                    for (k in 0 until n) {
                        val apk = a[p][k]; val aqk = a[q][k]
                        a[p][k] = c * apk - s * aqk; a[q][k] = s * apk + c * aqk
                    }
                    for (k in 0 until n) {
                        val vkp = v[k][p]; val vkq = v[k][q]
                        v[k][p] = c * vkp - s * vkq; v[k][q] = s * vkp + c * vkq
                    }
                }
            }
            val order = (0 until n).sortedBy { a[it][it] }
            val w = DoubleArray(n) { a[order[it]][order[it]] }
            val vec = Array(n) { r -> DoubleArray(n) { c -> v[r][order[c]] } }
            return w to vec
        }

        /** argmin ||J x - r|| with tiny singular directions dropped (as numpy lstsq on a rank-deficient J). */
        fun leastSquares(j: Array<DoubleArray>, r: DoubleArray): DoubleArray {
            val n = j[0].size
            val jtj = Array(n) { a -> DoubleArray(n) { b -> j.sumOf { it[a] * it[b] } } }
            val jtr = DoubleArray(n) { a -> j.indices.sumOf { j[it][a] * r[it] } }
            val (w, v) = symmetricEigen(jtj)
            val cutoff = 1e-13 * w.last()
            val x = DoubleArray(n)
            for (k in 0 until n) {
                if (w[k] <= cutoff) continue
                val coef = (0 until n).sumOf { v[it][k] * jtr[it] } / w[k]
                for (i in 0 until n) x[i] += coef * v[i][k]
            }
            return x
        }

        /** Unit vector minimising ||A q|| (smallest eigenvector of A^T A). */
        fun smallestRightSingularVector(a: Array<DoubleArray>): DoubleArray {
            val n = a[0].size
            val ata = Array(n) { p -> DoubleArray(n) { q -> a.sumOf { it[p] * it[q] } } }
            val (_, v) = symmetricEigen(ata)
            return DoubleArray(n) { v[it][0] }
        }

        /** Rotation closest to M (polar decomposition R = M (M^T M)^-1/2, determinant forced to +1). */
        fun nearestRotation(m: DoubleArray): DoubleArray {
            val mt = Array(3) { i -> DoubleArray(3) { j -> (0..2).sumOf { m[3 * it + i] * m[3 * it + j] } } }
            val (w, v) = symmetricEigen(mt)  // ascending: w[0] is the smallest singular value squared
            val det = m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])
            val inv = DoubleArray(3) { k -> (if (k == 0 && det < 0) -1.0 else 1.0) / sqrt(max(w[k], 1e-300)) }
            val s = DoubleArray(9) { idx -> val i = idx / 3; val j = idx % 3; (0..2).sumOf { v[i][it] * inv[it] * v[j][it] } }
            return DoubleArray(9) { idx -> val i = idx / 3; val j = idx % 3; (0..2).sumOf { m[3 * i + it] * s[3 * it + j] } }
        }
    }
}
