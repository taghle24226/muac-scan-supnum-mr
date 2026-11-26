package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.util.Angles
import kotlin.math.abs

/**
 * Chooses 8–12 keyframes with view angles at least [MeasurementConfig.Capture.minKeyframeSpacingDeg]
 * apart (T4.4). Generic over the payload so the app can keep images, depth and poses with it.
 */
class KeyFrameSelector<T>(private val config: MeasurementConfig.Capture) {
    data class Candidate<T>(val thetaRad: Double, val payload: T)

    private val selected = ArrayList<Candidate<T>>()
    val keyframes: List<Candidate<T>> get() = selected

    val count: Int get() = selected.size
    val coverageDeg: Double get() = Angles.toDeg(Angles.coverage(selected.map { it.thetaRad }))
    val isFull: Boolean get() = selected.size >= config.maxKeyframes

    /** True once enough keyframes cover the target arc: capture can stop early. */
    val isComplete: Boolean
        get() = selected.size >= config.minKeyframes && coverageDeg >= config.targetCoverageDeg

    /** Minimum acceptable set (used at timeout): enough frames and the minimum coverage. */
    val isAcceptable: Boolean
        get() = selected.size >= config.minKeyframes && coverageDeg >= config.minCoverageDeg

    /** Offers a frame that already passed all quality checks. Returns true if it was kept. */
    fun offer(thetaRad: Double, payload: T): Boolean {
        if (isFull) return false
        // Small tolerance so that frames exactly minKeyframeSpacingDeg apart are accepted.
        val minSpacing = Angles.toRad(config.minKeyframeSpacingDeg) - SPACING_EPSILON_RAD
        if (selected.any { abs(Angles.wrap(it.thetaRad - thetaRad)) < minSpacing }) return false
        selected += Candidate(thetaRad, payload)
        return true
    }

    fun clear() = selected.clear()

    private companion object {
        /** Floating-point tolerance only (≈ 6e-8 degrees), not a tunable threshold. */
        const val SPACING_EPSILON_RAD = 1e-9
    }
}
