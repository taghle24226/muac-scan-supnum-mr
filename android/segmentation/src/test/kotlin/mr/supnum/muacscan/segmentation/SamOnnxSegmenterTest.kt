package mr.supnum.muacscan.segmentation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Point2
import mr.supnum.muacscan.core.segmentation.SamTransforms
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.File
import javax.imageio.ImageIO

/**
 * T3.4 / T3.5 acceptance: the ONNX models run through ONNX Runtime Java (same API and version as
 * on Android) must reproduce the PyTorch MobileSAM masks written by export_mobilesam_onnx.py.
 * Spec: IoU > 0.99 for the export (T3.4), > 0.95 for the app pipeline (T3.5).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SamOnnxSegmenterTest {
    private val modelsDir = File(System.getProperty("muac.models.dir") ?: "missing")
    private val refDir = File(javaClass.getResource("/sam_reference/index.json")!!.toURI()).parentFile
    private lateinit var segmenter: SamOnnxSegmenter

    @BeforeAll
    fun load() {
        val enc = File(modelsDir, "mobile_sam_encoder.onnx")
        val dec = File(modelsDir, "mobile_sam_decoder.onnx")
        assumeTrue(enc.exists() && dec.exists(), "ONNX models missing: run research/scripts/export_mobilesam_onnx.py")
        segmenter = SamOnnxSegmenter(enc.readBytes(), dec.readBytes())
    }

    @AfterAll
    fun close() {
        if (::segmenter.isInitialized) segmenter.close()
    }

    @Test
    fun `repeated close is safe and inference after close fails before accessing native sessions`() {
        val isolated = SamOnnxSegmenter(
            File(modelsDir, "mobile_sam_encoder.onnx").readBytes(),
            File(modelsDir, "mobile_sam_decoder.onnx").readBytes(),
        )
        val arm = (ArmGeometry.frame(Landmark(Point2(10.0, 10.0), 1.0), Landmark(Point2(10.0, 80.0), 1.0),
            100, MeasurementConfig.Landmarks()) as ArmFrameResult.Ok).frame
        isolated.close()
        isolated.close()
        val error = assertThrows(IllegalStateException::class.java) { isolated.segment(IntArray(0), 100, 100, arm) }
        assertEquals("SamOnnxSegmenter is closed", error.message)
    }

    private fun iou(a: BooleanArray, b: BooleanArray): Double {
        var inter = 0; var union = 0
        for (i in a.indices) { if (a[i] && b[i]) inter++; if (a[i] || b[i]) union++ }
        return if (union == 0) 1.0 else inter.toDouble() / union
    }

    @Test
    fun `arena shrinkage gives the same masks pixel for pixel`() {
        val cases = Json.parseToJsonElement(File(refDir, "index.json").readText()).jsonObject.getValue("cases").jsonArray
        SamOnnxSegmenter(
            File(modelsDir, "mobile_sam_encoder.onnx").readBytes(),
            File(modelsDir, "mobile_sam_decoder.onnx").readBytes(),
            shrinkArenaAfterRun = false,
        ).use { baseline ->
            for (c in cases.take(3)) {
                val o = c.jsonObject
                val name = o.getValue("name").jsonPrimitive.content
                val img = ImageIO.read(File(refDir, "$name.png"))
                val w = img.width; val h = img.height
                val argb = img.getRGB(0, 0, w, h, null, 0, w)
                fun pt(key: String) = o.getValue(key).jsonArray.map { it.jsonPrimitive.double }.let { Point2(it[0], it[1]) }
                val arm = (ArmGeometry.frame(Landmark(pt("shoulder"), 1.0), Landmark(pt("elbow"), 1.0), h, MeasurementConfig.Landmarks()) as ArmFrameResult.Ok).frame
                val before = baseline.segment(argb, w, h, arm)
                val after = segmenter.segment(argb, w, h, arm)
                val diffRaw = before.rawMask.indices.count { before.rawMask[it] != after.rawMask[it] }
                val diffClean = before.mask.indices.count { before.mask[it] != after.mask[it] }
                println("$name: arena shrinkage vs baseline: $diffRaw raw / $diffClean cleaned differing pixels")
                assertTrue(diffRaw == 0 && diffClean == 0, "$name: masks differ ($diffRaw raw, $diffClean cleaned)")
            }
        }
    }

    @Test
    fun `onnx runtime reproduces pytorch masks`() {
        val cases = Json.parseToJsonElement(File(refDir, "index.json").readText()).jsonObject.getValue("cases").jsonArray
        val ious = ArrayList<Double>()
        val cleanIous = ArrayList<Double>()
        val times = ArrayList<Long>()
        for (c in cases) {
            val o = c.jsonObject
            val name = o.getValue("name").jsonPrimitive.content
            val img = ImageIO.read(File(refDir, "$name.png"))
            val w = img.width; val h = img.height
            val argb = img.getRGB(0, 0, w, h, null, 0, w)
            fun mask(file: String) = ImageIO.read(File(refDir, file)).let { m -> BooleanArray(w * h) { (m.raster.getSample(it % w, it / w, 0)) > 127 } }
            val ref = mask("${name}_mask.png")
            val refClean = mask("${name}_mask_clean.png")
            fun pt(key: String) = o.getValue(key).jsonArray.map { it.jsonPrimitive.double }.let { Point2(it[0], it[1]) }
            val arm = (ArmGeometry.frame(Landmark(pt("shoulder"), 1.0), Landmark(pt("elbow"), 1.0), h, MeasurementConfig.Landmarks()) as ArmFrameResult.Ok).frame
            // Reference images already have their longest side = 1024: no resize, as in the export script.
            assertTrue(SamTransforms.resizedSize(w, h, 1024) == (w to h))
            val r = segmenter.segment(argb, w, h, arm)
            val v = iou(r.rawMask, ref)
            ious += v
            cleanIous += iou(r.mask, refClean)
            times += r.encoderMs + r.decoderMs + r.postMs
            println("$name: IoU raw=%.4f clean=%.4f score=%.3f enc=%dms dec=%dms post=%dms".format(v, cleanIous.last(), r.score, r.encoderMs, r.decoderMs, r.postMs))
        }
        println("min IoU %.4f, mean %.4f, mean time %d ms".format(ious.min(), ious.average(), times.average().toLong()))
        assertTrue(ious.min() > 0.99, "min IoU ${ious.min()} (T3.4 requires > 0.99)")
        assertTrue(cleanIous.min() > 0.95, "min cleaned IoU ${cleanIous.min()} (T3.5 requires > 0.95)")
    }
}
