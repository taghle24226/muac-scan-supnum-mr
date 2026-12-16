package mr.supnum.muacscan

import android.graphics.BitmapFactory
import android.os.Debug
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
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * MobileSAM parity ON THE DEVICE (onnxruntime-android, XNNPACK as in the app), on the same reference images and
 * prompts as the JVM test (SamOnnxSegmenterTest), iOS (SamParityTests) and Python (research/scripts/sam_parity.py).
 * Thresholds identical: raw IoU > 0.99 vs PyTorch (T3.4), cleaned IoU > 0.95 (T3.5). Log tag SAM_PARITY.
 */
@RunWith(AndroidJUnit4::class)
class SamParityInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private val config = MeasurementConfig.DEFAULT

    private fun argb(name: String): Triple<Int, Int, IntArray> {
        val opts = BitmapFactory.Options().apply { inScaled = false; inPremultiplied = false }
        val bmp = assets.open("sam_reference/$name").use { BitmapFactory.decodeStream(it, null, opts)!! }
        val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
        return Triple(bmp.width, bmp.height, px)
    }

    private fun mask(name: String) = argb(name).third.map { (it shr 16 and 0xFF) > 127 }.toBooleanArray()

    private fun iou(a: BooleanArray, b: BooleanArray): Double {
        var inter = 0; var union = 0
        for (i in a.indices) { if (a[i] && b[i]) inter++; if (a[i] || b[i]) union++ }
        return if (union == 0) 1.0 else inter.toDouble() / union
    }

    @Test
    fun onDeviceOnnxRuntimeReproducesPyTorchMasks() {
        val cases = JSONObject(assets.open("sam_reference/index.json").bufferedReader().readText()).getJSONArray("cases")
        val raw = ArrayList<Double>(); val clean = ArrayList<Double>()
        Log.i("SAM_PARITY", "android pss before sessions %d MB".format(Debug.getPss() / 1024))
        MobileSamSegmenter(context, config).use { seg ->
            for (i in 0 until cases.length()) {
                val c = cases.getJSONObject(i)
                val name = c.getString("name")
                val (w, h, px) = argb("$name.png")
                fun pt(k: String) = c.getJSONArray(k).let { Point2(it.getDouble(0), it.getDouble(1)) }
                val arm = (ArmGeometry.frame(Landmark(pt("shoulder"), 1.0), Landmark(pt("elbow"), 1.0), h, config.landmarks) as ArmFrameResult.Ok).frame
                val r = seg.segment(Image(w, h, px), arm)
                raw += iou(r.rawMask, mask("${name}_mask.png"))
                clean += iou(r.mask, mask("${name}_mask_clean.png"))
                // PSS = memory of the test process (app + ONNX Runtime) as Android counts it, in MB.
                Log.i("SAM_PARITY", "android $name: IoU raw=%.4f clean=%.4f score=%.3f enc=%dms dec=%dms post=%dms pss=%dMB"
                    .format(raw.last(), clean.last(), r.score, r.encoderMs, r.decoderMs, r.postMs, Debug.getPss() / 1024))
            }
        }
        Log.i("SAM_PARITY", "android min raw %.4f, min clean %.4f".format(raw.min(), clean.min()))
        assertTrue("min raw IoU ${raw.min()} (T3.4)", raw.min() > 0.99)
        assertTrue("min clean IoU ${clean.min()} (T3.5)", clean.min() > 0.95)
    }
}
