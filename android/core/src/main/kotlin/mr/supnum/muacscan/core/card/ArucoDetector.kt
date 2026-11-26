package mr.supnum.muacscan.core.card

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A detected marker: id and its 4 corners (top-left, top-right, bottom-right, bottom-left in the marker frame). */
data class ArucoMarker(val id: Int, val corners: List<Point2>)

/**
 * Minimal ArUco detector for the 4×4 dictionary of the fallback card (§2.5, T3.8), in pure Kotlin.
 *
 * Replaces OpenCV, whose Android library alone (≈ 12.5 MB compressed, 33 MB installed) would push
 * the APK above the 80 MB limit (§3) — see docs/DECISIONS.md. Validated against OpenCV and exact
 * ground truth on synthetic perspective renders in ArucoDetectorTest.
 *
 * Pipeline: adaptive threshold (local mean, integral image) at several window sizes → 4-connected
 * dark components → convex hull → quadrilateral → sample the 6×6 cell grid through a homography →
 * dictionary lookup in the 4 rotations → sub-pixel corners from lines fitted to the edge gradient.
 */
class ArucoDetector(private val config: MeasurementConfig.Card = MeasurementConfig.Card()) {

    fun detect(gray: FloatArray, width: Int, height: Int): List<ArucoMarker> {
        require(gray.size == width * height) { "size mismatch" }
        val integral = integral(gray, width, height)
        val found = ArrayList<ArucoMarker>()
        val minSide = min(width, height)
        for (fraction in config.thresholdWindowFractions) {
            val win = max(3, (minSide * fraction).roundToInt() or 1)
            val dark = threshold(gray, integral, width, height, win)
            for (quad in candidateQuads(dark, width, height)) {
                val m = decode(gray, width, height, quad) ?: continue
                // Same marker found at another window size → keep the first.
                if (found.any { it.id == m.id && it.corners[0].distanceTo(m.corners[0]) < 0.25 * side(m.corners) }) continue
                found += m.copy(corners = refineCorners(gray, width, height, m.corners))
            }
        }
        return found
    }

    // ---------------------------------------------------------------------------------------------
    // Thresholding and candidates
    // ---------------------------------------------------------------------------------------------

