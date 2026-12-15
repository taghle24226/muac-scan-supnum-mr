import Foundation

public enum Stats {
    public static func median(_ values: [Double]) -> Double {
        precondition(!values.isEmpty, "median of empty list")
        let s = values.sorted()
        let m = s.count / 2
        return s.count % 2 == 1 ? s[m] : (s[m - 1] + s[m]) / 2.0
    }

    public static func mean(_ values: [Double]) -> Double {
        precondition(!values.isEmpty, "mean of empty list")
        return values.reduce(0, +) / Double(values.count)
    }

    /// Sample standard deviation (n - 1). Returns 0 for fewer than 2 values.
    public static func stdDev(_ values: [Double]) -> Double {
        if values.count < 2 { return 0 }
        let m = mean(values)
        return (values.reduce(0) { $0 + ($1 - m) * ($1 - m) } / Double(values.count - 1)).squareRoot()
    }

    /// Median absolute deviation scaled to be consistent with sigma for normal data.
    public static func robustSigma(_ values: [Double]) -> Double {
        if values.count < 2 { return 0 }
        let m = median(values)
        return 1.4826 * median(values.map { abs($0 - m) })
    }
}

public enum Angles {
    public static let twoPi = 2 * Double.pi

    public static func toRad(_ deg: Double) -> Double { deg * Double.pi / 180.0 }
    public static func toDeg(_ rad: Double) -> Double { rad * 180.0 / Double.pi }

    /// Wrap to (-pi, pi].
    public static func wrap(_ rad: Double) -> Double {
        var a = rad.truncatingRemainder(dividingBy: twoPi)
        if a <= -Double.pi { a += twoPi }
        if a > Double.pi { a -= twoPi }
        return a
    }

    public static func circularMean(_ angles: [Double]) -> Double {
        atan2(angles.reduce(0) { $0 + sin($1) }, angles.reduce(0) { $0 + cos($1) })
    }

    /// Angular span covered by a set of directions (radians), assuming they lie within a half-turn
    /// of their circular mean (always the case for a hand-held arc of at most 180 degrees).
    public static func coverage(_ angles: [Double]) -> Double {
        if angles.count < 2 { return 0 }
        let c = circularMean(angles)
        let rel = angles.map { wrap($0 - c) }
        return rel.max()! - rel.min()!
    }
}
