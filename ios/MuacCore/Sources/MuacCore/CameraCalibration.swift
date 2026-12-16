import Foundation

/// Factory camera calibration published by the phone → `StandaloneAruco.Calibration` of the analysed stream.
/// Mirrors Kotlin `CameraCalibration`; `fromLensTable` is iOS-only (Apple publishes the distortion as a radial table).
public enum CameraCalibration {
    /// (fx, fy, cx, cy) of a stream that is the centred crop of the reference array to its aspect ratio, then scaled.
    public static func toStream(fx: Double, fy: Double, cx: Double, cy: Double, refW: Int, refH: Int, streamW: Int, streamH: Int) -> [Double] {
        precondition(refW > 0 && refH > 0 && streamW > 0 && streamH > 0, "empty image")
        let refAspect = Double(refW) / Double(refH), streamAspect = Double(streamW) / Double(streamH)
        var cropW = Double(refW), cropH = Double(refH)
        if streamAspect > refAspect { cropH = Double(refW) / streamAspect } else { cropW = Double(refH) * streamAspect }
        let offX = (Double(refW) - cropW) / 2, offY = (Double(refH) - cropH) / 2
        let s = Double(streamW) / cropW
        return [fx * s, fy * s, (cx - offX) * s, (cy - offY) * s]
    }

    public struct Read {
        public var status: CalibrationStatus
        public var calibration: StandaloneAruco.Calibration?
    }

    public static func fromPhone(intrinsics: [Double]?, distortion: [Double]?, correctionApplied: Bool,
                                 refW: Int, refH: Int, streamW: Int, streamH: Int, cfg: MeasurementConfig.Standalone) -> Read {
        guard let i = intrinsics, i.count >= 4, i.prefix(4).allSatisfy({ $0.isFinite }), i[0] > 0, i[1] > 0 else {
            return Read(status: .noIntrinsics, calibration: nil)
        }
        guard let d = distortion, d.count == 5, d.allSatisfy({ $0.isFinite }) else { return Read(status: .noDistortion, calibration: nil) }
        if correctionApplied { return Read(status: .distortionCorrectionForced, calibration: nil) }
        if i.count >= 5 && abs(i[4]) > cfg.maxSkewPx { return Read(status: .skewed, calibration: nil) }
        let k = toStream(fx: i[0], fy: i[1], cx: i[2], cy: i[3], refW: refW, refH: refH, streamW: streamW, streamH: streamH)
        return Read(status: .available, calibration: StandaloneAruco.Calibration(fx: k[0], fy: k[1], cx: k[2], cy: k[3], distortion: d, source: .factory))
    }

    public static func compatible(_ a: StandaloneAruco.Calibration, _ b: StandaloneAruco.Calibration, _ cfg: MeasurementConfig.Standalone) -> Bool {
        abs(a.fx - b.fx) <= cfg.maxFocalChangeFraction * a.fx && abs(a.fy - b.fy) <= cfg.maxFocalChangeFraction * a.fy
            && abs(a.cx - b.cx) <= cfg.maxPrincipalPointShiftPx && abs(a.cy - b.cy) <= cfg.maxPrincipalPointShiftPx
            && a.distortion == b.distortion
    }

    /// Result of converting Apple's radial lens table to Brown-Conrady (k1, k2, k3, p1, p2).
    public struct LensFit {
        public var coefficients: [Double]
        /// Largest distance (pixels) between the table and the fitted model over the image.
        public var maxErrorPx: Double
    }

    /// Apple `AVCameraCalibrationData.lensDistortionLookupTable` → Brown-Conrady about the principal point.
    ///
    /// Apple's model: distorted = centre + (ideal − centre) · (1 + table(r)), r = |ideal − centre| / rMax, rMax the
    /// distance from the distortion centre to the farthest image corner, table sampled at equal steps of r in [0, 1].
    /// Brown-Conrady is linear in (k1, k2, k3, p1, p2) for given ideal points, so a least-squares fit on a grid of ideal
    /// pixels gives the coefficients; `maxErrorPx` says how well the model reproduces the table (checked by the caller
    /// against `maxDistortionConversionErrorPx`: above it the standalone mode is not offered).
    public static func fromLensTable(_ table: [Double], distortionCentre: Point2, fx: Double, fy: Double, cx: Double, cy: Double,
                                     width: Int, height: Int, grid: Int = 25) -> LensFit? {
        guard table.count >= 2, fx > 0, fy > 0, width > 0, height > 0 else { return nil }
        let corners = [Point2(0, 0), Point2(Double(width), 0), Point2(0, Double(height)), Point2(Double(width), Double(height))]
        let rMax = corners.map { $0.distance(to: distortionCentre) }.max()!
        func magnification(_ r: Double) -> Double {
            let x = min(max(r / rMax, 0), 1) * Double(table.count - 1)
            let i = min(Int(x), table.count - 2)
            let f = x - Double(i)
            return table[i] * (1 - f) + table[i + 1] * f
        }
        var rows: [[Double]] = [], rhs: [Double] = []
        var samples: [(Double, Double, Double, Double)] = []  // ideal x, y (normalised), distorted x, y (normalised)
        for gy in 0..<grid {
            for gx in 0..<grid {
                let u = Double(width) * Double(gx) / Double(grid - 1), v = Double(height) * Double(gy) / Double(grid - 1)
                let dx = u - distortionCentre.x, dy = v - distortionCentre.y
                let m = 1 + magnification((dx * dx + dy * dy).squareRoot())
                let ud = distortionCentre.x + dx * m, vd = distortionCentre.y + dy * m
                let x = (u - cx) / fx, y = (v - cy) / fy
                let xd = (ud - cx) / fx, yd = (vd - cy) / fy
                let r2 = x * x + y * y
                rows.append([x * r2, x * r2 * r2, x * r2 * r2 * r2, 2 * x * y, r2 + 2 * x * x]); rhs.append(xd - x)
                rows.append([y * r2, y * r2 * r2, y * r2 * r2 * r2, r2 + 2 * y * y, 2 * x * y]); rhs.append(yd - y)
                samples.append((x, y, xd, yd))
            }
        }
        let c = StandaloneAruco.LinAlg.leastSquares(rows, rhs)  // argmin ||rows·c − rhs||
        var worst = 0.0
        for (x, y, xd, yd) in samples {
            let r2 = x * x + y * y
            let radial = 1 + c[0] * r2 + c[1] * r2 * r2 + c[2] * r2 * r2 * r2
            let mx = x * radial + 2 * c[3] * x * y + c[4] * (r2 + 2 * x * x)
            let my = y * radial + c[3] * (r2 + 2 * y * y) + 2 * c[4] * x * y
            worst = max(worst, hypot((mx - xd) * fx, (my - yd) * fy))
        }
        return LensFit(coefficients: c, maxErrorPx: worst)
    }
}