    private fun integral(g: FloatArray, w: Int, h: Int): DoubleArray {
        val s = DoubleArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0.0
            for (x in 0 until w) {
                row += g[y * w + x]
                s[(y + 1) * (w + 1) + x + 1] = s[y * (w + 1) + x + 1] + row
            }
        }
        return s
    }

    private fun threshold(g: FloatArray, s: DoubleArray, w: Int, h: Int, win: Int): BooleanArray {
        val r = win / 2
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - r); val y1 = min(h, y + r + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - r); val x1 = min(w, x + r + 1)
                val sum = s[y1 * (w + 1) + x1] - s[y0 * (w + 1) + x1] - s[y1 * (w + 1) + x0] + s[y0 * (w + 1) + x0]
                val mean = sum / ((x1 - x0) * (y1 - y0))
                out[y * w + x] = g[y * w + x] < mean - config.thresholdOffset
            }
        }
        return out
    }

    private fun candidateQuads(dark: BooleanArray, w: Int, h: Int): List<List<Point2>> {
        val labels = IntArray(w * h)
        val stack = IntArray(w * h)
        val quads = ArrayList<List<Point2>>()
        val minPerimeter = config.minMarkerPerimeterFraction * 2 * (w + h)
        var label = 0
        for (start in dark.indices) {
            if (!dark[start] || labels[start] != 0) continue
            label++
            var top = 0
            stack[top++] = start
            labels[start] = label
            val pts = ArrayList<Int>()
            var minX = w; var maxX = 0; var minY = h; var maxY = 0
            while (top > 0) {
                val i = stack[--top]
                pts += i
                val x = i % w; val y = i / w
                minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
                if (x > 0 && dark[i - 1] && labels[i - 1] == 0) { labels[i - 1] = label; stack[top++] = i - 1 }
                if (x < w - 1 && dark[i + 1] && labels[i + 1] == 0) { labels[i + 1] = label; stack[top++] = i + 1 }
                if (y > 0 && dark[i - w] && labels[i - w] == 0) { labels[i - w] = label; stack[top++] = i - w }
                if (y < h - 1 && dark[i + w] && labels[i + w] == 0) { labels[i + w] = label; stack[top++] = i + w }
            }
            val bw = maxX - minX + 1; val bh = maxY - minY + 1
            if (2 * (bw + bh) < minPerimeter) continue
            if (minX == 0 || minY == 0 || maxX == w - 1 || maxY == h - 1) continue // touches border
            if (max(bw, bh) > 4 * min(bw, bh)) continue
            val quad = quadFromHull(convexHull(boundaryPoints(pts, w))) ?: continue
            if (!isPlausibleQuad(quad, minPerimeter)) continue
            quads += quad
        }
        return quads
    }

    /** Pixel corners of each pixel's extreme positions per row: enough for the convex hull. */
    private fun boundaryPoints(pixels: List<Int>, w: Int): List<Point2> {
        val minX = HashMap<Int, Int>(); val maxX = HashMap<Int, Int>()
        for (i in pixels) {
            val x = i % w; val y = i / w
            minX[y] = min(minX[y] ?: x, x); maxX[y] = max(maxX[y] ?: x, x)
        }
        val out = ArrayList<Point2>(minX.size * 4)
        for ((y, x0) in minX) {
            val x1 = maxX.getValue(y)
            // Pixel (x, y) covers [x, x+1) × [y, y+1).
            out += Point2(x0.toDouble(), y.toDouble()); out += Point2(x0.toDouble(), y + 1.0)
            out += Point2(x1 + 1.0, y.toDouble()); out += Point2(x1 + 1.0, y + 1.0)
        }
        return out
    }

    private fun convexHull(points: List<Point2>): List<Point2> {
        val p = points.distinct().sortedWith(compareBy({ it.x }, { it.y }))
        if (p.size < 3) return p
        fun cross(o: Point2, a: Point2, b: Point2) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lower = ArrayList<Point2>()
        for (pt in p) { while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), pt) <= 0) lower.removeAt(lower.size - 1); lower += pt }
        val upper = ArrayList<Point2>()
        for (pt in p.asReversed()) { while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), pt) <= 0) upper.removeAt(upper.size - 1); upper += pt }
        return lower.dropLast(1) + upper.dropLast(1)
    }

    /** Largest quadrilateral approximating a convex hull: farthest pair as one diagonal, then the farthest points on each side. */
    private fun quadFromHull(hull: List<Point2>): List<Point2>? {
        if (hull.size < 4) return null
        var a = 0; var c = 0; var best = -1.0
        for (i in hull.indices) for (j in i + 1 until hull.size) {
            val d = hull[i].distanceTo(hull[j]); if (d > best) { best = d; a = i; c = j }
        }
        val pa = hull[a]; val pc = hull[c]
        fun signedDist(p: Point2) = ((pc.x - pa.x) * (p.y - pa.y) - (pc.y - pa.y) * (p.x - pa.x)) / best
        var b = -1; var d = -1; var maxPos = 0.0; var maxNeg = 0.0
        for (i in hull.indices) {
            val s = signedDist(hull[i])
            if (s > maxPos) { maxPos = s; b = i }
            if (s < maxNeg) { maxNeg = s; d = i }
        }
        if (b < 0 || d < 0) return null
        // Order the corners around the polygon (clockwise in image coordinates, y down).
        return listOf(pa, hull[b], pc, hull[d]).let { q -> if (area(q) < 0) q.reversed() else q }
    }

    private fun area(q: List<Point2>): Double = 0.5 * (q.indices).sumOf { i -> val p = q[i]; val n = q[(i + 1) % q.size]; p.x * n.y - n.x * p.y }

    private fun side(q: List<Point2>): Double = (0 until 4).sumOf { q[it].distanceTo(q[(it + 1) % 4]) } / 4

    private fun isPlausibleQuad(q: List<Point2>, minPerimeter: Double): Boolean {
        val sides = (0 until 4).map { q[it].distanceTo(q[(it + 1) % 4]) }
        if (sides.sum() < minPerimeter) return false
        if (sides.max() > config.maxSideRatio * sides.min()) return false
        // Convex: all cross products with the same sign.
        val crosses = (0 until 4).map { i ->
            val a = q[i]; val b = q[(i + 1) % 4]; val c = q[(i + 2) % 4]
            (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
        }
        return crosses.all { it > 0 } || crosses.all { it < 0 }
    }

    // ---------------------------------------------------------------------------------------------
    // Decoding
    // ---------------------------------------------------------------------------------------------

    /**
     * Samples the 6×6 grid with each of the 4 cyclic orderings of the quad (= the 4 marker
     * rotations) and looks the inner 4×4 bits up in the dictionary.
     */
    private fun decode(g: FloatArray, w: Int, h: Int, quad: List<Point2>): ArucoMarker? {
        for (rot in 0 until 4) {
            val q = List(4) { k -> quad[(k + rot) % 4] }
            val bits = sampleGrid(g, w, h, q) ?: return null
            var whiteBorder = 0
            for (r in 0 until GRID) for (c in 0 until GRID) {
                if ((r == 0 || c == 0 || r == GRID - 1 || c == GRID - 1) && bits[r * GRID + c]) whiteBorder++
            }
            if (whiteBorder > config.maxBorderErrors) return null
            var inner = 0
            for (r in 1..4) for (c in 1..4) inner = (inner shl 1) or (if (bits[r * GRID + c]) 1 else 0)
            val idx = Dict4x4.CODES.indexOfFirst { Integer.bitCount(it xor inner) <= config.maxCorrectionBits }
            if (idx >= 0) return ArucoMarker(idx, q)
        }
        return null
    }

    /** true = white cell. Null when the quad leaves the image or has no contrast. */
    private fun sampleGrid(g: FloatArray, w: Int, h: Int, quad: List<Point2>): BooleanArray? {
        val hm = Homography.fromUnitSquare(quad) ?: return null
        val values = DoubleArray(GRID * GRID)
        val sub = config.cellSamples
        for (r in 0 until GRID) for (c in 0 until GRID) {
            var sum = 0.0
            // Sample the central half of each cell, away from the cell borders.
            for (j in 0 until sub) for (i in 0 until sub) {
                val p = hm.map((c + 0.25 + 0.5 * (i + 0.5) / sub) / GRID, (r + 0.25 + 0.5 * (j + 0.5) / sub) / GRID)
                val x = p.x.toInt(); val y = p.y.toInt()
                if (p.x < 0 || p.y < 0 || x >= w || y >= h) return null
                sum += g[y * w + x]
            }
            values[r * GRID + c] = sum / (sub * sub)
        }
        val thr = otsu(values) ?: return null
        return BooleanArray(values.size) { values[it] > thr }
    }

    private fun otsu(values: DoubleArray): Double? {
        val sorted = values.sorted()
        if (sorted.last() - sorted.first() < config.minContrast) return null
        var bestT = 0.0; var bestVar = -1.0
        for (k in 1 until sorted.size) {
            val lo = sorted.subList(0, k); val hi = sorted.subList(k, sorted.size)
            val m0 = lo.average(); val m1 = hi.average()
            val v = lo.size.toDouble() * hi.size * (m0 - m1) * (m0 - m1)
            if (v > bestVar) { bestVar = v; bestT = (sorted[k - 1] + sorted[k]) / 2 }
        }
        return bestT
    }

    // ---------------------------------------------------------------------------------------------
    // Sub-pixel corners
    // ---------------------------------------------------------------------------------------------

    /** Fits a line to the gradient maximum along each side, then intersects adjacent lines. */
    private fun refineCorners(g: FloatArray, w: Int, h: Int, q: List<Point2>): List<Point2> {
        val lines = (0 until 4).map { i -> fitEdge(g, w, h, q[i], q[(i + 1) % 4]) ?: return q }
        val out = (0 until 4).map { i -> intersect(lines[(i + 3) % 4], lines[i]) ?: return q }
        // Reject a refinement that moved a corner too far (bad fit).
        val tol = config.maxCornerRefinementPx
        return if ((0 until 4).all { out[it].distanceTo(q[it]) <= tol }) out else q
    }

    private class Line(val p: Point2, val d: Point2)

    private fun fitEdge(g: FloatArray, w: Int, h: Int, a: Point2, b: Point2): Line? {
        val len = a.distanceTo(b)
        val dir = (b - a) / len
        val normal = Point2(-dir.y, dir.x)
        val samples = ArrayList<Point2>()
        val n = config.edgeSamples
        val search = config.edgeSearchPx
        for (k in 0 until n) {
            val t = 0.15 + 0.7 * k / (n - 1)
            val base = a + (b - a) * t
            var bestS = 0.0; var bestG = -1.0
            val steps = (2 * search / EDGE_STEP).toInt()
            val grads = DoubleArray(steps + 1)
            for (s in 0..steps) {
                val off = -search + s * EDGE_STEP
                val p1 = base + normal * (off - 0.5); val p2 = base + normal * (off + 0.5)
                grads[s] = abs(bilinear(g, w, h, p2.x, p2.y) - bilinear(g, w, h, p1.x, p1.y))
            }
            var bi = 0
            for (s in grads.indices) if (grads[s] > bestG) { bestG = grads[s]; bi = s }
            if (bi == 0 || bi == steps) continue
            // Parabolic peak interpolation.
            val gm = grads[bi - 1]; val g0 = grads[bi]; val gp = grads[bi + 1]
            val denom = gm - 2 * g0 + gp
            val delta = if (abs(denom) > 1e-12) 0.5 * (gm - gp) / denom else 0.0
            bestS = -search + (bi + delta) * EDGE_STEP
            samples += base + normal * bestS
        }
        if (samples.size < max(3, n / 2)) return null
        // Total least squares line.
        val cx = samples.sumOf { it.x } / samples.size; val cy = samples.sumOf { it.y } / samples.size
        var sxx = 0.0; var sxy = 0.0; var syy = 0.0
        for (p in samples) { val dx = p.x - cx; val dy = p.y - cy; sxx += dx * dx; sxy += dx * dy; syy += dy * dy }
        val theta = 0.5 * kotlin.math.atan2(2 * sxy, sxx - syy)
        return Line(Point2(cx, cy), Point2(kotlin.math.cos(theta), kotlin.math.sin(theta)))
    }

    private fun intersect(l1: Line, l2: Line): Point2? {
        val den = l1.d.x * l2.d.y - l1.d.y * l2.d.x
        if (abs(den) < 1e-9) return null
        val t = ((l2.p.x - l1.p.x) * l2.d.y - (l2.p.y - l1.p.y) * l2.d.x) / den
        return l1.p + l1.d * t
    }

    /** Bilinear sample with pixel centres at i + 0.5 (same convention as FloatMask). */
    private fun bilinear(g: FloatArray, w: Int, h: Int, x: Double, y: Double): Double {
        val gx = (x - 0.5).coerceIn(0.0, w - 1.0); val gy = (y - 0.5).coerceIn(0.0, h - 1.0)
        val x0 = gx.toInt().coerceAtMost(w - 2); val y0 = gy.toInt().coerceAtMost(h - 2)
        val tx = gx - x0; val ty = gy - y0
        val i = y0 * w + x0
        return (g[i] * (1 - tx) + g[i + 1] * tx) * (1 - ty) + (g[i + w] * (1 - tx) + g[i + w + 1] * tx) * ty
    }

    private companion object {
        const val GRID = 6
        const val EDGE_STEP = 0.25
    }
}

