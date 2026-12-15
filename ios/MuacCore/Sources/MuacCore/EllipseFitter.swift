import Foundation

/// One observation: width (mm) measured under view angle theta (rad).
public struct WidthObservation: Equatable {
    public var thetaRad: Double
    public var widthMm: Double
    public init(thetaRad: Double, widthMm: Double) { self.thetaRad = thetaRad; self.widthMm = widthMm }
}

public struct EllipseFit: Equatable {
    public var model: PerimeterModel
    /// Semi-major axis (mm). For the circle model, a = b = r.
    public var a: Double
    public var b: Double
    /// Orientation phi (rad) in [0, pi).
    public var phi: Double
    public var perimeterMm: Double
    /// RMS of width residuals (mm).
    public var rmsResidualMm: Double
    /// Standard deviation of the perimeter propagated from the fit covariance (mm).
    public var perimeterSigmaMm: Double
    public var coverageDeg: Double
    public var iterations: Int
    /// True when a semi-axis sits on its configured bound (the fit is limited by the bounds, not by the data).
    public var boundActive: Bool = false
    /// Views that carry at least half weight (the ellipse) or all views (the circle).
    public var effectiveFrames: Int = 0
}

public enum Perimeter {
    /// Ramanujan's first approximation of the perimeter of an ellipse with semi-axes a, b.
    public static func ramanujan(_ a: Double, _ b: Double) -> Double {
        precondition(a >= 0 && b >= 0, "semi-axes must be non-negative")
        return Double.pi * (3 * (a + b) - ((3 * a + b) * (a + 3 * b)).squareRoot())
    }

    /// Circle of the given diameter.
    public static func circle(diameter: Double) -> Double { Double.pi * diameter }
}

/// Fits the elliptic cross-section (a, b, phi) to widths seen from several angles:
/// width(theta) = 2 sqrt(a^2 cos^2(theta-phi) + b^2 sin^2(theta-phi)), with min <= b <= a <= max.
/// Levenberg-Marquardt with box constraints applied by projection, several starting phi, Huber re-weighting.
/// Falls back to a circle (P = pi x median(w)) when coverage or frame count is insufficient.
public struct EllipseFitter {
    private let fitConfig: MeasurementConfig.Fit
    private let capture: MeasurementConfig.Capture
    private let uncertainty: MeasurementConfig.Uncertainty

    public init(fit: MeasurementConfig.Fit, capture: MeasurementConfig.Capture, uncertainty: MeasurementConfig.Uncertainty) {
        self.fitConfig = fit
        self.capture = capture
        self.uncertainty = uncertainty
    }

    public func fit(_ observations: [WidthObservation]) -> EllipseFit {
        precondition(!observations.isEmpty, "no observations")
        let coverageDeg = Angles.toDeg(Angles.coverage(observations.map { $0.thetaRad }))
        if observations.count < fitConfig.minFramesForEllipse || coverageDeg < capture.minCoverageDeg {
            return circle(observations, coverageDeg: coverageDeg)
        }
        let maxW = observations.max { $0.widthMm < $1.widthMm }!
        let minW = observations.min { $0.widthMm < $1.widthMm }!
        let a0 = clamp(maxW.widthMm / 2)
        let b0 = clamp(min(minW.widthMm / 2, a0))
        let starts = [maxW.thetaRad, minW.thetaRad + Double.pi / 2] + (0..<4).map { Double($0) * Double.pi / 4 }
        var best: Solution?
        for phi0 in starts {
            let s = levenbergMarquardt(observations, start: [a0, b0, phi0])
            if best == nil || s.sse < best!.sse { best = s }
        }
        var s = best!
        var weights = huberWeights(observations, s.params)
        var iterations = s.iterations
        for _ in 0..<8 {
            if weights.allSatisfy({ $0 == 1.0 }) { break }
            let previous = s.params
            s = levenbergMarquardt(observations, start: previous, weights: weights)
            iterations += s.iterations
            weights = huberWeights(observations, s.params)
            var stepSquared = 0.0
            for i in previous.indices {
                let d = s.params[i] - previous[i]
                stepSquared += d * d
            }
            if stepSquared < 1e-18 { break }
        }
        let a = s.params[0], b = s.params[1], phi = s.params[2]
        let weightedSse = sse(observations, s.params, weights)
        let rms = (weightedSse / weights.reduce(0, +)).squareRoot()
        let perimeter = Perimeter.ramanujan(a, b)
        let boundActive = [a, b].contains { axis in
            abs(axis - fitConfig.minSemiAxisMm) <= 1e-3 || abs(axis - fitConfig.maxSemiAxisMm) <= 1e-3
        }
        // A view with less than half weight cannot establish the endpoints of a sweep.
        let supportedAngles = observations.indices.filter { weights[$0] >= 0.5 }.map { observations[$0].thetaRad }
        let effectiveCoverage = Angles.toDeg(Angles.coverage(supportedAngles))
        let sigma = perimeterSigma(observations, s.params, sse: weightedSse, weights: weights) * coverageInflation(effectiveCoverage)
            + (boundActive ? uncertainty.circularModelPenaltyMm : 0)
        return EllipseFit(model: .ellipse, a: a, b: b, phi: normalizePhi(phi), perimeterMm: perimeter,
                          rmsResidualMm: rms, perimeterSigmaMm: sigma, coverageDeg: effectiveCoverage, iterations: iterations,
                          boundActive: boundActive, effectiveFrames: supportedAngles.count)
    }

