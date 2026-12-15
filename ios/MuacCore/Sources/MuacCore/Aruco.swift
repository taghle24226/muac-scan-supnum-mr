import Foundation

/// A detected marker: id and its 4 corners (top-left, top-right, bottom-right, bottom-left in the marker frame).
public struct ArucoMarker: Equatable {
    public var id: Int
    public var corners: [Point2]
}

/// Minimal ArUco detector for the 4x4 dictionary of the fallback card, in pure Swift (no OpenCV). Port of the
/// Kotlin ArucoDetector, validated against OpenCV there.
///
/// Pipeline: adaptive threshold (local mean, integral image) at several window sizes, 4-connected dark components,
/// convex hull, quadrilateral, sample the 6x6 cell grid through a homography, dictionary lookup in the 4 rotations,
/// sub-pixel corners from lines fitted to the edge gradient.
public struct ArucoDetector {
    private let config: MeasurementConfig.Card
    private static let grid = 6
    private static let edgeStep = 0.25

    public init(_ config: MeasurementConfig.Card = MeasurementConfig.Card()) { self.config = config }

    public func detect(gray: [Float], width: Int, height: Int) -> [ArucoMarker] {
        precondition(gray.count == width * height, "size mismatch")
        let integral = integralImage(gray, width, height)
        var found: [ArucoMarker] = []
        let minSide = min(width, height)
        for fraction in config.thresholdWindowFractions {
            let win = max(3, Int((Double(minSide) * fraction + 0.5).rounded(.down)) | 1)
            let dark = threshold(gray, integral, width, height, win)
            for quad in candidateQuads(dark, width, height) {
                guard let m = decode(gray, width, height, quad) else { continue }
                // Same marker found at another window size: keep the first.
                if found.contains(where: { $0.id == m.id && $0.corners[0].distance(to: m.corners[0]) < 0.25 * side(m.corners) }) { continue }
                found.append(ArucoMarker(id: m.id, corners: refineCorners(gray, width, height, m.corners)))
            }
        }
        return found
    }

    // MARK: Thresholding and candidates

    private func integralImage(_ g: [Float], _ w: Int, _ h: Int) -> [Double] {
        var s = [Double](repeating: 0, count: (w + 1) * (h + 1))
        for y in 0..<h {
            var row = 0.0
            for x in 0..<w {
                row += Double(g[y * w + x])
                s[(y + 1) * (w + 1) + x + 1] = s[y * (w + 1) + x + 1] + row
            }
        }
        return s
    }

    private func threshold(_ g: [Float], _ s: [Double], _ w: Int, _ h: Int, _ win: Int) -> [Bool] {
        let r = win / 2
        var out = [Bool](repeating: false, count: w * h)
        for y in 0..<h {
            let y0 = max(0, y - r), y1 = min(h, y + r + 1)
            for x in 0..<w {
                let x0 = max(0, x - r), x1 = min(w, x + r + 1)
                let sum = s[y1 * (w + 1) + x1] - s[y0 * (w + 1) + x1] - s[y1 * (w + 1) + x0] + s[y0 * (w + 1) + x0]
                let mean = sum / Double((x1 - x0) * (y1 - y0))
                out[y * w + x] = Double(g[y * w + x]) < mean - config.thresholdOffset
            }
        }
        return out
    }

