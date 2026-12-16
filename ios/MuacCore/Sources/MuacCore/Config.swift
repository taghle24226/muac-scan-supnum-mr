import Foundation

/// Single source of truth for every numeric threshold used by MUAC-Scan on iOS.
/// Mirrors android/core/.../config/MeasurementConfig.kt value for value: when one changes, change both
/// (a check script compares them, see ios/docs/DECISIONS_IOS.md). No other file may hard-code a threshold.
public struct MeasurementConfig: Equatable {
    public var landmarks = Landmarks()
    public var segmentation = Segmentation()
    public var geometry = Geometry()
    public var depth = Depth()
    public var quality = Quality()
    public var capture = Capture()
    public var fit = Fit()
    public var calibration = Calibration()
    public var uncertainty = Uncertainty()
    public var classification = Classification()
    public var card = Card()
    public var guidance = Guidance()
    public var standalone = Standalone()
    public var objectTest = ObjectTest()

    public init() {}

    /// Landmark acceptance. 0.5 minimum visibility: children seen close up get lower scores.
    public struct Landmarks: Equatable {
        public init() {}
        public var minVisibility = 0.5
        public var minArmLengthFractionOfHeight = 0.15
        public var midArmFraction = 0.5
        public var positivePromptFractions = [0.3, 0.5, 0.7]
        public var negativePromptWidthFactor = 1.5
        public var boxMarginFraction = 0.35
        public var initialWidthFractionOfArmLength = 0.4
    }

    public struct Segmentation: Equatable {
        public init() {}
        public var samInputSize = 1024
        public var morphKernelPx = 5
        public var maskLogitThreshold = 0.0
        public var onnxThreads = 4
    }

    public struct Geometry: Equatable {
        public init() {}
        public var scanLineCount = 5
        public var scanHalfSpreadMm = 10.0
        public var minValidScanLines = 3
        public var edgeThreshold = 0.5
        public var marchStepPx = 0.25
        public var edgeTolerancePx = 1e-3
        public var axisDepthIterations = 3
    }

    public struct Depth: Equatable {
        public init() {}
        public var minConfidence = 200
        public var minReliablePixels = 30
        public var sampleHalfSpreadMm = 20.0
        public var minValidDepthMm = 100
        public var maxValidDepthMm = 3000
        public var centerWindowHalfPx = 40.0
        public var coreWidthFraction = 0.4
    }

    public struct Quality: Equatable {
        public init() {}
        public var minBlurVariance = 100.0
        public var minBrightness = 60.0
        public var maxBrightness = 220.0
        public var minDistanceMm = 500.0
        public var maxDistanceMm = 700.0
        public var maxObliquityDeg = 30.0
        public var maxSleeveFraction = 0.20
        public var sleeveBandHalfHeightMm = 20.0
        public var maxFitResidualMm = 3.0
        public var qualityRegionHalfWidthMm = 25.0
        /// selfie_multiclass_256x256 category ids: 2 = body skin, 4 = clothes.
        public var skinClassId = 2
        public var clothesClassId = 4
    }

    public struct Capture: Equatable {
        public init() {}
        public var greenHoldMs: Int64 = 500
        public var greenGraceFrames = 1
        public var maxCaptureMs: Int64 = 3000
        public var minKeyframes = 8
        public var maxKeyframes = 12
        public var minKeyframeSpacingDeg = 5.0
        public var targetCoverageDeg = 60.0
        public var minCoverageDeg = 30.0
        public var searchTimeoutMs: Int64 = 60_000
        public var reducedKeyframes = 6
        public var processingBudgetMs: Int64 = 3000
        public var depthWindowFractionOfArmLength = 0.1
        public var minCpuImageWidthPx = 1280
    }

    public struct Fit: Equatable {
        public init() {}
        public var minSemiAxisMm = 11.0
        public var maxSemiAxisMm = 60.0
        public var minFramesForEllipse = 3
        public var maxIterations = 200
        public var initialLambda = 1e-3
        public var convergenceTolerance = 1e-10
    }

    /// Linear correction MUAC = alpha x P + beta. Defaults: identity.
    public struct Calibration: Equatable {
        public init() {}
        public var alpha = 1.0
        public var betaMm = 0.0
    }

    public struct Uncertainty: Equatable {
        public init() {}
        public var maxUncertaintyMm = 5.0
        public var minWidthNoiseMm = 0.5
        public var circularModelPenaltyMm = 4.0
        public var coveragePenaltyMm = 3.0
        public var cardModePenaltyMm = 1.5
        public var denseDepthPenaltyMm = 1.5
        /// EXPERIMENTAL standalone ArUco: uncertainty floor (worst simulated Monte Carlo RMSE at 40°). Not physical.
        public var standaloneFloorMm = 3.0
    }

    /// WHO MUAC thresholds for children 6-59 months.
    public struct Classification: Equatable {
        public init() {}
        public var samThresholdMm = 115.0
        public var mamThresholdMm = 125.0
        public var borderlineBandMm = 3.0
        public var minAgeMonths = 6
        public var maxAgeMonths = 59
    }

    public struct Card: Equatable {
        public init() {}
        public var markerSideMm = 50.0
        public var dictionary = "DICT_4X4_50"
        public var markerId = 0
        public var thresholdWindowFractions = [0.05, 0.15]
        public var thresholdOffset = 7.0
        public var minMarkerPerimeterFraction = 0.03
        public var maxSideRatio = 3.0
        public var cellSamples = 4
        public var minContrast = 30.0
        public var maxBorderErrors = 0
        public var maxCorrectionBits = 0
        public var edgeSamples = 12
        public var edgeSearchPx = 3.0
        public var maxCornerRefinementPx = 3.0
    }

    /// EXPERIMENTAL standalone ArUco capture (no ARKit): live acceptance of the views. From simulations only
    /// (ARUCO_STANDALONE_REPORT.md), to confirm with series B of the physical campaign.
    public struct Standalone: Equatable {
        public init() {}
        public var targetViews = 10
        public var maxViews = 20
        public var targetCoverageDeg = 40.0
        public var minViewSeparationDeg = 4.0
        public var maxLiveAxisResidualMm = 10.0
        public var maxConsecutiveMotionRejections = 5
        public var borderMarginFraction = 0.03
        public var closerMarginFactor = 1.15
        public var maxFocalChangeFraction = 0.005
        public var maxPrincipalPointShiftPx = 2.0
        public var timeoutMs: Int64 = 90_000
        public var maxAnalysisWidthPx = 1920
        public var maxSkewPx = 0.5
        public var maxDistortionConversionErrorPx = 0.3
    }

    public struct Guidance: Equatable {
        public init() {}
        public var minAudioIntervalMs: Int64 = 2000
        public var repeatSameMessageMs: Int64 = 6000
        public var minLivePoseFps = 10.0
        public var hapticPulseMs: Int64 = 60
        public var liveDownsample = 2
        public var sleeveEveryNFrames = 3
        public var cardDownsample = 2
        public var assumedUpperArmMm = 200.0
        public var guideUpperArmMm = 150.0
        public var guideCenterToleranceFraction = 0.25
        public var guideMaxTiltDeg = 25.0
        public var minPoseDetectionConfidence = 0.3
        public var minPosePresenceConfidence = 0.3
        public var minPoseTrackingConfidence = 0.3
    }

    public struct ObjectTest: Equatable {
        public init() {}
        public var depthAcrossFraction = 0.25
        public var depthAlongFraction = 1.0
        public var goNoGoMaxMeanErrorMm = 10.0
    }

    public static let `default` = MeasurementConfig()
}
