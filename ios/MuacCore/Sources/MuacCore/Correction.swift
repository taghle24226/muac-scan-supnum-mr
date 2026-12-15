import Foundation

/// Linear correction MUAC = alpha x P + beta learnt in research/notebooks/04_calibration.ipynb.
public struct Calibration {
    private let config: MeasurementConfig.Calibration
    public init(_ config: MeasurementConfig.Calibration) { self.config = config }
    public func apply(_ perimeterMm: Double) -> Double { config.alpha * perimeterMm + config.betaMm }
    public var alpha: Double { config.alpha }
}

/// Standard deviation of the corrected MUAC, combining in quadrature:
/// the fit term, the depth dispersion term (relative robust spread of Z across keyframes scaled to P
/// and divided by sqrt(n)), the angular coverage term (linear penalty below target), and penalties for
/// the circular fallback, card mode and smoothed depth. The total is multiplied by |alpha|.
public struct UncertaintyEstimator {
    private let config: MeasurementConfig
    public init(_ config: MeasurementConfig) { self.config = config }

    public func estimate(fit: EllipseFit, depthsMm: [Double], mode: MeasurementMode, alpha: Double,
                         denseDepth: Bool = false) -> Double {
        let u = config.uncertainty
        let fitTerm = fit.perimeterSigmaMm
        var depthTerm = 0.0
        if depthsMm.count >= 2 {
            let z = Stats.median(depthsMm)
            depthTerm = fit.perimeterMm * Stats.robustSigma(depthsMm) / z / Double(depthsMm.count).squareRoot()
        }
        let target = config.capture.targetCoverageDeg
        let coverageTerm = u.coveragePenaltyMm * max(0.0, (target - fit.coverageDeg) / target)
        let modelTerm = fit.model == .circle ? u.circularModelPenaltyMm : 0.0
        let cardTerm = mode == .card ? u.cardModePenaltyMm : 0.0
        let denseTerm = denseDepth ? u.denseDepthPenaltyMm : 0.0
        let total = (fitTerm * fitTerm + depthTerm * depthTerm + coverageTerm * coverageTerm +
                     modelTerm * modelTerm + cardTerm * cardTerm + denseTerm * denseTerm).squareRoot()
        return abs(alpha) * total
    }
}
