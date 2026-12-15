package mr.supnum.muacscan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.image.Image
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.vision.MobileSamSegmenter
import mr.supnum.muacscan.vision.PoseDetector
import mr.supnum.muacscan.vision.SleeveDetector
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device smoke test of the bundled models (T3.2, T3.5, T3.6): MediaPipe and ONNX Runtime
 * Android load the assets and run, also with MediaPipe's telemetry upload removed.
 */
@RunWith(AndroidJUnit4::class)
class VisionSmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val config = MeasurementConfig.DEFAULT

    @Test
    fun mediapipeRunsAndFindsNobodyInAnEmptyImage() {
        val blank = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        PoseDetector.image(context, config.guidance).use { assertNull(it.detect(blank)) }
        SleeveDetector(context, config.quality).use { s ->
            val arm = (ArmGeometry.frame(Landmark(Point2(320.0, 100.0), 1.0), Landmark(Point2(320.0, 380.0), 1.0), 480, config.landmarks) as ArmFrameResult.Ok).frame
            s.clothesFraction(blank, arm, 1.0, 40.0) // no skin / clothes → null or a value, but no crash
        }
    }

    @Test
    fun mobileSamSegmentsASyntheticArm() {
        // Vertical skin-coloured band, 120 px wide, on a dark background (sensor-orientation image).
        val w = 640; val h = 480
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 60, 90)) }
        Canvas(bmp).drawRect(260f, 40f, 380f, 440f, Paint().apply { color = Color.rgb(190, 140, 110) })
        val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
        val arm = (ArmGeometry.frame(Landmark(Point2(320.0, 60.0), 1.0), Landmark(Point2(320.0, 420.0), 1.0), h, config.landmarks) as ArmFrameResult.Ok).frame
        MobileSamSegmenter(context, config).use { seg ->
            val r = seg.segment(Image(w, h, px), arm)
            val inside = (40 until 440).sumOf { y -> (260 until 380).count { x -> r.mask[y * w + x] } }
            val outside = r.mask.count { it } - inside
            Log.i("MuacScan", "emulator SAM: enc ${r.encoderMs} ms, dec ${r.decoderMs} ms, inside $inside, outside $outside")
            assertTrue("band mostly segmented: $inside", inside > 0.9 * 120 * 400)
            assertTrue("little outside: $outside", outside < 0.05 * 120 * 400)
        }
    }
}