/** Projective map from the unit square (u, v ∈ [0, 1]) to a quadrilateral. */
internal class Homography private constructor(private val h: DoubleArray) {
    fun map(u: Double, v: Double): Point2 {
        val w = h[6] * u + h[7] * v + 1.0
        return Point2((h[0] * u + h[1] * v + h[2]) / w, (h[3] * u + h[4] * v + h[5]) / w)
    }

    companion object {
        /** Corners q[0..3] are the images of (0,0), (1,0), (1,1), (0,1). Heckbert's closed form. */
        fun fromUnitSquare(q: List<Point2>): Homography? {
            val (p0, p1, p2, p3) = q
            val sx = p0.x - p1.x + p2.x - p3.x
            val sy = p0.y - p1.y + p2.y - p3.y
            val dx1 = p1.x - p2.x; val dx2 = p3.x - p2.x
            val dy1 = p1.y - p2.y; val dy2 = p3.y - p2.y
            val den = dx1 * dy2 - dx2 * dy1
            if (abs(den) < 1e-12) return null
            val g = (sx * dy2 - dx2 * sy) / den
            val hh = (dx1 * sy - sx * dy1) / den
            return Homography(doubleArrayOf(
                p1.x - p0.x + g * p1.x, p3.x - p0.x + hh * p3.x, p0.x,
                p1.y - p0.y + g * p1.y, p3.y - p0.y + hh * p3.y, p0.y,
                g, hh,
            ))
        }
    }
}

