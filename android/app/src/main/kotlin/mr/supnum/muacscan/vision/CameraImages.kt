package mr.supnum.muacscan.vision

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.view.Surface
import mr.supnum.muacscan.core.image.Image
import mr.supnum.muacscan.core.image.YuvConverter
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import android.media.Image as MediaImage

/**
 * ARCore CPU image (YUV_420_888, sensor orientation) → upright images for MediaPipe (T3.3).
 * All geometry in `core` stays in CPU-image (sensor) coordinates, where ARCore intrinsics and
 * depth live; [toSource] maps landmarks found on the upright image back.
 */
class CameraImages(private val rotationDegrees: Int, private val step: Int) {

    /** Converts and rotates; the result is upright for the current display rotation. */
    fun upright(image: MediaImage): Image {
        val p = image.planes
        return YuvConverter.toArgb(plane(p[0]), plane(p[1]), plane(p[2]), image.width, image.height, rotationDegrees, step)
    }

    /** Full resolution, sensor orientation (no rotation) — used for MobileSAM keyframes. */
    fun sensor(image: MediaImage): Image {
        val p = image.planes
        return YuvConverter.toArgb(plane(p[0]), plane(p[1]), plane(p[2]), image.width, image.height, 0, 1)
    }

    /** Luminance plane of the CPU image (sensor orientation, full resolution) for quality checks. */
    fun luma(image: MediaImage): FloatArray {
        val y = image.planes[0]
        val buf = y.buffer
        val w = image.width; val h = image.height
        val out = FloatArray(w * h)
        for (r in 0 until h) for (c in 0 until w) out[r * w + c] = (buf.get(r * y.rowStride + c * y.pixelStride).toInt() and 0xFF).toFloat()
        return out
    }

    /** Maps a landmark found on the upright image (pixel coordinates) back to CPU-image coordinates. */
    fun toSource(l: Landmark, sourceWidth: Int, sourceHeight: Int): Landmark {
        val (x, y) = YuvConverter.outputToSource(l.point.x, l.point.y, sourceWidth, sourceHeight, rotationDegrees, step)
        return Landmark(Point2(x, y), l.visibility)
    }

    private fun plane(p: MediaImage.Plane): YuvConverter.Plane {
        val buf = p.buffer.duplicate()
        buf.rewind()
        val bytes = ByteArray(buf.remaining())
        buf.get(bytes)
        return YuvConverter.Plane(bytes, p.rowStride, p.pixelStride)
    }

    companion object {
        /**
         * Clockwise rotation that makes the back-camera image upright on screen:
         * (sensorOrientation − displayRotation) mod 360. To validate on device (TP-T3.3).
         */
        fun uprightRotation(context: Context, cameraId: String, displayRotation: Int): Int {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val sensor = manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val display = when (displayRotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            return (sensor - display + 360) % 360
        }

        fun toBitmap(image: Image): Bitmap = Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888)
    }
}
