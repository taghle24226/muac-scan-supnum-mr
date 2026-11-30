package mr.supnum.muacscan.core.quality

import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.model.Point2
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Sleeve detection from a per-pixel class map (MediaPipe selfie_multiclass_256x256, §5.6).
 * Returns the fraction of "clothes" pixels among "body skin" + "clothes" pixels in the band
 * |(p − M)·u| ≤ halfHeightPx, |(p − M)·n| ≤ halfWidthPx. The class map may be at a lower
 * resolution than the image: coordinates are scaled by the size ratio.
 */
object SleeveAnalyzer {
    fun clothesFraction(
        classMap: IntArray,
        mapWidth: Int,
        mapHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
        arm: ArmFrame,
        halfHeightPx: Double,
        halfWidthPx: Double,
        skinClass: Int,
        clothesClass: Int,
    ): Double? {
        val hist = classHistogram(classMap, mapWidth, mapHeight, imageWidth, imageHeight, arm, halfHeightPx, halfWidthPx)
        val skin = hist.getOrElse(skinClass) { 0 }
        val clothes = hist.getOrElse(clothesClass) { 0 }
        val total = skin + clothes
        return if (total == 0) null else clothes.toDouble() / total
    }

    /** Number of pixels of each class (index = class id, 0..maxClass) in the band around M. */
    fun classHistogram(
        classMap: IntArray,
        mapWidth: Int,
        mapHeight: Int,
        imageWidth: Int,
        imageHeight: Int,
        arm: ArmFrame,
        halfHeightPx: Double,
        halfWidthPx: Double,
        maxClass: Int = 5,
    ): IntArray {
        require(classMap.size == mapWidth * mapHeight) { "size mismatch" }
        val sx = imageWidth.toDouble() / mapWidth
        val sy = imageHeight.toDouble() / mapHeight
        val r = halfHeightPx + halfWidthPx
        val x0 = max(0, ((arm.mid.x - r) / sx).toInt())
        val x1 = min(mapWidth - 1, ((arm.mid.x + r) / sx).toInt() + 1)
        val y0 = max(0, ((arm.mid.y - r) / sy).toInt())
        val y1 = min(mapHeight - 1, ((arm.mid.y + r) / sy).toInt() + 1)
        val hist = IntArray(maxClass + 1)
        for (y in y0..y1) for (x in x0..x1) {
            val rel = Point2((x + 0.5) * sx - arm.mid.x, (y + 0.5) * sy - arm.mid.y)
            if (abs(rel dot arm.axis) > halfHeightPx || abs(rel dot arm.normal) > halfWidthPx) continue
            val c = classMap[y * mapWidth + x]
            if (c in 0..maxClass) hist[c]++
        }
        return hist
    }
}
