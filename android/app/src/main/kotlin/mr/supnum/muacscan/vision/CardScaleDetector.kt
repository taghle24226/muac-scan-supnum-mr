package mr.supnum.muacscan.vision

import mr.supnum.muacscan.core.card.ArucoDetector
import mr.supnum.muacscan.core.card.ArucoMarker
import mr.supnum.muacscan.core.card.CardScale
import mr.supnum.muacscan.core.config.MeasurementConfig

/**
 * Card mode scale (T3.8): ArUco DICT_4X4_50 marker on the CPU-image luminance, pure Kotlin
 * detector from `core` (OpenCV removed, see DECISIONS). Returns mm per pixel at the card plane.
 */
class CardScaleDetector(private val config: MeasurementConfig.Card) {
    private val detector = ArucoDetector(config)

    data class Result(val marker: ArucoMarker, val mmPerPx: Double)

    fun detect(luma: FloatArray, width: Int, height: Int): Result? {
        val m = detector.detect(luma, width, height).firstOrNull { it.id == config.markerId } ?: return null
        return Result(m, CardScale.mmPerPx(m, config.markerSideMm))
    }
}
