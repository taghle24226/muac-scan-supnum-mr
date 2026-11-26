package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ViewAngleEstimator
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.quality.QualityReport

/**
 * Glues [CaptureStateMachine] to view angles (T4.4). Before the capture, the arm axis is refreshed
 * on every frame; from the frame that starts the capture on, it is frozen, so all keyframes share
 * one reference (ARCore world coordinates are stable while tracking).
 */
class CaptureSession<T>(config: MeasurementConfig.Capture) {
    val machine = CaptureStateMachine<T>(config)
    var estimator: ViewAngleEstimator? = null
        private set

    val state: CaptureState get() = machine.state

    fun onFrame(evaluation: FrameEvaluation, report: QualityReport, cameraPose: Pose, nowMs: Long, payload: () -> T): CaptureState {
        if (machine.state !is CaptureState.Capturing) {
            val s = evaluation.armStartWorld
            val e = evaluation.armEndWorld
            estimator = if (s != null && e != null && s != e) ViewAngleEstimator.withFirstCamera(s, e, cameraPose) else null
        }
        val theta = estimator?.thetaRad(cameraPose)
        return machine.onFrame(report, nowMs, theta, payload)
    }

    fun reset() {
        machine.reset()
        estimator = null
    }
}
