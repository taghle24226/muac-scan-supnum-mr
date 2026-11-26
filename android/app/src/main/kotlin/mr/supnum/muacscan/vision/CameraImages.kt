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

/**
 * ARCore CPU image planes (YUV_420_888, sensor orientation) → upright images for MediaPipe (T3.3).
 * All geometry in `core` stays in CPU-image (sensor) coordinates, where ARCore intrinsics and
 * depth live; [toSource] maps landmarks found on the upright image back.
 */
class CameraImages(private val rotationDegrees: Int, private val step: Int) {

    /** Converts, downsamples by `step` and rotates: upright for the current display rotation. */
    fun upright(y: YuvConverter.Plane, u: YuvConverter.Plane, v: YuvConverter.Plane, width: Int, height: Int): Image =
        YuvConverter.toArgb(y, u, v, width, height, rotationDegrees, step)

    /** Full resolution, sensor orientation (no rotation): MobileSAM keyframes. */
    fun sensor(y: YuvConverter.Plane, u: YuvConverter.Plane, v: YuvConverter.Plane, width: Int, height: Int): Image =
        YuvConverter.toArgb(y, u, v, width, height, 0, 1)

    /** Maps a landmark found on the upright image (pixel coordinates) back to CPU-image coordinates. */
    fun toSource(l: Landmark, sourceWidth: Int, sourceHeight: Int): Landmark {
        val (x, y) = YuvConverter.outputToSource(l.point.x, l.point.y, sourceWidth, sourceHeight, rotationDegrees, step)
        return Landmark(Point2(x, y), l.visibility)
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
