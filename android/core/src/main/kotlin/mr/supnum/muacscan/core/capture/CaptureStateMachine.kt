package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.quality.GuidanceMessage
import mr.supnum.muacscan.core.quality.QualityCheck
import mr.supnum.muacscan.core.quality.QualityReport

enum class CaptureFailure {
    /** ARCore lost tracking during the capture. */
    TRACKING_LOST,
    /** Capture time elapsed without enough good keyframes (child moving, arm hidden…). */
    CAPTURE_INCOMPLETE,
    /** No capture could start within the search timeout. */
    SEARCH_TIMEOUT,
    /** On-device computation failed or was rejected. */
    PROCESSING_FAILED,
}

sealed interface CaptureState {
    data object NotTracking : CaptureState
    data class Searching(val message: GuidanceMessage) : CaptureState
    data class Adjusting(val message: GuidanceMessage, val failed: Set<QualityCheck>) : CaptureState
    /** [misses]: non-green frames tolerated so far during the hold (see Capture.greenGraceFrames). */
    data class Ready(val greenSinceMs: Long, val misses: Int = 0) : CaptureState
    data class Capturing(val startMs: Long, val keyframes: Int, val coverageDeg: Double, val progress: Double) : CaptureState
    data object Processing : CaptureState
    data object Done : CaptureState
    data class Failed(val reason: CaptureFailure) : CaptureState
}

/**
 * NotTracking → Searching → Adjusting → Ready → Capturing → Processing → Done / Failed (T4.3).
 * Pure logic: the app feeds one [QualityReport] per analysed frame with a timestamp and the
 * frame's view angle, and provides the keyframe payload lazily (only built when kept).
 */
class CaptureStateMachine<T>(private val config: MeasurementConfig.Capture) {
    private val selector = KeyFrameSelector<T>(config)
    private var firstFrameMs: Long? = null

    var state: CaptureState = CaptureState.NotTracking
        private set

    val keyframes: List<KeyFrameSelector.Candidate<T>> get() = selector.keyframes

    fun onFrame(report: QualityReport, nowMs: Long, thetaRad: Double?, payload: () -> T): CaptureState {
        val start = firstFrameMs ?: nowMs.also { firstFrameMs = it }
        state = when (val s = state) {
            is CaptureState.Processing, is CaptureState.Done, is CaptureState.Failed -> s
            is CaptureState.Capturing -> capturing(s, report, nowMs, thetaRad, payload)
            else -> beforeCapture(s, report, nowMs, start, thetaRad, payload)
        }
        return state
    }

    private fun beforeCapture(
        s: CaptureState,
        report: QualityReport,
        nowMs: Long,
        startMs: Long,
        thetaRad: Double?,
        payload: () -> T,
    ): CaptureState {
        if (nowMs - startMs >= config.searchTimeoutMs) return CaptureState.Failed(CaptureFailure.SEARCH_TIMEOUT)
        return when {
            QualityCheck.TRACKING in report.failed -> CaptureState.NotTracking
            // One flickering frame (child moves slightly, a detector misses once) must not restart
            // the hold. Capture itself only keeps all-green frames.
            s is CaptureState.Ready && !report.allGreen && s.misses < config.greenGraceFrames -> s.copy(misses = s.misses + 1)
            QualityCheck.ARM_VISIBLE in report.failed -> CaptureState.Searching(report.message)
            !report.allGreen -> CaptureState.Adjusting(report.message, report.failed)
            s is CaptureState.Ready && nowMs - s.greenSinceMs >= config.greenHoldMs -> {
                selector.clear()
                if (thetaRad != null) selector.offer(thetaRad, payload())
                capturingState(nowMs)
            }
            s is CaptureState.Ready -> s
            else -> CaptureState.Ready(nowMs)
        }
    }

    private fun capturing(
        s: CaptureState.Capturing,
        report: QualityReport,
        nowMs: Long,
        thetaRad: Double?,
        payload: () -> T,
    ): CaptureState {
        if (QualityCheck.TRACKING in report.failed) return CaptureState.Failed(CaptureFailure.TRACKING_LOST)
        if (report.allGreen && thetaRad != null) selector.offer(thetaRad, payload())
        if (selector.isComplete || (selector.isFull && selector.isAcceptable)) return CaptureState.Processing
        if (nowMs - s.startMs >= config.maxCaptureMs) {
            return if (selector.isAcceptable) CaptureState.Processing else CaptureState.Failed(CaptureFailure.CAPTURE_INCOMPLETE)
        }
        return capturingState(s.startMs)
    }

    private fun capturingState(startMs: Long): CaptureState.Capturing {
        val countRatio = selector.count.toDouble() / config.minKeyframes
        val coverageRatio = selector.coverageDeg / config.targetCoverageDeg
        return CaptureState.Capturing(startMs, selector.count, selector.coverageDeg, minOf(1.0, countRatio, coverageRatio))
    }

    fun onProcessingFinished(success: Boolean): CaptureState {
        if (state is CaptureState.Processing) {
            state = if (success) CaptureState.Done else CaptureState.Failed(CaptureFailure.PROCESSING_FAILED)
        }
        return state
    }

    /** "Recommencer" button (T4.7). */
    fun reset() {
        selector.clear()
        firstFrameMs = null
        state = CaptureState.NotTracking
    }
}
