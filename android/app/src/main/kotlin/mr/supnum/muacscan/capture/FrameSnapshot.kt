package mr.supnum.muacscan.capture

import com.google.ar.core.Frame
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.NotYetAvailableException
import mr.supnum.muacscan.ar.ArFrameData
import mr.supnum.muacscan.core.geometry.DepthMap
import mr.supnum.muacscan.core.image.YuvConverter
import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Pose

/**
 * Copy of everything needed from one ARCore frame, taken on the GL thread so the ARCore images
 * can be closed immediately and the analysis can run on another thread. Keyframes keep it
 * (full-resolution YUV + raw depth + pose + intrinsics) for the measurement (phase 5) and the
 * research mode (§2.6).
 */
class FrameSnapshot(
    val timestampMs: Long,
    val tracking: Boolean,
    val pose: Pose,
    val intrinsics: Intrinsics,
    /** Null when the CPU image was not available on this frame. */
    val y: YuvConverter.Plane?,
    val u: YuvConverter.Plane?,
    val v: YuvConverter.Plane?,
    val imageWidth: Int,
    val imageHeight: Int,
    val depth: DepthMap?,
) {
    val hasImage: Boolean get() = y != null

    /** Luminance of the CPU image (sensor orientation). */
    fun luma(): FloatArray? {
        val p = y ?: return null
        val out = FloatArray(imageWidth * imageHeight)
        for (r in 0 until imageHeight) for (c in 0 until imageWidth) out[r * imageWidth + c] = (p.data[r * p.rowStride + c * p.pixelStride].toInt() and 0xFF).toFloat()
        return out
    }

    companion object {
        fun take(frame: Frame, withImage: Boolean, withDepth: Boolean): FrameSnapshot {
            val camera = frame.camera
            val tracking = camera.trackingState == TrackingState.TRACKING
            val intrinsics = ArFrameData.intrinsics(camera)
            var y: YuvConverter.Plane? = null
            var u: YuvConverter.Plane? = null
            var v: YuvConverter.Plane? = null
            var w = intrinsics.width
            var h = intrinsics.height
            if (tracking && withImage) {
                try {
                    frame.acquireCameraImage().use { img ->
                        w = img.width; h = img.height
                        y = copy(img.planes[0]); u = copy(img.planes[1]); v = copy(img.planes[2])
                    }
                } catch (_: NotYetAvailableException) {
                }
            }
            val depth = if (tracking && withDepth) {
                try {
                    frame.acquireRawDepthImage16Bits().use { d ->
                        frame.acquireRawDepthConfidenceImage().use { c ->
                            val dense = ArFrameData.denseDepthImage(frame)
                            try { ArFrameData.depthMap(d, c, dense) } finally { dense?.close() }
                        }
                    }
                } catch (_: NotYetAvailableException) {
                    null
                } catch (_: IllegalStateException) {
                    null
                }
            } else null
            return FrameSnapshot(frame.timestamp / 1_000_000, tracking, ArFrameData.pose(camera), intrinsics, y, u, v, w, h, depth)
        }

        private fun copy(p: android.media.Image.Plane): YuvConverter.Plane {
            val buf = p.buffer.duplicate()
            buf.rewind()
            val bytes = ByteArray(buf.remaining())
            buf.get(bytes)
            return YuvConverter.Plane(bytes, p.rowStride, p.pixelStride)
        }
    }
}
