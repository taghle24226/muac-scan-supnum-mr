package mr.supnum.muacscan.core.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class SyncPayloadTest {
    private val r = MeasurementRecord(
        "m1", 1000, 30, Sex.M, "HH-42", 120.0, 121.5, 2.0, NutritionClass.MAM, ResultColor.YELLOW, true,
        Oedema.NO, MeasurementMode.CARD, PerimeterModel.CIRCLE, 8, 45.0, 1.2, 1800, "0.1.0", tapeMuacMm = 120.0,
    )

    @Test
    fun `payload is valid json without household code or images`() {
        val text = SyncPayload.toJson(listOf(r, r.copy(id = "m2", tapeMuacMm = null)), "dev-1", "0.1.0")
        assertFalse(text.contains("HH-42"))
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals("muac-scan-sync/1", root.getValue("format").jsonPrimitive.content)
        val ms = root.getValue("measurements").jsonArray
        assertEquals(2, ms.size)
        val m = ms[0].jsonObject
        assertEquals("m1", m.getValue("id").jsonPrimitive.content)
        assertEquals(121.5, m.getValue("muac_mm").jsonPrimitive.double)
        assertEquals("MAM", m.getValue("class").jsonPrimitive.content)
        assertEquals("null", ms[1].jsonObject.getValue("tape_muac_mm").toString())
        assertFalse(m.containsKey("household_code"))
    }
}
