package mr.supnum.muacscan.ar

import android.media.Image
import com.google.ar.core.Camera
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.model.Point3
import mr.supnum.muacscan.core.model.Pose
import mr.supnum.muacscan.core.model.Quaternion
import java.nio.ByteOrder

/** Conversions from ARCore objects to the pure `core` types (millimetres, CPU-image pixels). */
object ArFrameData {
    private const val METRES_TO_MM = 1000.0

    /** Intrinsics of the CPU image (`Camera.getImageIntrinsics()`, verified for ARCore 1.57). */
    fun intrinsics(camera: Camera): Intrinsics {
        val k = camera.imageIntrinsics
        val f = k.focalLength
        val c = k.principalPoint
        val d = k.imageDimensions
        return Intrinsics(f[0].toDouble(), f[1].toDouble(), c[0].toDouble(), c[1].toDouble(), d[0], d[1])
    }

    /** Physical camera pose, translated to millimetres (see DECISIONS "Unités et repères"). */
    fun pose(camera: Camera): Pose {
        val p = camera.pose
        return Pose(
            Point3(p.tx() * METRES_TO_MM, p.ty() * METRES_TO_MM, p.tz() * METRES_TO_MM),
            Quaternion(p.qx().toDouble(), p.qy().toDouble(), p.qz().toDouble(), p.qw().toDouble()),
        )
    }

    /** View (screen) coordinates → CPU image pixel coordinates. */
    fun viewToImage(frame: Frame, viewPoints: List<Point2>): List<Point2> {
        if (viewPoints.isEmpty()) return emptyList()
        val input = FloatArray(viewPoints.size * 2) { i -> (if (i % 2 == 0) viewPoints[i / 2].x else viewPoints[i / 2].y).toFloat() }
        val output = FloatArray(input.size)
        frame.transformCoordinates2d(Coordinates2d.VIEW, input, Coordinates2d.IMAGE_PIXELS, output)
        return List(viewPoints.size) { Point2(output[2 * it].toDouble(), output[2 * it + 1].toDouble()) }
    }

    /** CPU image pixel coordinates → view (screen) coordinates, for drawing overlays. */
    fun imageToView(frame: Frame, imagePoints: List<Point2>): List<Point2> {
        if (imagePoints.isEmpty()) return emptyList()
        val input = FloatArray(imagePoints.size * 2) { i -> (if (i % 2 == 0) imagePoints[i / 2].x else imagePoints[i / 2].y).toFloat() }
        val output = FloatArray(input.size)
        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS, input, Coordinates2d.VIEW, output)
        return List(imagePoints.size) { Point2(output[2 * it].toDouble(), output[2 * it + 1].toDouble()) }
    }

    /**
     * All ARCore depth of [frame]: raw depth + confidence (sparse) and smoothed full depth (dense),
     * each acquired on its own — one may be missing while the other is available. The dense map is
     * resampled to the raw map size when the phone delivers them at different sizes. Null if neither.
     */
    fun depthMap(frame: com.google.ar.core.Frame): DepthMap? {
        val raw = try {
            frame.acquireRawDepthImage16Bits().use { d -> frame.acquireRawDepthConfidenceImage().use { c -> readRaw(d, c) } }
        } catch (_: Exception) {
            null
        }
        val dense = try {
            frame.acquireDepthImage16Bits().use { readDepth(it) }
        } catch (_: Exception) {
            null
        }
        val plane = raw ?: dense ?: return null
        val corners = floatArrayOf(0f, 0f, 1f, 1f)
        val registered = runCatching {
            frame.transformCoordinates2d(Coordinates2d.TEXTURE_NORMALIZED, floatArrayOf(0f, 0f, 1f, 1f),
                Coordinates2d.IMAGE_NORMALIZED, corners)
        }.isSuccess
        // ARCore returned depth -> image. Store its inverse for both live sampling and replay.
        val spanX = (corners[2] - corners[0]).toDouble()
        val spanY = (corners[3] - corners[1]).toDouble()
        if (registered && (!corners.all { it.isFinite() } || spanX <= 0 || spanY <= 0)) return null
        return DepthMap(
            plane.w, plane.h, raw?.z ?: IntArray(plane.z.size), raw?.conf ?: IntArray(plane.z.size),
            dense?.resampled(plane.w, plane.h),
            uvOriginX = if (registered) -corners[0] / spanX else 0.0,
            uvOriginY = if (registered) -corners[1] / spanY else 0.0,
            uvScaleX = if (registered) 1.0 / spanX else 1.0,
            uvScaleY = if (registered) 1.0 / spanY else 1.0,
        )
    }

    private class Plane16(val w: Int, val h: Int, val z: IntArray, val conf: IntArray = IntArray(0)) {
        /** Nearest-neighbour resampling to [tw] × [th] (same field of view). */
        fun resampled(tw: Int, th: Int): IntArray =
            if (tw == w && th == h) z
            else IntArray(tw * th) { i -> z[minOf(h - 1, ((i / tw + 0.5) * h / th).toInt()) * w + minOf(w - 1, ((i % tw + 0.5) * w / tw).toInt())] }
    }

    private fun readDepth(img: Image): Plane16 {
        val w = img.width; val h = img.height
        val p = img.planes[0]
        val b = p.buffer.order(ByteOrder.LITTLE_ENDIAN)
        return Plane16(w, h, IntArray(w * h) { i -> b.getShort((i / w) * p.rowStride + (i % w) * p.pixelStride).toInt() and 0xFFFF })
    }

    private fun readRaw(depth: Image, confidence: Image): Plane16 {
        val d = readDepth(depth)
        val cPlane = confidence.planes[0]
        val cBuf = cPlane.buffer
        val conf = IntArray(d.w * d.h) { i -> cBuf.get((i / d.w) * cPlane.rowStride + (i % d.w) * cPlane.pixelStride).toInt() and 0xFF }
        return Plane16(d.w, d.h, d.z, conf)
    }
}