/** DICT_4X4_50 inner 4×4 bits (1 = white, row-major, MSB first), from research/scripts/make_aruco_reference.py. */
internal object Dict4x4 {
    val CODES = intArrayOf(
        0xB532, 0x0F9A, 0x332D, 0x9946, 0x549E, 0x79CD, 0x9E2E, 0xC4F2, 0xFEDA, 0xCF56,
        0xF991, 0x11A7, 0x0EB7, 0x2A0F, 0x24B1, 0x263E, 0x4665, 0x6600, 0x6C5E, 0x76AF,
        0x868B, 0xB02B, 0xCCD5, 0xDD82, 0xFE47, 0x9471, 0xACE4, 0xA554, 0x2123, 0x346F,
        0x4415, 0x57B2, 0x9ECF, 0xF0CB, 0x08AE, 0x0929, 0x1875, 0x04FF, 0x0DF6, 0x1C5A,
        0x1718, 0x2A28, 0x328C, 0x38B2, 0x24E8, 0x2EEB, 0x2D3F, 0x4B64, 0x502E, 0x5013,
    )
}

/** Scale of the card mode from a detected marker (§2.5). */
object CardScale {
    fun mmPerPx(marker: ArucoMarker, markerSideMm: Double): Double =
        markerSideMm / ((0 until 4).sumOf { marker.corners[it].distanceTo(marker.corners[(it + 1) % 4]) } / 4)
}