    private func candidateQuads(_ dark: [Bool], _ w: Int, _ h: Int) -> [[Point2]] {
        var labels = [Int](repeating: 0, count: w * h)
        var stack = [Int](repeating: 0, count: w * h)
        var quads: [[Point2]] = []
        let minPerimeter = config.minMarkerPerimeterFraction * 2 * Double(w + h)
        var label = 0
        for start in dark.indices {
            if !dark[start] || labels[start] != 0 { continue }
            label += 1
            var top = 0
            stack[top] = start; top += 1
            labels[start] = label
            var pts: [Int] = []
            var minX = w, maxX = 0, minY = h, maxY = 0
            while top > 0 {
                top -= 1
                let i = stack[top]
                pts.append(i)
                let x = i % w, y = i / w
                minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
                if x > 0 && dark[i - 1] && labels[i - 1] == 0 { labels[i - 1] = label; stack[top] = i - 1; top += 1 }
                if x < w - 1 && dark[i + 1] && labels[i + 1] == 0 { labels[i + 1] = label; stack[top] = i + 1; top += 1 }
                if y > 0 && dark[i - w] && labels[i - w] == 0 { labels[i - w] = label; stack[top] = i - w; top += 1 }
                if y < h - 1 && dark[i + w] && labels[i + w] == 0 { labels[i + w] = label; stack[top] = i + w; top += 1 }
            }
            let bw = maxX - minX + 1, bh = maxY - minY + 1
            if Double(2 * (bw + bh)) < minPerimeter { continue }
            if minX == 0 || minY == 0 || maxX == w - 1 || maxY == h - 1 { continue } // touches border
            if max(bw, bh) > 4 * min(bw, bh) { continue }
            guard let quad = quadFromHull(convexHull(boundaryPoints(pts, w))) else { continue }
            if !isPlausibleQuad(quad, minPerimeter) { continue }
            quads.append(quad)
        }
        return quads
    }

    /// Pixel corners of each row's extreme positions: enough for the convex hull.
    private func boundaryPoints(_ pixels: [Int], _ w: Int) -> [Point2] {
        var minX: [Int: Int] = [:], maxX: [Int: Int] = [:]
        for i in pixels {
            let x = i % w, y = i / w
            minX[y] = min(minX[y] ?? x, x)
            maxX[y] = max(maxX[y] ?? x, x)
        }
        var out: [Point2] = []
        out.reserveCapacity(minX.count * 4)
        for (y, x0) in minX {
            let x1 = maxX[y]!
            // Pixel (x, y) covers [x, x+1) x [y, y+1).
            out.append(Point2(Double(x0), Double(y))); out.append(Point2(Double(x0), Double(y) + 1))
            out.append(Point2(Double(x1) + 1, Double(y))); out.append(Point2(Double(x1) + 1, Double(y) + 1))
        }
        return out
    }

    private func convexHull(_ points: [Point2]) -> [Point2] {
        let sorted = points.sorted { $0.x != $1.x ? $0.x < $1.x : $0.y < $1.y }
        var p: [Point2] = []
        for pt in sorted where p.last != pt { p.append(pt) } // distinct (equal points are adjacent once sorted)
        if p.count < 3 { return p }
        func cross(_ o: Point2, _ a: Point2, _ b: Point2) -> Double { (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x) }
        var lower: [Point2] = []
        for pt in p {
            while lower.count >= 2 && cross(lower[lower.count - 2], lower[lower.count - 1], pt) <= 0 { lower.removeLast() }
            lower.append(pt)
        }
        var upper: [Point2] = []
        for pt in p.reversed() {
            while upper.count >= 2 && cross(upper[upper.count - 2], upper[upper.count - 1], pt) <= 0 { upper.removeLast() }
            upper.append(pt)
        }
        return Array(lower.dropLast()) + Array(upper.dropLast())
    }

    /// Largest quadrilateral approximating a convex hull: farthest pair as one diagonal, then the farthest points on each side.
    private func quadFromHull(_ hull: [Point2]) -> [Point2]? {
        if hull.count < 4 { return nil }
        var a = 0, c = 0
        var best = -1.0
        for i in hull.indices {
            for j in (i + 1)..<hull.count {
                let d = hull[i].distance(to: hull[j])
                if d > best { best = d; a = i; c = j }
            }
        }
        let pa = hull[a], pc = hull[c]
        func signedDist(_ p: Point2) -> Double { ((pc.x - pa.x) * (p.y - pa.y) - (pc.y - pa.y) * (p.x - pa.x)) / best }
        var b = -1, d = -1
        var maxPos = 0.0, maxNeg = 0.0
        for i in hull.indices {
            let s = signedDist(hull[i])
            if s > maxPos { maxPos = s; b = i }
            if s < maxNeg { maxNeg = s; d = i }
        }
        if b < 0 || d < 0 { return nil }
        // Order the corners around the polygon (clockwise in image coordinates, y down).
        let q = [pa, hull[b], pc, hull[d]]
        return area(q) < 0 ? q.reversed() : q
    }

