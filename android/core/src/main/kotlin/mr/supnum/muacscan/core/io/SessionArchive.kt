package mr.supnum.muacscan.core.io

import mr.supnum.muacscan.core.model.Intrinsics
import mr.supnum.muacscan.core.model.Landmark
import mr.supnum.muacscan.core.model.Pose
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Raw research session (§2.6, T5.6): everything needed to recompute a measurement off the phone
 * (plan B, research/notebooks/03_geometrie.ipynb) and to train the correction.
 *
 * ZIP layout (read by research/scripts/read_session_zip.py):
 * ```
 * session.json                    metadata, child (age, sex), result, tape MUAC, frame list
 * frames/00.jpg                   keyframe, sensor orientation, full resolution
 * frames/00_depth.png             raw depth, 16-bit grey, millimetres (0 = no data)
 * frames/00_confidence.png        raw depth confidence, 16-bit grey, 0–255
 * frames/00.json                  intrinsics, pose (mm, quaternion), θ, landmarks, live estimates
 * ```
 */
object SessionArchive {
    const val FORMAT_VERSION = 1

    /** Fixed ZIP entry time so identical sessions give identical files (tests). */
    private const val ENTRY_TIME = 315532800000L // 1980-01-01

    class Frame(
        val index: Int,
        val timestampMs: Long,
        val jpeg: ByteArray?,
        val imageWidth: Int,
        val imageHeight: Int,
        val intrinsics: Intrinsics,
        val pose: Pose,
        val thetaRad: Double?,
        val shoulder: Landmark?,
        val elbow: Landmark?,
        val wrist: Landmark?,
        val depthWidth: Int = 0,
        val depthHeight: Int = 0,
        val depthMm: IntArray? = null,
        val confidence: IntArray? = null,
        /** Free-form extra values (live Z, obliquity, quality flags…). */
        val extra: Map<String, Any?> = emptyMap(),
    )

    fun write(out: OutputStream, metadata: Map<String, Any?>, frames: List<Frame>) {
        ZipOutputStream(out).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name).apply { time = ENTRY_TIME })
                zip.write(bytes)
                zip.closeEntry()
            }
            val meta = LinkedHashMap<String, Any?>()
            meta["format_version"] = FORMAT_VERSION
            meta.putAll(metadata)
            meta["frames"] = frames.map { "%02d".format(it.index) }
            put("session.json", Json.write(meta).toByteArray())
            for (f in frames) {
                val stem = "frames/%02d".format(f.index)
                f.jpeg?.let { put("$stem.jpg", it) }
                if (f.depthMm != null) put("${stem}_depth.png", Png.gray16(f.depthWidth, f.depthHeight, f.depthMm))
                if (f.confidence != null) put("${stem}_confidence.png", Png.gray16(f.depthWidth, f.depthHeight, f.confidence))
                put("$stem.json", Json.write(frameJson(f)).toByteArray())
            }
        }
    }

    private fun lm(l: Landmark?) = l?.let { mapOf("x" to it.point.x, "y" to it.point.y, "visibility" to it.visibility) }

    private fun frameJson(f: Frame): Map<String, Any?> = linkedMapOf(
        "index" to f.index,
        "timestamp_ms" to f.timestampMs,
        "image_size" to listOf(f.imageWidth, f.imageHeight),
        "depth_size" to if (f.depthMm != null) listOf(f.depthWidth, f.depthHeight) else null,
        "intrinsics" to linkedMapOf(
            "fx" to f.intrinsics.fx, "fy" to f.intrinsics.fy, "cx" to f.intrinsics.cx, "cy" to f.intrinsics.cy,
            "width" to f.intrinsics.width, "height" to f.intrinsics.height,
        ),
        "pose" to linkedMapOf(
            "translation_mm" to listOf(f.pose.translation.x, f.pose.translation.y, f.pose.translation.z),
            "rotation_xyzw" to listOf(f.pose.rotation.x, f.pose.rotation.y, f.pose.rotation.z, f.pose.rotation.w),
            "convention" to "ARCore camera->world, camera looks along -Z, +Y up, sensor image orientation",
        ),
        "theta_rad" to f.thetaRad,
        "landmarks_px" to linkedMapOf("left_shoulder" to lm(f.shoulder), "left_elbow" to lm(f.elbow), "left_wrist" to lm(f.wrist)),
        "extra" to f.extra,
    )
}
