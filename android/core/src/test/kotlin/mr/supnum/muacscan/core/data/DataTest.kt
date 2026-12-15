package mr.supnum.muacscan.core.data

import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DataTest {
    private val record = MeasurementRecord(
        id = "abc", timestampMs = 1_795_000_000_000, ageMonths = 24, sex = Sex.F, householdCode = "=HYPERLINK(1);x",
        rawMuacMm = 123.45, correctedMuacMm = 124.04, uncertaintyMm = 2.3, nutritionClass = NutritionClass.MAM,
        color = ResultColor.YELLOW, needsTapeCheck = true, oedema = Oedema.UNKNOWN, mode = MeasurementMode.ARCORE,
        model = PerimeterModel.ELLIPSE, keyframesUsed = 10, coverageDeg = 74.6, fitResidualMm = 0.87, computeMs = 2100,
        appVersion = "0.1.0", tapeMuacMm = 123.0,
    )

    @Test
    fun `csv uses french conventions and resists injection`() {
        val csv = CsvExporter.toCsv(listOf(record), java.util.TimeZone.getTimeZone("Africa/Nouakchott"))
        assertTrue(csv.startsWith("﻿identifiant;date_heure;"))
        val lines = csv.removePrefix("﻿").split("\r\n")
        assertEquals(CsvExporter.HEADER.size, lines[0].split(";").size)
        val row = lines[1].split(";")
        assertEquals(CsvExporter.HEADER.size, row.size)
        assertEquals("2026-11-18 11:06:40", row[1]) // 1_795_000_000_000 ms, UTC+0
        assertEquals("'=HYPERLINK(1),x", row[4])
        assertEquals("124,0", row[6])
        assertEquals("oui", row[10])
        assertEquals("ne_sait_pas", row[11])
        assertEquals("75", row[15])
        assertEquals("123,0", row[18])
        assertEquals("", row[20])
        assertEquals("", lines[2])
    }

    @Test
    fun `CSV retains tenths at the SAM boundary`() {
        val sample = record.copy(correctedMuacMm = 114.8, nutritionClass = NutritionClass.SAM)
        val row = CsvExporter.toCsv(listOf(sample)).lineSequence().drop(1).first().split(';')
        assertEquals("114,8", row[6])
        assertEquals("SAM", row[8])
    }

    @Test
    fun `pin hashing`() {
        val h = PinHasher.hash("2026")
        assertTrue(PinHasher.verify("2026", h))
        assertFalse(PinHasher.verify("2027", h))
        assertNotEquals(h, PinHasher.hash("2026")) // salted
        assertFalse(PinHasher.verify("2026", "garbage"))
        assertFalse(PinHasher.isValidPin("12a4"))
        assertThrows(IllegalArgumentException::class.java) { PinHasher.hash("123") }
    }
}