    private func area(_ q: [Point2]) -> Double {
        var sum = 0.0
        for i in q.indices {
            let p = q[i], n = q[(i + 1) % q.count]
            sum += p.x * n.y - n.x * p.y
        }
        return 0.5 * sum
    }

    private func side(_ q: [Point2]) -> Double { (0..<4).reduce(0.0) { $0 + q[$1].distance(to: q[($1 + 1) % 4]) } / 4 }

    private func isPlausibleQuad(_ q: [Point2], _ minPerimeter: Double) -> Bool {
        let sides = (0..<4).map { q[$0].distance(to: q[($0 + 1) % 4]) }
        if sides.reduce(0, +) < minPerimeter { return false }
        if sides.max()! > config.maxSideRatio * sides.min()! { return false }
        // Convex: all cross products with the same sign.
        let crosses: [Double] = (0..<4).map { i in
            let a = q[i], b = q[(i + 1) % 4], c = q[(i + 2) % 4]
            return (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
        }
        return crosses.allSatisfy { $0 > 0 } || crosses.allSatisfy { $0 < 0 }
    }

    // MARK: Decoding

    /// Samples the 6x6 grid with each of the 4 cyclic orderings of the quad (= the 4 marker rotations) and looks the
    /// inner 4x4 bits up in the dictionary.
    private func decode(_ g: [Float], _ w: Int, _ h: Int, _ quad: [Point2]) -> ArucoMarker? {
        let n = Self.grid
        for rot in 0..<4 {
            let q = (0..<4).map { quad[($0 + rot) % 4] }
            guard let bits = sampleGrid(g, w, h, q) else { return nil }
            var whiteBorder = 0
            for r in 0..<n { for c in 0..<n where (r == 0 || c == 0 || r == n - 1 || c == n - 1) && bits[r * n + c] { whiteBorder += 1 } }
            if whiteBorder > config.maxBorderErrors { return nil }
            var inner = 0
            for r in 1...4 { for c in 1...4 { inner = (inner << 1) | (bits[r * n + c] ? 1 : 0) } }
            if let idx = Dict4x4.codes.firstIndex(where: { ($0 ^ inner).nonzeroBitCount <= config.maxCorrectionBits }) {
                return ArucoMarker(id: idx, corners: q)
            }
        }
        return nil
    }

    /// true = white cell. nil when the quad leaves the image or has no contrast.
    private func sampleGrid(_ g: [Float], _ w: Int, _ h: Int, _ quad: [Point2]) -> [Bool]? {
        guard let hm = Homography.fromUnitSquare(quad) else { return nil }
        let n = Self.grid
        var values = [Double](repeating: 0, count: n * n)
        let sub = config.cellSamples
        for r in 0..<n {
            for c in 0..<n {
                var sum = 0.0
                // Sample the central half of each cell, away from the cell borders.
                for j in 0..<sub {
                    for i in 0..<sub {
                        let p = hm.map((Double(c) + 0.25 + 0.5 * (Double(i) + 0.5) / Double(sub)) / Double(n),
                                       (Double(r) + 0.25 + 0.5 * (Double(j) + 0.5) / Double(sub)) / Double(n))
                        let x = Int(p.x), y = Int(p.y)
                        if p.x < 0 || p.y < 0 || x >= w || y >= h { return nil }
                        sum += Double(g[y * w + x])
                    }
                }
                values[r * n + c] = sum / Double(sub * sub)
            }
        }
        guard let thr = otsu(values) else { return nil }
        return values.map { $0 > thr }
    }

    private func otsu(_ values: [Double]) -> Double? {
        let sorted = values.sorted()
        if sorted.last! - sorted.first! < config.minContrast { return nil }
        var bestT = 0.0, bestVar = -1.0
        for k in 1..<sorted.count {
            let lo = sorted[0..<k], hi = sorted[k...]
            let m0 = lo.reduce(0, +) / Double(lo.count), m1 = hi.reduce(0, +) / Double(hi.count)
            let v = Double(lo.count) * Double(hi.count) * (m0 - m1) * (m0 - m1)
            if v > bestVar { bestVar = v; bestT = (sorted[k - 1] + sorted[k]) / 2 }
        }
        return bestT
    }

    // MARK: Sub-pixel corners

    /// Fits a line to the gradient maximum along each side, then intersects adjacent lines.
    private func refineCorners(_ g: [Float], _ w: Int, _ h: Int, _ q: [Point2]) -> [Point2] {
        var lines: [Line] = []
        for i in 0..<4 {
            guard let l = fitEdge(g, w, h, q[i], q[(i + 1) % 4]) else { return q }
            lines.append(l)
        }
        var out: [Point2] = []
        for i in 0..<4 {
            guard let p = intersect(lines[(i + 3) % 4], lines[i]) else { return q }
            out.append(p)
        }
        // Reject a refinement that moved a corner too far (bad fit).
        let tol = config.maxCornerRefinementPx
        return (0..<4).allSatisfy { out[$0].distance(to: q[$0]) <= tol } ? out : q
    }

    private struct Line { var p: Point2; var d: Point2 }

    private func fitEdge(_ g: [Float], _ w: Int, _ h: Int, _ a: Point2, _ b: Point2) -> Line? {
        let len = a.distance(to: b)
        let dir = (b - a) / len
        let normal = Point2(-dir.y, dir.x)
        var samples: [Point2] = []
        let n = config.edgeSamples
        let search = config.edgeSearchPx
        let step = Self.edgeStep
        for k in 0..<n {
            let t = 0.15 + 0.7 * Double(k) / Double(n - 1)
            let base = a + (b - a) * t
            let steps = Int(2 * search / step)
            var grads = [Double](repeating: 0, count: steps + 1)
            for s in 0...steps {
                let off = -search + Double(s) * step
                let p1 = base + normal * (off - 0.5), p2 = base + normal * (off + 0.5)
                grads[s] = abs(bilinear(g, w, h, p2.x, p2.y) - bilinear(g, w, h, p1.x, p1.y))
            }
            var bi = 0
            var bestG = -1.0
            for s in grads.indices where grads[s] > bestG { bestG = grads[s]; bi = s }
            if bi == 0 || bi == steps { continue }
            // Parabolic peak interpolation.
            let gm = grads[bi - 1], g0 = grads[bi], gp = grads[bi + 1]
            let denom = gm - 2 * g0 + gp
            let delta = abs(denom) > 1e-12 ? 0.5 * (gm - gp) / denom : 0.0
            let bestS = -search + (Double(bi) + delta) * step
            samples.append(base + normal * bestS)
        }
        if samples.count < max(3, n / 2) { return nil }
        // Total least squares line.
        let cx = samples.reduce(0.0) { $0 + $1.x } / Double(samples.count)
        let cy = samples.reduce(0.0) { $0 + $1.y } / Double(samples.count)
        var sxx = 0.0, sxy = 0.0, syy = 0.0
        for p in samples { let dx = p.x - cx, dy = p.y - cy; sxx += dx * dx; sxy += dx * dy; syy += dy * dy }
        let theta = 0.5 * atan2(2 * sxy, sxx - syy)
        return Line(p: Point2(cx, cy), d: Point2(cos(theta), sin(theta)))
    }

    private func intersect(_ l1: Line, _ l2: Line) -> Point2? {
        let den = l1.d.x * l2.d.y - l1.d.y * l2.d.x
        if abs(den) < 1e-9 { return nil }
        let t = ((l2.p.x - l1.p.x) * l2.d.y - (l2.p.y - l1.p.y) * l2.d.x) / den
        return l1.p + l1.d * t
    }

    /// Bilinear sample with pixel centres at i + 0.5 (same convention as FloatMask).
    private func bilinear(_ g: [Float], _ w: Int, _ h: Int, _ x: Double, _ y: Double) -> Double {
        let gx = min(max(x - 0.5, 0.0), Double(w) - 1.0), gy = min(max(y - 0.5, 0.0), Double(h) - 1.0)
        let x0 = min(Int(gx), w - 2), y0 = min(Int(gy), h - 2)
        let tx = gx - Double(x0), ty = gy - Double(y0)
        let i = y0 * w + x0
        return (Double(g[i]) * (1 - tx) + Double(g[i + 1]) * tx) * (1 - ty)
            + (Double(g[i + w]) * (1 - tx) + Double(g[i + w + 1]) * tx) * ty
    }
}

/// Projective map from the unit square (u, v in [0, 1]) to a quadrilateral.
struct Homography {
    private let h: [Double]

