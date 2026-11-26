package mr.supnum.muacscan.core.card

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mr.supnum.muacscan.core.TestImages
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * T3.8: the pure-Kotlin detector must find the card marker on synthetic perspective renders
 * with corner accuracy comparable to OpenCV (CORNER_REFINE_SUBPIX), checked against exact corners.
 */
class ArucoDetectorTest {
    private val ref = Json.parseToJsonElement(TestImages.resource("/aruco_reference/reference.json").readText()).jsonObject
    private val detector = ArucoDetector()

    private fun load(name: String): Triple<Int, Int, FloatArray> {
        val (w, h, px) = TestImages.gray("/aruco_reference/$name.png")
        return Triple(w, h, FloatArray(px.size) { px[it].toFloat() })
    }

    private fun corners(a: JsonArray) = a.map { p -> p.jsonArray.let { Point2(it[0].jsonPrimitive.double, it[1].jsonPrimitive.double) } }

    @Test
    fun `detects marker 0 with sub-pixel corners on all synthetic renders`() {
        val ours = ArrayList<Double>()
        val cv = ArrayList<Double>()
        val scaleErr = ArrayList<Double>()
        for (c in ref.getValue("cases").jsonArray) {
            val o = c.jsonObject
            val name = o.getValue("name").jsonPrimitive.content
            val (w, h, g) = load(name)
            val found = detector.detect(g, w, h)
            assertEquals(1, found.size, "$name: ${found.size} markers")
            val m = found[0]
            assertEquals(0, m.id)
            val truth = corners(o.getValue("corners").jsonArray)
            val err = (0 until 4).map { m.corners[it].distanceTo(truth[it]) }.average()
            ours += err
            val oc = o.getValue("opencv_corners")
            if (oc !is JsonNull) cv += (0 until 4).map { corners(oc.jsonArray)[it].distanceTo(truth[it]) }.average()
            val trueSide = (0 until 4).sumOf { truth[it].distanceTo(truth[(it + 1) % 4]) } / 4
            scaleErr += kotlin.math.abs(CardScale.mmPerPx(m, 50.0) / (50.0 / trueSide) - 1)
            println("$name: corner error %.3f px".format(err))
        }
        println("mean corner error: ours %.3f px, OpenCV %.3f px; max scale error %.3f %%".format(ours.average(), cv.average(), 100 * scaleErr.max()))
        assertTrue(ours.average() < 0.5, "mean corner error ${ours.average()} px")
        assertTrue(ours.max() < 1.0, "max corner error ${ours.max()} px")
        // 0.5 % on the scale ≈ 0.6 mm on a 125 mm MUAC.
        assertTrue(scaleErr.max() < 0.005, "scale error ${scaleErr.max()}")
    }

    @Test
    fun `no false positive on a black square`() {
        val (w, h, g) = load("no_marker")
        assertTrue(detector.detect(g, w, h).isEmpty())
    }

    @Test
    fun `homography maps unit square corners`() {
        val q = listOf(Point2(10.0, 10.0), Point2(110.0, 20.0), Point2(100.0, 120.0), Point2(5.0, 100.0))
        val hm = Homography.fromUnitSquare(q)!!
        listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 0.0 to 1.0).forEachIndexed { i, (u, v) ->
            val p = hm.map(u, v)
            assertEquals(q[i].x, p.x, 1e-9); assertEquals(q[i].y, p.y, 1e-9)
        }
    }

    @Test
    fun `dictionary has 50 distinct codes`() {
        assertEquals(50, Dict4x4.CODES.toSet().size)
    }
}