    private func coverageInflation(_ coverage: Double) -> Double {
        max(1.0, capture.targetCoverageDeg / max(max(capture.minCoverageDeg, coverage), 1e-9))
    }

    private func circle(_ observations: [WidthObservation], coverageDeg: Double) -> EllipseFit {
        let widths = observations.map { $0.widthMm }
        let d = Stats.median(widths)
        let rms = (widths.reduce(0) { $0 + ($1 - d) * ($1 - d) } / Double(widths.count)).squareRoot()
        // Median of n samples has sigma ~ 1.2533 sigma / sqrt(n); floor sigma with the configured noise floor.
        let wSigma = max(Stats.stdDev(widths), uncertainty.minWidthNoiseMm)
        let pSigma = Double.pi * 1.2533 * wSigma / Double(widths.count).squareRoot()
        return EllipseFit(model: .circle, a: d / 2, b: d / 2, phi: 0, perimeterMm: Perimeter.circle(diameter: d),
                          rmsResidualMm: rms, perimeterSigmaMm: pSigma * coverageInflation(coverageDeg), coverageDeg: coverageDeg,
                          iterations: 0, effectiveFrames: widths.count)
    }

    private struct Solution {
        var params: [Double]
        var sse: Double
        var iterations: Int
    }

    private func model(_ theta: Double, _ p: [Double]) -> Double {
        let c = cos(theta - p[2])
        let s = sin(theta - p[2])
        return 2 * (p[0] * p[0] * c * c + p[1] * p[1] * s * s).squareRoot()
    }

    private func huberWeights(_ obs: [WidthObservation], _ p: [Double]) -> [Double] {
        let errors = obs.map { abs($0.widthMm - model($0.thetaRad, p)) }
        let delta = 1.345 * max(1.4826 * Stats.median(errors), uncertainty.minWidthNoiseMm)
        return errors.map { $0 <= delta ? 1.0 : delta / $0 }
    }

    private func sse(_ obs: [WidthObservation], _ p: [Double], _ weights: [Double]) -> Double {
        var total = 0.0
        for i in obs.indices {
            let r = model(obs[i].thetaRad, p) - obs[i].widthMm
            total += weights[i] * r * r
        }
        return total
    }

    /// Row of the Jacobian d width / d(a, b, phi).
    private func jacobianRow(_ theta: Double, _ p: [Double]) -> [Double] {
        let a = p[0], b = p[1], phi = p[2]
        let c = cos(theta - phi)
        let s = sin(theta - phi)
        let q = max((a * a * c * c + b * b * s * s).squareRoot(), 1e-12)
        return [2 * a * c * c / q, 2 * b * s * s / q, 2 * c * s * (a * a - b * b) / q]
    }

