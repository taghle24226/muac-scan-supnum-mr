package mr.supnum.muacscan.core.data

import mr.supnum.muacscan.core.classification.NutritionClass
import mr.supnum.muacscan.core.classification.Oedema
import mr.supnum.muacscan.core.classification.ResultColor
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.PerimeterModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class Sex { F, M }

/** One saved measurement (§2.4). No photo, ever, outside the research mode. */
data class MeasurementRecord(
    val id: String,
    val timestampMs: Long,
    val ageMonths: Int,
    val sex: Sex,
    val householdCode: String?,
    val rawMuacMm: Double,
    val correctedMuacMm: Double,
    val uncertaintyMm: Double,
    val nutritionClass: NutritionClass,
    val color: ResultColor,
    val needsTapeCheck: Boolean,
    val oedema: Oedema,
    val mode: MeasurementMode,
    val model: PerimeterModel,
    val keyframesUsed: Int,
    val coverageDeg: Double,
    val fitResidualMm: Double,
    val computeMs: Long,
    val appVersion: String,
    val tapeMuacMm: Double? = null,
    /** Research session id when raw data were recorded (research mode only). */
    val researchSessionId: String? = null,
)

/**
 * CSV export (T5.5): French headers, ';' separator, ',' decimal mark and UTF-8 with BOM so that
 * French-locale Excel opens it directly. Python: `pd.read_csv(f, sep=";", decimal=",", encoding="utf-8-sig")`.
 */
object CsvExporter {
    val HEADER = listOf(
        "identifiant", "date_heure", "age_mois", "sexe", "code_menage",
        "muac_brut_mm", "muac_corrige_mm", "incertitude_mm", "classe", "couleur", "verifier_ruban",
        "oedeme", "mode", "modele", "images_cles", "couverture_deg", "residu_mm", "temps_calcul_ms",
        "muac_ruban_mm", "version_app", "session_recherche",
    )
    const val BOM = "﻿"

    // SimpleDateFormat rather than java.time: java.time needs API 26 or core library desugaring,
    // whose library (desugar_jdk_libs) is GPL v2 + Classpath Exception — excluded by §0 rule 3.
    fun toCsv(records: List<MeasurementRecord>, zone: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).apply { timeZone = zone }
        val sb = StringBuilder(BOM)
        sb.append(HEADER.joinToString(";")).append("\r\n")
        for (r in records) {
            val row = listOf(
                r.id, fmt.format(Date(r.timestampMs)), r.ageMonths.toString(), r.sex.name, text(r.householdCode),
                num(r.rawMuacMm), num(r.correctedMuacMm), num(r.uncertaintyMm), r.nutritionClass.name, r.color.name,
                if (r.needsTapeCheck) "oui" else "non", oedema(r.oedema), r.mode.name, r.model.name, r.keyframesUsed.toString(),
                num(r.coverageDeg, 0), num(r.fitResidualMm, 2), r.computeMs.toString(), r.tapeMuacMm?.let { num(it) } ?: "",
                text(r.appVersion), text(r.researchSessionId),
            )
            sb.append(row.joinToString(";")).append("\r\n")
        }
        return sb.toString()
    }

    private fun oedema(o: Oedema) = when (o) {
        Oedema.YES -> "oui"
        Oedema.NO -> "non"
        Oedema.UNKNOWN -> "ne_sait_pas"
    }

    private fun num(v: Double, decimals: Int = 1) = String.format(Locale.ROOT, "%.${decimals}f", v).replace('.', ',')

    /** Free text: no separator, no line break, no leading formula character (CSV injection). */
    private fun text(s: String?): String {
        if (s == null) return ""
        val clean = s.replace(';', ',').replace('\r', ' ').replace('\n', ' ').trim()
        return if (clean.isNotEmpty() && clean[0] in "=+-@") "'$clean" else clean
    }
}
