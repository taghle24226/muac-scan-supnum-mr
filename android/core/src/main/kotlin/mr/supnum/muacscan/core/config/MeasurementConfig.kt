package mr.supnum.muacscan.core.config

/**
 * Single source of truth for every numeric threshold used by MUAC-Scan (spec §0 rule 5).
 *
 * No other file may hard-code a distance, blur, brightness, WHO cut-off or uncertainty threshold.
 * Values marked "initial" come from the spec and are expected to be tuned during phase 1.
 * Calibration coefficients (alpha, beta) are produced by research/notebooks/04_calibration.ipynb.
 */
data class MeasurementConfig(
    val landmarks: Landmarks = Landmarks(),
    val segmentation: Segmentation = Segmentation(),
    val geometry: Geometry = Geometry(),
    val depth: Depth = Depth(),
    val quality: Quality = Quality(),
    val capture: Capture = Capture(),
    val fit: Fit = Fit(),
    val calibration: Calibration = Calibration(),
    val uncertainty: Uncertainty = Uncertainty(),
    val classification: Classification = Classification(),
    val card: Card = Card(),
    val guidance: Guidance = Guidance(),
    val standalone: Standalone = Standalone(),
    val objectTest: ObjectTest = ObjectTest(),
    val sync: Sync = Sync(),
) {
    /** MediaPipe landmark acceptance (§5.1). */
    data class Landmarks(
        /**
         * Minimum MediaPipe visibility for shoulder and elbow. 0.5 (was 0.6): children seen close up
         * get lower scores; the arm is then delimited by MobileSAM, and later checks stay strict.
         */
        val minVisibility: Double = 0.5,
        /** Minimum |E - S| as a fraction of image height. */
        val minArmLengthFractionOfHeight: Double = 0.15,
        /** Position of the mid-arm point along S→E (0.5 = midpoint). */
        val midArmFraction: Double = 0.5,
        /** Positive prompt positions for MobileSAM along S→E (§5.2). */
        val positivePromptFractions: List<Double> = listOf(0.3, 0.5, 0.7),
        /** Negative prompts are placed at ± this many estimated widths along n (§5.2). */
        val negativePromptWidthFactor: Double = 1.5,
        /** Bounding box margin around S–E, as a fraction of |E - S|. */
        val boxMarginFraction: Double = 0.35,
        /** Arm width guess before any mask exists, as a fraction of |E - S| (places negative prompts). */
        val initialWidthFractionOfArmLength: Double = 0.4,
    )

    /** MobileSAM segmentation and mask clean-up (§5.2, T3.5). */
    data class Segmentation(
        /** Longest side of the MobileSAM encoder input. */
        val samInputSize: Int = 1024,
        /** Side (px) of the square kernel for morphological opening/closing of the mask. */
        val morphKernelPx: Int = 5,
        /** Mask logits above this value are foreground. */
        val maskLogitThreshold: Double = 0.0,
        /** ONNX Runtime intra-op threads on the phone. */
        val onnxThreads: Int = 4,
    )

    /** Width measurement along the arm normal (§5.3). */
    data class Geometry(
        /** Number of parallel scan lines around M. */
        val scanLineCount: Int = 5,
        /** Scan lines are spread over ± this distance (mm) along the arm axis. */
        val scanHalfSpreadMm: Double = 10.0,
        /** Minimum number of valid scan lines to accept a width. */
        val minValidScanLines: Int = 3,
        /** Mask probability considered as the edge. */
        val edgeThreshold: Double = 0.5,
        /** Marching step along the normal, in pixels. */
        val marchStepPx: Double = 0.25,
        /** Bisection tolerance for sub-pixel edge refinement, in pixels. */
        val edgeTolerancePx: Double = 1e-3,
        /** Iterations of the surface → axis depth correction (§5.4). */
        val axisDepthIterations: Int = 3,
    )

    /** ARCore raw depth sampling (§5.4). */
    data class Depth(
        /** Minimum raw depth confidence (0..255). */
        val minConfidence: Int = 200,
        /** Minimum number of confident depth pixels in the mask around M. */
        val minReliablePixels: Int = 30,
        /** Depth is sampled in a window of ± this distance (mm) along the axis around M. */
        val sampleHalfSpreadMm: Double = 20.0,
        /** Valid raw depth range in millimetres (ARCore reports 0 for missing). */
        val minValidDepthMm: Int = 100,
        val maxValidDepthMm: Int = 3000,
        /** T1.2: distance overlay uses a square window of ± this many image pixels around the centre. */
        val centerWindowHalfPx: Double = 40.0,
        val coreWidthFraction: Double = 0.4,
    )

    /** Live and per-keyframe quality checks (§5.6). */
    data class Quality(
        /** Laplacian variance over the arm region must be above this. */
        val minBlurVariance: Double = 100.0,
        /** Mean luminance Y over the arm region. */
        val minBrightness: Double = 60.0,
        val maxBrightness: Double = 220.0,
        /** Camera-to-arm surface distance window (mm). */
        val minDistanceMm: Double = 500.0,
        val maxDistanceMm: Double = 700.0,
        /** Maximum angle between optical axis and arm normal (degrees). */
        val maxObliquityDeg: Double = 30.0,
        /** Maximum fraction of "clothes" pixels in the ±2 cm band around M. */
        val maxSleeveFraction: Double = 0.20,
        /** Half-height (mm) of the sleeve band along the arm axis. */
        val sleeveBandHalfHeightMm: Double = 20.0,
        /** Maximum RMS residual (mm) of the ellipse fit. */
        val maxFitResidualMm: Double = 3.0,
        /** Half-width (mm) across the arm of the region used for blur/brightness. */
        val qualityRegionHalfWidthMm: Double = 25.0,
        /** selfie_multiclass_256x256 category ids (model card): 2 = body skin, 4 = clothes. */
        val skinClassId: Int = 2,
        val clothesClassId: Int = 4,
    )

    /** Automatic capture (§2.2, T4.4). */
    data class Capture(
        /** All checks must stay green for this long before capture starts. */
        val greenHoldMs: Long = 500,
        /** Non-green frames tolerated during the hold before capture (field: children move). */
        val greenGraceFrames: Int = 1,
        /** Maximum capture duration. */
        val maxCaptureMs: Long = 3000,
        val minKeyframes: Int = 8,
        val maxKeyframes: Int = 12,
        /** Minimum angular spacing between keyframes (degrees). */
        val minKeyframeSpacingDeg: Double = 5.0,
        /** Capture stops early once this coverage is reached (degrees). */
        val targetCoverageDeg: Double = 60.0,
        /** Below this coverage the ellipse model is not identifiable (degrees). */
        val minCoverageDeg: Double = 30.0,
        /** Give up if no capture could start within this time. */
        val searchTimeoutMs: Long = 60_000,
        /** Fallback number of keyframes when processing is too slow (T5.1). */
        val reducedKeyframes: Int = 6,
        /** Target processing time budget (ms). */
        val processingBudgetMs: Long = 3000,
        /** Depth around M, S and E is sampled in a window of ± this fraction of |E − S|. */
        val depthWindowFractionOfArmLength: Double = 0.1,
        /** T4.1: preferred minimum CPU image width from ARCore camera configs. */
        val minCpuImageWidthPx: Int = 1280,
    )

    /** Non-linear ellipse fit (§5.5). */
    data class Fit(
        val minSemiAxisMm: Double = 11.0,
        val maxSemiAxisMm: Double = 60.0,
        /** Minimum number of keyframes to attempt an ellipse fit. */
        val minFramesForEllipse: Int = 3,
        val maxIterations: Int = 200,
        val initialLambda: Double = 1e-3,
        val convergenceTolerance: Double = 1e-10,
    )

    /** Linear correction MUAC = alpha × P + beta (§5.7). Defaults: identity. */
    data class Calibration(
        val alpha: Double = 1.0,
        val betaMm: Double = 0.0,
    )

    /** Uncertainty model (§5.7). All values in mm unless noted. */
    data class Uncertainty(
        /** Above this standard deviation the app asks for a tape check. */
        val maxUncertaintyMm: Double = 5.0,
        /** Assumed per-keyframe width noise floor when the fit residual is tiny. */
        val minWidthNoiseMm: Double = 0.5,
        /** Extra uncertainty for the circular fallback model. */
        val circularModelPenaltyMm: Double = 4.0,
        /** Extra uncertainty at zero coverage, decreasing linearly to 0 at targetCoverageDeg. */
        val coveragePenaltyMm: Double = 3.0,
        /** Extra uncertainty for card mode (out-of-plane marker). */
        val cardModePenaltyMm: Double = 1.5,
        /** Extra uncertainty when the scale comes from ARCore's smoothed depth (initial, to calibrate). */
        val denseDepthPenaltyMm: Double = 1.5,
        /**
         * EXPERIMENTAL standalone ArUco mode: uncertainty floor. Worst RMSE of the simulated Monte Carlo study at the
         * accepted coverage (3.04 mm at 40°, docs/pre_anthrovision/ARUCO_STANDALONE_REPORT.md). Simulated, not physical.
         */
        val standaloneFloorMm: Double = 3.0,
    )

    /** WHO MUAC thresholds for children 6–59 months (§2.3). */
    data class Classification(
        val samThresholdMm: Double = 115.0,
        val mamThresholdMm: Double = 125.0,
        /** Borderline band around each threshold that triggers a tape check. */
        val borderlineBandMm: Double = 3.0,
        val minAgeMonths: Int = 6,
        val maxAgeMonths: Int = 59,
    )

    /** ArUco fallback card (§2.5). */
    data class Card(
        val markerSideMm: Double = 50.0,
        /** OpenCV dictionary name, kept as a string so core has no OpenCV dependency. */
        val dictionary: String = "DICT_4X4_50",
        val markerId: Int = 0,
        /** Adaptive threshold windows, as fractions of the smaller image side (several scales). */
        val thresholdWindowFractions: List<Double> = listOf(0.05, 0.15),
        /** A pixel is dark when below local mean − this offset (grey levels). */
        val thresholdOffset: Double = 7.0,
        /** Minimum marker perimeter as a fraction of the image perimeter. */
        val minMarkerPerimeterFraction: Double = 0.03,
        /** Longest / shortest side of a candidate quad. */
        val maxSideRatio: Double = 3.0,
        /** Samples per cell side when reading the grid. */
        val cellSamples: Int = 4,
        /** Minimum grey-level range across cells to attempt decoding. */
        val minContrast: Double = 30.0,
        /** Tolerated white cells in the black border. */
        val maxBorderErrors: Int = 0,
        /** Tolerated wrong bits in the inner 4×4 code. */
        val maxCorrectionBits: Int = 0,
        /** Edge samples per side for sub-pixel corner refinement. */
        val edgeSamples: Int = 12,
        /** Half-length (px) of the gradient search across each edge. */
        val edgeSearchPx: Double = 3.0,
        /** Discard the refinement if a corner moves more than this (px). */
        val maxCornerRefinementPx: Double = 3.0,
    )

    /** Live guidance (§2.2, T4.5). */
    /**
     * EXPERIMENTAL standalone ArUco capture (no ARCore / ARKit): live acceptance of the views. Values chosen from
     * simulations only (ARUCO_STANDALONE_REPORT.md), to be confirmed by series B of the physical campaign.
     * The geometric rejections of the final measurement are in StandaloneAruco.Config (parity with Python).
     */
    data class Standalone(
        /** Views kept before the capture can end (more than StandaloneAruco.Config.minViews, as views can fail later). */
        val targetViews: Int = 10,
        /** No more views are kept beyond this number. */
        val maxViews: Int = 20,
        /** Coverage around the arm axis required to end the capture (the measurement itself refuses below 30°). */
        val targetCoverageDeg: Double = 40.0,
        /** A new view must be at least this far (degrees around the arm axis) from every kept view. */
        val minViewSeparationDeg: Double = 4.0,
        /** Live check: the candidate view must keep the triangulated shoulder/elbow within this RMS (mm). */
        val maxLiveAxisResidualMm: Double = 10.0,
        /** This many views refused in a row because the arm or the card moved → the capture fails. */
        val maxConsecutiveMotionRejections: Int = 5,
        /** Shoulder and elbow must stay this fraction of the image size away from the border (else: move back). */
        val borderMarginFraction: Double = 0.03,
        /** Marker side below this many times StandaloneAruco.Config.minMarkerSidePx → "move closer". */
        val closerMarginFactor: Double = 1.15,
        /** Two calibrations differing by more than this relative focal length cannot be combined (focus change). */
        val maxFocalChangeFraction: Double = 0.005,
        /** ... or by more than this principal point shift (pixels). */
        val maxPrincipalPointShiftPx: Double = 2.0,
        /** Capture abandoned after this time without enough views (ms). */
        val timeoutMs: Long = 90_000,
        /** Largest analysis image width: bounds the pure-Kotlin marker search and the memory of the kept views. */
        val maxAnalysisWidthPx: Int = 1920,
        /** A camera calibration with |skew| above this many pixels is not used (the model has no skew). */
        val maxSkewPx: Double = 0.5,
        /** iOS: largest error of the lens table → Brown-Conrady conversion over the image (pixels). */
        val maxDistortionConversionErrorPx: Double = 0.3,
    )

    data class Guidance(
        /** Minimum interval between two audio messages. */
        val minAudioIntervalMs: Long = 2000,
        /** The same message is not repeated before this delay. */
        val repeatSameMessageMs: Long = 6000,
        /** Target pose detection rate in LIVE_STREAM mode. */
        val minLivePoseFps: Double = 10.0,
        /** Haptic pulse duration at start and end of capture. */
        val hapticPulseMs: Long = 60,
        /** Live analysis runs on the CPU image downsampled by this integer factor (≥ 10 fps). */
        val liveDownsample: Int = 2,
        /** The (slower) sleeve segmenter runs on one analysed frame out of this many. */
        val sleeveEveryNFrames: Int = 3,
        /** Card mode: the marker is searched on the luminance downsampled by this factor. */
        val cardDownsample: Int = 2,
        /** Sizes the sleeve band only when no scale is known yet (upper-arm length order of magnitude). */
        val assumedUpperArmMm: Double = 200.0,
        /** On-screen arm guide: child upper-arm length (mm) used to size the target zone. UI only. */
        val guideUpperArmMm: Double = 150.0,
        /** Arm guide: mid-arm within ± this fraction of the zone length of its centre = well placed. */
        val guideCenterToleranceFraction: Double = 0.25,
        /** Arm guide: above this angle from the screen vertical the arm is not "along the body". */
        val guideMaxTiltDeg: Double = 25.0,
        /**
         * MediaPipe pose detection thresholds. 0.3 (MediaPipe default 0.5): a small child, partly in
         * the frame or on a parent's lap, must still be found. To tune with the MuacDiag values.
         */
        val minPoseDetectionConfidence: Double = 0.3,
        val minPosePresenceConfidence: Double = 0.3,
        val minPoseTrackingConfidence: Double = 0.3,
    )

    /** Phase 1 "test objet" mode (T1.3). */
    data class ObjectTest(
        /** Depth window across the object: ± this fraction of the tapped width around the midpoint. */
        val depthAcrossFraction: Double = 0.25,
        /** Depth window along the object axis: ± this fraction of the tapped width. */
        val depthAlongFraction: Double = 1.0,
        /** Go/no-go threshold on the mean absolute perimeter error over objects (§8, T1.3). */
        val goNoGoMaxMeanErrorMm: Double = 10.0,
    )

    /** Optional synchronisation, `sync` flavor only (phase 7). */
    data class Sync(
        /** Measurements sent per HTTPS request. */
        val batchSize: Int = 50,
        /** Background retry period (minutes; WorkManager minimum is 15). */
        val periodicMinutes: Long = 360,
        val connectTimeoutMs: Int = 15_000,
        val readTimeoutMs: Int = 30_000,
        /** First retry delay after a failure (seconds), doubled by WorkManager. */
        val backoffSeconds: Long = 60,
    )

    companion object {
        val DEFAULT = MeasurementConfig()
    }
}
