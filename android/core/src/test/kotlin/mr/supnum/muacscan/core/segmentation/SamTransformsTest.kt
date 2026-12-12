package mr.supnum.muacscan.core.segmentation

import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SamTransformsTest {
    @Test
    fun `resize longest side like ResizeLongestSide`() {
        assertEquals(1024 to 768, SamTransforms.resizedSize(1280, 960, 1024))
        assertEquals(576 to 1024, SamTransforms.resizedSize(1080, 1920, 1024))
        assertEquals(1024 to 1024, SamTransforms.resizedSize(500, 500, 1024))
    }

    @Test
    fun `tensor is normalised and padded`() {
        val t = SamTransforms.toTensor(intArrayOf(0xFF7B7468.toInt(), 0xFFFFFFFF.toInt()), 2, 1, 4)
        assertEquals(3 * 16, t.size)
        // 0x7B = 123, 0x74 = 116, 0x68 = 104 → close to the mean → ≈ 0.
        assertEquals((123 - 123.675f) / 58.395f, t[0], 1e-6f)
        assertEquals((116 - 116.28f) / 57.12f, t[16], 1e-6f)
        assertEquals((255 - 103.53f) / 57.375f, t[32 + 1], 1e-6f)
        assertEquals(0f, t[2]) // padding
    }

    @Test
    fun `prompts and decoder points`() {
        val arm = ArmFrame(Point2(100.0, 100.0), Point2(100.0, 500.0), Point2(100.0, 300.0), Point2(0.0, 1.0), Point2(-1.0, 0.0), 400.0)
        val p = SamTransforms.armPrompts(arm, MeasurementConfig.Landmarks())
        assertEquals(5, p.points.size)
        assertEquals(listOf(1f, 1f, 1f, 0f, 0f), p.labels)
        assertEquals(240.0, kotlin.math.abs(p.points[3].x - 100.0), 1e-9) // 1.5 × 0.4 × 400
        val (coords, labels) = SamTransforms.decoderPoints(p, 2048, 1536, 1024)
        assertEquals(14, coords.size)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 0f, 0f, 2f, 3f), labels)
        assertEquals(50f, coords[0], 1e-4f); assertEquals(110f, coords[1], 1e-4f) // (100, 220) × 0.5
    }

    @Test
    fun `adult mode sends no negative prompt`() {
        val arm = ArmFrame(Point2(100.0, 100.0), Point2(100.0, 500.0), Point2(100.0, 300.0), Point2(0.0, 1.0), Point2(-1.0, 0.0), 400.0)
        val p = SamTransforms.armPrompts(arm, MeasurementConfig.ADULT_TEST.landmarks)
        assertEquals(listOf(1f, 1f, 1f), p.labels)
        assertEquals(3, p.points.size)
    }

    @Test
    fun `best multimask and binarisation`() {
        assertEquals(2, SamTransforms.bestMaskIndex(floatArrayOf(0.99f, 0.5f, 0.9f, 0.7f)))
        val logits = floatArrayOf(0f, 0f, 0f, 0f, /* mask 1 */ -1f, 2f, 0.5f, -0.1f)
        assertArrayEquals(booleanArrayOf(false, true, true, false), SamTransforms.binaryMask(logits, 1, 2, 2, 0.0))
    }
}
