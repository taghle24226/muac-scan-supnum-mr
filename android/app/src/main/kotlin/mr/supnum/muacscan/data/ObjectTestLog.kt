package mr.supnum.muacscan.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.R
import mr.supnum.muacscan.core.objecttest.ObjectTestResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 1 log of "test objet" measurements (T1.3). Objects only — no personal data — so a plain
 * CSV in app-private storage is acceptable here. Read by research/notebooks/05_evaluation.ipynb.
 * Format: UTF-8 with BOM, ';' separator, '.' decimal point.
 */
class ObjectTestLog(private val context: Context) {
    enum class Light(val code: String, @StringRes val label: Int) {
        SHADE("ombre", R.string.light_shade),
        SUN("soleil", R.string.light_sun),
        INDOOR("interieur", R.string.light_indoor),
    }

    private val file: File = File(File(context.filesDir, "phase1").apply { mkdirs() }, FILE_NAME)

    fun count(): Int = if (!file.exists()) 0 else file.readLines().size - 1

    fun append(r: ObjectTestResult, objectId: String, refPerimeterMm: Double?, distanceCm: Int?, light: Light) {
        if (!file.exists()) file.writeText(BOM + HEADER.joinToString(";") + "\n")
        val ts = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(Date())
        val row = listOf(
            ts, clean(objectId), refPerimeterMm?.let { f(it) } ?: "", distanceCm?.toString() ?: "", light.code,
            f(r.zSurfaceMm, 0), f(r.widthPx, 2), f(r.focalPx, 1),
            f(r.diameterPinholeMm, 2), f(r.perimeterPinholeMm, 2), f(r.diameterMm, 2), f(r.perimeterMm, 2),
            r.reliableDepthPixels.toString(), f(r.depthSigmaMm, 1), if (r.depthReliable) "1" else "0",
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
        context.startActivity(Intent.createChooser(send, context.getString(R.string.object_share_title)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun f(v: Double, decimals: Int = 1) = String.format(Locale.ROOT, "%.${decimals}f", v)
    private fun clean(s: String) = s.replace(';', ',').replace('\n', ' ').trim()

    companion object {
        /** UTF-8 byte-order mark so that Excel detects the encoding. */
        private val BOM = Char(0xFEFF).toString()
        const val FILE_NAME = "objets_T1.3.csv"
        val HEADER = listOf(
            "horodatage", "objet", "perimetre_ref_mm", "distance_cm", "lumiere",
            "z_surface_mm", "largeur_px", "focale_px",
            "diametre_stenope_mm", "perimetre_stenope_mm", "diametre_mm", "perimetre_mm",
            "pixels_profondeur", "sigma_profondeur_mm", "profondeur_fiable", "telephone", "version_app",
        )
    }
}
