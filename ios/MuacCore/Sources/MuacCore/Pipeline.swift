import Foundation

/// KeyFrames to MeasurementResult. Steps: drop keyframes that failed quality or have too little depth,
/// px to mm, ellipse/circle fit, consistency check, correction alpha P + beta, uncertainty.
public struct MeasurementPipeline {
    private let config: MeasurementConfig
    private let scale: ScaleConverter
    private let fitter: EllipseFitter
    private let checker: QualityChecker
    private let calibration: Calibration
    private let uncertainty: UncertaintyEstimator

    public init(_ config: MeasurementConfig = .default) {
        self.config = config
        scale = ScaleConverter(config.geometry)
        fitter = EllipseFitter(fit: config.fit, capture: config.capture, uncertainty: config.uncertainty)
        checker = QualityChecker(config)
        calibration = Calibration(config.calibration)
        uncertainty = UncertaintyEstimator(config)
    }

    public func run(_ keyframes: [KeyFrame], mode: MeasurementMode) -> MeasurementResult {
        let qualityOk = keyframes.filter { $0.quality.allOk && $0.widthPx > 0 }
        let usable = qualityOk.filter { kf in
            switch kf.scale {
            case let .depth(z, focal, reliable, _): return checker.depthOk(reliablePixels: reliable) && z > 0 && focal > 0
            case let .card(mmPerPx, _): return mmPerPx > 0
            }
        }
        if usable.isEmpty && !qualityOk.isEmpty {
            return .rejected(.notEnoughDepth, detail: "\(qualityOk.count) frames without reliable depth")
        }
        let minimumViews = max(config.capture.reducedKeyframes, config.fit.minFramesForEllipse)
        if usable.count < minimumViews {
            return .rejected(.notEnoughKeyframes, detail: "\(usable.count) usable keyframes")
        }
        if usable.contains(where: { !$0.widthPx.isFinite || !$0.thetaRad.isFinite }) {
            return .rejected(.fitFailed, detail: "non-finite keyframe")
        }
        let widthsMm = usable.map { scale.widthMm(widthPx: $0.widthPx, scale: $0.scale) }
        if widthsMm.contains(where: { !$0.isFinite }) { return .rejected(.fitFailed, detail: "non-finite width") }
        let obs = zip(usable, widthsMm).map { WidthObservation(thetaRad: $0.thetaRad, widthMm: $1) }
        let fit = fitter.fit(obs)
        if fit.effectiveFrames < minimumViews {
            return .rejected(.notEnoughKeyframes, detail: "\(fit.effectiveFrames) supported views")
        }
        if !fit.perimeterMm.isFinite { return .rejected(.fitFailed, detail: "non-finite perimeter") }
        if !checker.fitConsistent(rmsResidualMm: fit.rmsResidualMm) {
            return .rejected(.inconsistentWidths, detail: String(format: "rms residual %.2f mm", fit.rmsResidualMm))
        }
        let depths: [Double] = usable.compactMap {
            if case let .depth(z, _, _, _) = $0.scale { return z } else { return nil }
        }
        let corrected = calibration.apply(fit.perimeterMm)
        let denseDepth = usable.contains {
            if case let .depth(_, _, _, dense) = $0.scale { return dense } else { return false }
        }
        let sigma = uncertainty.estimate(fit: fit, depthsMm: depths, mode: mode, alpha: calibration.alpha, denseDepth: denseDepth)
        return .success(MeasurementSuccess(
            rawPerimeterMm: fit.perimeterMm, correctedMuacMm: corrected, uncertaintyMm: sigma, model: fit.model,
            semiAxisAMm: fit.a, semiAxisBMm: fit.b, orientationRad: fit.phi, coverageDeg: fit.coverageDeg,
            fitResidualMm: fit.rmsResidualMm, keyframesUsed: usable.count, widthsMm: widthsMm, mode: mode,
            boundActive: fit.boundActive))
    }
}
