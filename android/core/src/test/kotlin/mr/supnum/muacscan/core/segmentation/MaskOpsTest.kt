package mr.supnum.muacscan.core.segmentation

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mr.supnum.muacscan.core.TestImages
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory

class MaskOpsTest {
    private val ref = Json.parseToJsonElement(TestImages.resource("/cv_reference/reference.json").readText()).jsonObject

    @Test
    fun `elliptic kernels match OpenCV`() {
        val kernels = ref.getValue("kernels").jsonObject
        for ((size, rows) in kernels) {
            val s = size.toInt()
            val expected = rows.jsonArray.flatMapIndexed { y, row ->
                row.jsonArray.mapIndexedNotNull { x, v -> if (v.jsonPrimitive.int == 1) (x - s / 2) to (y - s / 2) else null }
            }.toSet()
            assertEquals(expected, MaskOps.ellipseKernel(s).toSet(), "kernel $s")
        }
    }

    @TestFactory
    fun `clean-up matches OpenCV pipeline`(): List<DynamicTest> = ref.getValue("cases").jsonArray.map { c ->
        val o = c.jsonObject
        val name = o.getValue("name").jsonPrimitive.content
        DynamicTest.dynamicTest(name) {
            val (w, h, input) = TestImages.gray("/cv_reference/${name}_in.png")
            val (_, _, expected) = TestImages.gray("/cv_reference/${name}_out.png")
            val mid = o.getValue("mid").jsonArray.map { it.jsonPrimitive.double }
            val out = MaskOps.clean(BooleanArray(input.size) { input[it] > 127 }, w, h, Point2(mid[0], mid[1]), o.getValue("kernel").jsonPrimitive.int)
            val diff = out.indices.count { out[it] != (expected[it] > 127) }
            assertEquals(0, diff, "$name: $diff pixels differ")
        }
    }

    @Test
    fun `empty mask and float conversion`() {
        val empty = BooleanArray(12)
        assertTrue(MaskOps.componentContaining(empty, 4, 3, Point2(1.0, 1.0)).none { it })
        val fm = MaskOps.toFloatMask(BooleanArray(4) { it == 2 }, 2, 2)
        assertEquals(1f, fm[0, 1])
        assertEquals(0f, fm[1, 1])
    }
}