    private func levenbergMarquardt(_ obs: [WidthObservation], start: [Double], weights: [Double]? = nil) -> Solution {
        let weights = weights ?? [Double](repeating: 1.0, count: obs.count)
        var p = project(start)
        var cost = sse(obs, p, weights)
        var lambda = fitConfig.initialLambda
        var iter = 0
        while iter < fitConfig.maxIterations {
            iter += 1
            var jtj = [[Double]](repeating: [0, 0, 0], count: 3)
            var jtr = [0.0, 0.0, 0.0]
            for (i, o) in obs.enumerated() {
                let j = jacobianRow(o.thetaRad, p)
                let r = o.widthMm - model(o.thetaRad, p)
                for k in 0..<3 {
                    jtr[k] += weights[i] * j[k] * r
                    for l in 0..<3 { jtj[k][l] += weights[i] * j[k] * j[l] }
                }
            }
            var improved = false
            while lambda < 1e12 {
                var m = jtj
                for k in 0..<3 { m[k][k] = jtj[k][k] + lambda * (jtj[k][k] + 1e-9) }
                guard let delta = Linear.solve3(m, jtr) else { lambda *= 10; continue }
                let cand = project([p[0] + delta[0], p[1] + delta[1], p[2] + delta[2]])
                let c = sse(obs, cand, weights)
                if c < cost {
                    let rel = (cost - c) / max(cost, 1e-300)
                    p = cand
                    cost = c
                    lambda = max(lambda / 10, 1e-12)
                    improved = true
                    if rel < fitConfig.convergenceTolerance { return Solution(params: p, sse: cost, iterations: iter) }
                    break
                }
                lambda *= 10
            }
            if !improved { break }
        }
        return Solution(params: p, sse: cost, iterations: iter)
    }

    /// Enforces min <= b <= a <= max; swapping a and b is the same ellipse rotated by 90 degrees.
    private func project(_ p: [Double]) -> [Double] {
        var a = abs(p[0])
        var b = abs(p[1])
        var phi = p[2]
        if b > a {
            swap(&a, &b)
            phi += Double.pi / 2
        }
        return [clamp(a), clamp(b), phi]
    }

    private func clamp(_ v: Double) -> Double { min(max(v, fitConfig.minSemiAxisMm), fitConfig.maxSemiAxisMm) }

    private func normalizePhi(_ phi: Double) -> Double {
        var x = phi.truncatingRemainder(dividingBy: Double.pi)
        if x < 0 { x += Double.pi }
        return x
    }

    /// sigma_P from the weighted covariance sigma^2 (J^T W J)^-1 and the gradient of Ramanujan's formula.
    private func perimeterSigma(_ obs: [WidthObservation], _ p: [Double], sse: Double, weights: [Double]) -> Double {
        let n = obs.count
        let dof = max(n - 3, 1)
        let s2 = max(sse / Double(dof), uncertainty.minWidthNoiseMm * uncertainty.minWidthNoiseMm)
        var jtj = [[Double]](repeating: [0, 0, 0], count: 3)
        for (i, o) in obs.enumerated() {
            let j = jacobianRow(o.thetaRad, p)
            for k in 0..<3 { for l in 0..<3 { jtj[k][l] += weights[i] * j[k] * j[l] } }
        }
        let h = 1e-6
        let g = [
            (Perimeter.ramanujan(p[0] + h, p[1]) - Perimeter.ramanujan(p[0] - h, p[1])) / (2 * h),
            (Perimeter.ramanujan(p[0], p[1] + h) - Perimeter.ramanujan(p[0], p[1] - h)) / (2 * h),
            0.0,
        ]
        guard let x = Linear.solve3(jtj, g) else {
            // Singular (e.g. phi unidentifiable): fall back to the circle-like bound.
            return Double.pi * s2.squareRoot() * 1.2533 / Double(n).squareRoot() * 2
        }
        let variance = s2 * (g[0] * x[0] + g[1] * x[1] + g[2] * x[2])
        return max(variance, 0).squareRoot()
    }
}

enum Linear {
    /// Solves a 3x3 system by Gaussian elimination with partial pivoting; nil if singular.
    static func solve3(_ m: [[Double]], _ rhs: [Double]) -> [Double]? {
        var a = (0..<3).map { [m[$0][0], m[$0][1], m[$0][2], rhs[$0]] }
        let tolerance = 1e-12 * (0..<3).map { abs(m[$0][$0]) }.max()!
        for col in 0..<3 {
            var piv = col
            for r in (col + 1)..<3 where abs(a[r][col]) > abs(a[piv][col]) { piv = r }
            if abs(a[piv][col]) <= tolerance { return nil }
            a.swapAt(col, piv)
            for r in 0..<3 where r != col {
                let f = a[r][col] / a[col][col]
                for c in col..<4 { a[r][c] -= f * a[col][c] }
            }
        }
        return (0..<3).map { a[$0][3] / a[$0][$0] }
    }
}
