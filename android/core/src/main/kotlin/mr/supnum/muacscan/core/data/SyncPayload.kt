package mr.supnum.muacscan.core.data

import mr.supnum.muacscan.core.io.Json

/**
 * JSON body sent by the optional synchronisation (T7.1). Measurements only — never a photo, never
 * the household code (identifying, it stays on the phone). `device_id` is a random installation id.
 *
 * ```json
 * {"format": "muac-scan-sync/1", "device_id": "…", "app_version": "…",
 *  "measurements": [{"id": "…", "timestamp_ms": 0, "age_months": 24, "sex": "F", …}]}
 * ```
 * The server must answer 2xx only once the batch is stored; the phone then marks it synchronised.
 */
object SyncPayload {
    const val FORMAT = "muac-scan-sync/1"

    fun toJson(records: List<MeasurementRecord>, deviceId: String, appVersion: String): String = Json.write(
        linkedMapOf(
            "format" to FORMAT,
            "device_id" to deviceId,
            "app_version" to appVersion,
            "measurements" to records.map { r ->
                linkedMapOf(
                    "id" to r.id,
                    "timestamp_ms" to r.timestampMs,
                    "age_months" to r.ageMonths,
                    "sex" to r.sex,
                    "muac_raw_mm" to r.rawMuacMm,
                    "muac_mm" to r.correctedMuacMm,
                    "uncertainty_mm" to r.uncertaintyMm,
                    "class" to r.nutritionClass,
                    "color" to r.color,
                    "tape_check" to r.needsTapeCheck,
                    "oedema" to r.oedema,
                    "mode" to r.mode,
                    "model" to r.model,
                    "keyframes" to r.keyframesUsed,
                    "coverage_deg" to r.coverageDeg,
                    "fit_residual_mm" to r.fitResidualMm,
                    "compute_ms" to r.computeMs,
                    "tape_muac_mm" to r.tapeMuacMm,
                    "app_version" to r.appVersion,
                )
            },
        ),
    )
}
