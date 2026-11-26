package mr.supnum.muacscan.research

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.edit
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.capture.CapturedFrame
import mr.supnum.muacscan.core.data.PinHasher
import mr.supnum.muacscan.core.image.YuvConverter
import mr.supnum.muacscan.core.io.SessionArchive
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.data.KeyManager
import mr.supnum.muacscan.vision.CameraImages
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Research mode (§2.6, T5.6, T5.7). Off by default, protected by a PIN, and only used for a
 * session when the parent gave the SPECIFIC research consent. Each session is stored as one
 * ZIP (SessionArchive) encrypted with the Keystore key; export decrypts into a share-able ZIP.
 */
class ResearchStore(private val context: Context, private val keys: KeyManager) {
    private val prefs = context.getSharedPreferences("muac_research", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "research").apply { mkdirs() }
    private val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }

    val hasPin: Boolean get() = prefs.getString(PIN, null) != null
    val enabled: Boolean get() = prefs.getBoolean(ENABLED, false) && hasPin

    fun setPin(pin: String) = prefs.edit { putString(PIN, PinHasher.hash(pin)) }
    fun checkPin(pin: String): Boolean = prefs.getString(PIN, null)?.let { PinHasher.verify(pin, it) } ?: false

    /** Turning the mode on or off requires the PIN. */
    fun setEnabled(on: Boolean, pin: String): Boolean {
        if (!checkPin(pin)) return false
        prefs.edit { putBoolean(ENABLED, on) }
        return true
    }

    fun sessionCount(): Int = dir.listFiles { f -> f.name.endsWith(SUFFIX) }?.size ?: 0

    /** Builds and stores one encrypted session. Returns its id. */
    fun save(sessionId: String, frames: List<CapturedFrame>, mode: MeasurementMode, metadata: Map<String, Any?>): String {
        val archiveFrames = frames.mapIndexed { i, f -> toArchiveFrame(i, f) }
        val meta = linkedMapOf<String, Any?>(
            "session_id" to sessionId,
            "app_version" to BuildConfig.VERSION_NAME,
            "mode" to mode.name,
        )
        meta.putAll(metadata)
        val zip = ByteArrayOutputStream().also { SessionArchive.write(it, meta, archiveFrames) }.toByteArray()
        File(dir, sessionId + SUFFIX).writeBytes(keys.encrypt(zip))
        return sessionId
    }

    /** Re-writes the stored session with updated metadata (e.g. the tape MUAC entered later). */
    fun updateMetadata(sessionId: String, frames: List<CapturedFrame>, mode: MeasurementMode, metadata: Map<String, Any?>) {
        save(sessionId, frames, mode, metadata)
    }

    /**
     * Decrypts the selected (or all) sessions into one ZIP of session ZIPs in the cache folder,
     * ready for the share sheet. Requires the PIN. Previous exports are deleted first.
     */
    fun export(pin: String, only: String? = null): File? {
        if (!checkPin(pin)) return null
        exportDir.listFiles()?.forEach { it.delete() }
        val files = dir.listFiles { f -> f.name.endsWith(SUFFIX) && (only == null || f.name == only + SUFFIX) }?.sortedBy { it.name } ?: return null
        if (files.isEmpty()) return null
        val out = File(exportDir, if (only != null) "session_$only.zip" else "sessions_muac_${System.currentTimeMillis()}.zip")
        ZipOutputStream(out.outputStream()).use { z ->
            for (f in files) {
                z.putNextEntry(ZipEntry(f.name.removeSuffix(SUFFIX) + ".zip"))
                z.write(keys.decrypt(f.readBytes()))
                z.closeEntry()
            }
        }
        return out
    }

    /** Removes decrypted exports (called when the research screen opens and after sharing). */
    fun clearExports() {
        exportDir.listFiles()?.forEach { it.delete() }
    }

    private fun toArchiveFrame(i: Int, f: CapturedFrame): SessionArchive.Frame {
        val s = f.snapshot
        val jpeg = if (s.hasImage) {
            val bmp = CameraImages.toBitmap(YuvConverter.toArgb(s.y!!, s.u!!, s.v!!, s.imageWidth, s.imageHeight))
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it); bmp.recycle() }.toByteArray()
        } else null
        val e = f.evaluation
        return SessionArchive.Frame(
            index = i, timestampMs = s.timestampMs, jpeg = jpeg, imageWidth = s.imageWidth, imageHeight = s.imageHeight,
            intrinsics = s.intrinsics, pose = s.pose, thetaRad = f.thetaRad.takeIf { it.isFinite() },
            shoulder = f.shoulder, elbow = f.elbow, wrist = f.wrist,
            depthWidth = s.depth?.width ?: 0, depthHeight = s.depth?.height ?: 0,
            depthMm = s.depth?.depthMm, confidence = s.depth?.confidence,
            extra = linkedMapOf(
                "z_surface_live_mm" to e.zSurfaceMm,
                "obliquity_deg" to e.input.obliquityDeg,
                "blur_variance" to e.input.blurVariance,
                "brightness" to e.input.brightness,
                "sleeve_fraction" to e.input.sleeveFraction,
            ),
        )
    }

    private companion object {
        const val PIN = "pin_hash"
        const val ENABLED = "enabled"
        const val SUFFIX = ".zip.enc"
        const val JPEG_QUALITY = 92
    }
}
