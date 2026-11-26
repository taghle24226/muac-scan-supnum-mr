package mr.supnum.muacscan.core.capture

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.quality.GuidanceMessage

/**
 * Decides when a guidance message is spoken (T4.5): at most one message every
 * [MeasurementConfig.Guidance.minAudioIntervalMs], and the same message is not repeated before
 * [MeasurementConfig.Guidance.repeatSameMessageMs]. A newer message replaces a waiting one.
 */
class GuidanceAnnouncer(private val config: MeasurementConfig.Guidance) {
    private var lastSpoken: GuidanceMessage? = null
    private var lastSpokenMs: Long = Long.MIN_VALUE / 2

    /** Returns the message to play now, or null. */
    fun offer(message: GuidanceMessage, nowMs: Long): GuidanceMessage? {
        if (nowMs - lastSpokenMs < config.minAudioIntervalMs) return null
        if (message == lastSpoken && nowMs - lastSpokenMs < config.repeatSameMessageMs) return null
        lastSpoken = message
        lastSpokenMs = nowMs
        return message
    }

    fun reset() {
        lastSpoken = null
        lastSpokenMs = Long.MIN_VALUE / 2
    }
}
