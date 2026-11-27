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
     * Reads `acquireRawDepthImage16Bits` (uint16 millimetres) and `acquireRawDepthConfidenceImage`
     * (uint8 0–255), plus optionally the smoothed `acquireDepthImage16Bits` ([dense], same size),
     * into a [DepthMap]. All images must be closed by the caller.
     */
    /** Smoothed full depth of [frame], or null if not available yet (ARCore depth mode AUTOMATIC). */
    fun denseDepthImage(frame: com.google.ar.core.Frame): Image? = try {
        frame.acquireDepthImage16Bits()
    } catch (_: com.google.ar.core.exceptions.NotYetAvailableException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    fun depthMap(depth: Image, confidence: Image, dense: Image? = null): DepthMap {
        val w = depth.width
        val h = depth.height
        val dPlane = depth.planes[0]
        val dBuf = dPlane.buffer.order(ByteOrder.LITTLE_ENDIAN)
        val cPlane = confidence.planes[0]
        val cBuf = cPlane.buffer
        val z = IntArray(w * h)
        val conf = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                z[y * w + x] = dBuf.getShort(y * dPlane.rowStride + x * dPlane.pixelStride).toInt() and 0xFFFF
                conf[y * w + x] = cBuf.get(y * cPlane.rowStride + x * cPlane.pixelStride).toInt() and 0xFF
            }
        }
        val denseMm = dense?.takeIf { it.width == w && it.height == h }?.let { img ->
            val p = img.planes[0]
            val b = p.buffer.order(ByteOrder.LITTLE_ENDIAN)
            IntArray(w * h) { i -> b.getShort((i / w) * p.rowStride + (i % w) * p.pixelStride).toInt() and 0xFFFF }
        }
        return DepthMap(w, h, z, conf, denseMm)
    }
}