    func map(_ u: Double, _ v: Double) -> Point2 {
        let w = h[6] * u + h[7] * v + 1.0
        return Point2((h[0] * u + h[1] * v + h[2]) / w, (h[3] * u + h[4] * v + h[5]) / w)
    }

    /// Corners q[0..3] are the images of (0,0), (1,0), (1,1), (0,1). Heckbert's closed form.
    static func fromUnitSquare(_ q: [Point2]) -> Homography? {
        let p0 = q[0], p1 = q[1], p2 = q[2], p3 = q[3]
        let sx = p0.x - p1.x + p2.x - p3.x
        let sy = p0.y - p1.y + p2.y - p3.y
        let dx1 = p1.x - p2.x, dx2 = p3.x - p2.x
        let dy1 = p1.y - p2.y, dy2 = p3.y - p2.y
        let den = dx1 * dy2 - dx2 * dy1
        if abs(den) < 1e-12 { return nil }
        let g = (sx * dy2 - dx2 * sy) / den
        let hh = (dx1 * sy - sx * dy1) / den
        return Homography(h: [p1.x - p0.x + g * p1.x, p3.x - p0.x + hh * p3.x, p0.x,
                              p1.y - p0.y + g * p1.y, p3.y - p0.y + hh * p3.y, p0.y,
                              g, hh])
    }
}

/// DICT_4X4_50 inner 4x4 bits (1 = white, row-major, MSB first).
enum Dict4x4 {
    static let codes: [Int] = [
        0xB532, 0x0F9A, 0x332D, 0x9946, 0x549E, 0x79CD, 0x9E2E, 0xC4F2, 0xFEDA, 0xCF56,
        0xF991, 0x11A7, 0x0EB7, 0x2A0F, 0x24B1, 0x263E, 0x4665, 0x6600, 0x6C5E, 0x76AF,
        0x868B, 0xB02B, 0xCCD5, 0xDD82, 0xFE47, 0x9471, 0xACE4, 0xA554, 0x2123, 0x346F,
        0x4415, 0x57B2, 0x9ECF, 0xF0CB, 0x08AE, 0x0929, 0x1875, 0x04FF, 0x0DF6, 0x1C5A,
        0x1718, 0x2A28, 0x328C, 0x38B2, 0x24E8, 0x2EEB, 0x2D3F, 0x4B64, 0x502E, 0x5013,
    ]
}

/// Scale of the card mode from a detected marker.
public enum CardScale {
    public static func mmPerPx(marker: ArucoMarker, markerSideMm: Double) -> Double {
        markerSideMm / ((0..<4).reduce(0.0) { $0 + marker.corners[$1].distance(to: marker.corners[($1 + 1) % 4]) } / 4)
    }
}
