package mr.supnum.muacscan.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.R
import mr.supnum.muacscan.core.model.MeasurementResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Adult test mode log (phase 1 volunteers, jury demonstrations). Kept apart from the children's
 * encrypted history: volunteers are identified by a code only (V01…), never by name.
 * Format as [ObjectTestLog]: UTF-8 with BOM, ';' separator, '.' decimal point.
 */
class AdultTestLog(private val context: Context) {
    private val file: File = File(File(context.filesDir, "phase1").apply { mkdirs() }, FILE_NAME)

    fun count(): Int = if (!file.exists()) 0 else file.readLines().size - 1

    /** One scan of one volunteer: a measurement, or a refusal (kept: refusal rate is a §3 target). */
    fun append(
        volunteer: String, attempt: Int, result: MeasurementResult, tapeMm: Double?,
        distanceMm: Double?, computeMs: Long,
    ) {
        if (!file.exists()) file.writeText(BOM + HEADER.joinToString(";") + "\n")
        val ts = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(Date())
        val ok = result as? MeasurementResult.Success
        val row = listOf(
            ts, clean(volunteer), attempt.toString(),
            if (ok != null) "mesure" else "refus:" + (result as MeasurementResult.Rejected).reason.name,
            ok?.let { f(it.correctedMuacMm) } ?: "", ok?.let { f(it.rawPerimeterMm) } ?: "", ok?.let { f(it.uncertaintyMm) } ?: "",
            tapeMm?.let { f(it) } ?: "", if (ok != null && tapeMm != null) f(ok.correctedMuacMm - tapeMm) else "",
            distanceMm?.let { f(it, 0) } ?: "",
            ok?.keyframesUsed?.toString() ?: "", ok?.let { f(it.coverageDeg, 0) } ?: "", ok?.model?.name ?: "",
            ok?.let { f(it.fitResidualMm, 2) } ?: "", ok?.let { f(it.semiAxisAMm) } ?: "", ok?.let { f(it.semiAxisBMm) } ?: "",
            ok?.mode?.name ?: "", computeMs.toString(),
            clean(Build.MANUFACTURER + " " + Build.MODEL), BuildConfig.VERSION_NAME,
        )
        file.appendText(row.joinToString(";") + "\n")
    }

    /** Android share sheet (Bluetooth, cable, messaging) — works without Internet. */
    fun share(context: Context) {
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.adult_share_title)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun f(v: Double, decimals: Int = 1) = String.format(Locale.ROOT, "%.${decimals}f", v)
    private fun clean(s: String) = s.replace(';', ',').replace('\n', ' ').trim()

    companion object {
        private val BOM = Char(0xFEFF).toString()
        const val FILE_NAME = "adultes_test.csv"
        val HEADER = listOf(
            "horodatage", "volontaire", "essai", "statut",
            "muac_app_mm", "perimetre_brut_mm", "incertitude_mm", "muac_ruban_mm", "ecart_mm",
            "distance_mm", "images_cles", "couverture_deg", "modele", "residu_mm", "a_mm", "b_mm",
            "mode", "temps_calcul_ms", "telephone", "version_app",
        )
    }
}
