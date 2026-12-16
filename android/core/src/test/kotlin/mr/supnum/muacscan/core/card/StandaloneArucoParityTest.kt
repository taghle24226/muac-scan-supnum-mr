package mr.supnum.muacscan.core.card

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mr.supnum.muacscan.core.card.StandaloneAruco.CalibrationSource
import mr.supnum.muacscan.core.card.StandaloneAruco.Result
import mr.supnum.muacscan.core.model.Point2
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.math.abs

/**
 * Parity with the Python reference (research/muac/aruco_standalone.py) on the SAME synthetic data
 * (aruco_standalone_cases.json, written by research/scripts/make_aruco_standalone_fixture.py; Swift reads it too):
 * same status, same rejection reason, same rejected views, perimeter within 1e-3 mm.
 * Synthetic only: this is not a physical or clinical validation.
 */
class StandaloneArucoParityTest {
    private val root = Json.parseToJsonElement(javaClass.getResource("/aruco_standalone_cases.json")!!.readText()).jsonObject

    private fun JsonObject.d(k: String) = getValue(k).jsonPrimitive.double
    private fun JsonArray.pt() = Point2(this[0].jsonPrimitive.double, this[1].jsonPrimitive.double)

    @Test
    fun `thresholds are the python ones`() {
        val c = root.getValue("config").jsonObject
        val k = StandaloneAruco.Config()
        assertEquals(c.d("marker_side_mm"), k.markerSideMm)
        assertEquals(c.getValue("min_views").jsonPrimitive.int, k.minViews)
        assertEquals(c.d("min_marker_side_px"), k.minMarkerSidePx)
        assertEquals(c.d("max_reprojection_px"), k.maxReprojectionPx)
        assertEquals(c.d("min_ambiguity_ratio"), k.minAmbiguityRatio)
        assertEquals(c.d("max_ambiguous_centre_mm"), k.maxAmbiguousCentreMm)
        assertEquals(c.d("max_marker_tilt_deg"), k.maxMarkerTiltDeg)
        assertEquals(c.d("min_coverage_deg"), k.minCoverageDeg)
        assertEquals(c.d("max_axis_residual_mm"), k.maxAxisResidualMm)
        assertEquals(c.d("max_tangent_rms_mm"), k.maxTangentRmsMm)
        assertEquals(c.d("min_semi_axis_mm"), k.minSemiAxisMm)
        assertEquals(c.d("max_semi_axis_mm"), k.maxSemiAxisMm)
        assertEquals(c.d("max_card_arm_distance_mm"), k.maxCardArmDistanceMm)
    }

    @TestFactory
    fun `same results as python`(): List<DynamicTest> = root.getValue("cases").jsonArray.map { el ->
        val c = el.jsonObject
        val id = c.getValue("id").jsonPrimitive.content
        DynamicTest.dynamicTest(id) {
            val k = c.getValue("intrinsics").jsonObject
            val dist = k.getValue("distortion").let { if (it is JsonNull) null else it.jsonArray.map { v -> v.jsonPrimitive.double }.toDoubleArray() }
            val cal = StandaloneAruco.Calibration(
                k.d("fx"), k.d("fy"), k.d("cx"), k.d("cy"), dist,
                if (k.getValue("source").jsonPrimitive.content == "factory") CalibrationSource.FACTORY else CalibrationSource.UNKNOWN,
            )
            val views = c.getValue("views").jsonArray.map { v ->
                val o = v.jsonObject
                StandaloneAruco.View(
                    o.getValue("corners").jsonArray.map { it.jsonArray.pt() },
                    o.getValue("edge_left").jsonArray.pt(), o.getValue("edge_right").jsonArray.pt(),
                    o.getValue("shoulder").jsonArray.pt(), o.getValue("elbow").jsonArray.pt(),
                )
            }
            val exp = c.getValue("expected").jsonObject
            val r = StandaloneAruco.measure(views, cal)
            val expRejected = exp.getValue("rejected_views").jsonObject.mapValues { it.value.jsonPrimitive.content }
            assertEquals(expRejected, r.rejectedViews.map { (i, why) -> i.toString() to why.name }.toMap(), "$id rejected views")
            when (exp.getValue("status").jsonPrimitive.content) {
                "success" -> {
                    assertTrue(r is Result.Success, "$id: $r")
                    r as Result.Success
                    assertEquals(exp.d("perimeter_mm"), r.perimeterMm, 1e-3, "$id perimeter")
                    assertEquals(exp.d("a_mm"), r.aMm, 1e-3, "$id a")
                    assertEquals(exp.d("b_mm"), r.bMm, 1e-3, "$id b")
                    assertEquals(exp.d("coverage_deg"), r.coverageDeg, 1e-6, "$id coverage")
                    assertEquals(exp.getValue("views_used").jsonPrimitive.int, r.viewsUsed)
                    if (id.startsWith("exact")) assertTrue(abs(r.perimeterMm - c.d("true_perimeter_mm")) < 1e-6, "$id exact")
                }
                else -> {
                    assertTrue(r is Result.Rejected, "$id: $r")
                    assertEquals(exp.getValue("reason").jsonPrimitive.content, (r as Result.Rejected).reason.name, id)
                }
            }
        }
    }
}
