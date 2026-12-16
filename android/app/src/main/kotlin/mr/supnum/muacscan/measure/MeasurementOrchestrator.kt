package mr.supnum.muacscan.measure

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mr.supnum.muacscan.capture.CapturedFrame
import mr.supnum.muacscan.capture.StandaloneCapture
import mr.supnum.muacscan.core.card.StandaloneAruco
import mr.supnum.muacscan.core.geometry.ArmFrameResult
import mr.supnum.muacscan.core.geometry.ArmGeometry
import mr.supnum.muacscan.core.geometry.WidthEstimator
import mr.supnum.muacscan.core.pipeline.StandaloneMeasurement
import mr.supnum.muacscan.core.card.ArucoDetector
import mr.supnum.muacscan.core.card.CardScale
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.image.YuvConverter
import mr.supnum.muacscan.core.model.KeyFrame
import mr.supnum.muacscan.core.model.MeasurementMode
import mr.supnum.muacscan.core.model.MeasurementResult
import mr.supnum.muacscan.core.model.QualityFlags
import mr.supnum.muacscan.core.model.RejectionReason
import mr.supnum.muacscan.core.pipeline.KeyframeDiagnostics
import mr.supnum.muacscan.core.pipeline.KeyframeMeasurer
import mr.supnum.muacscan.core.pipeline.KeyframeSubset
import mr.supnum.muacscan.core.pipeline.MeasurementPipeline
import mr.supnum.muacscan.vision.FrameSegmenter
import kotlin.coroutines.coroutineContext

/** Time spent in each stage (ms), logged and stored (T5.1). */
data class Timings(var conversionMs: Long = 0, var segmentationMs: Long = 0, var widthMs: Long = 0, var fitMs: Long = 0, var totalMs: Long = 0)

data class MeasurementOutcome(
    val result: MeasurementResult,
    val timings: Timings,
    /** Per captured frame (same order as the input), null when the frame was not processed. */
    val diagnostics: List<KeyframeDiagnostics?>,
)

/**
 * Keyframes → MobileSAM masks → widths → [KeyFrame]s → [MeasurementPipeline] (T5.1), on
 * Dispatchers.Default. Budget (§3, < 3 s): the [MeasurementConfig.Capture.reducedKeyframes] most
 * spread keyframes are processed first; the others only while the time budget allows. So a slow
 * phone automatically falls back to 6 keyframes, a fast one uses all of them.
 */
class MeasurementOrchestrator(
    private val segmenter: () -> FrameSegmenter,
    private val config: MeasurementConfig = MeasurementConfig.DEFAULT,
) {
    private val measurer = KeyframeMeasurer(config)
    private val pipeline = MeasurementPipeline(config)
    private val aruco = ArucoDetector(config.card)

    suspend fun measure(frames: List<CapturedFrame>, mode: MeasurementMode): MeasurementOutcome = withContext(Dispatchers.Default) {
        val t0 = System.nanoTime()
        val timings = Timings()
        val diags = arrayOfNulls<KeyframeDiagnostics>(frames.size)
        val result = try {
            process(frames, mode, timings, diags, t0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            MeasurementResult.Rejected(RejectionReason.INFERENCE_FAILED, e.javaClass.simpleName)
        }
        timings.totalMs = (System.nanoTime() - t0) / 1_000_000
        MeasurementOutcome(result, timings, diags.toList())
    }

    /**
     * EXPERIMENTAL standalone ArUco: MobileSAM on each kept view, one after the other (never two at once), then the
     * multi-view reconstruction. A view whose mask has no clear border at M is dropped (counted in the diagnostics);
     * the geometry then decides if enough views remain. No time budget: every kept view is processed (the number of
     * views is not reduced arbitrarily).
     */
    suspend fun measureStandalone(capture: StandaloneCapture): MeasurementOutcome = withContext(Dispatchers.Default) {
        val t0 = System.nanoTime()
        val timings = Timings()
        val diags = arrayOfNulls<KeyframeDiagnostics>(capture.views.size)
        val result = try {
            val sam = segmenter()
            val widths = WidthEstimator(config.geometry)
            val views = ArrayList<StandaloneAruco.View>()
            for ((i, kv) in capture.views.withIndex()) {
                coroutineContext.ensureActive()
                val arm = (ArmGeometry.frame(kv.shoulder, kv.elbow, kv.payload.height, config.landmarks) as? ArmFrameResult.Ok)?.frame ?: continue
                var t = System.nanoTime()
                val img = kv.payload
                val image = YuvConverter.toArgb(img.y, img.u, img.v, img.width, img.height)
                timings.conversionMs += (System.nanoTime() - t) / 1_000_000
                t = System.nanoTime()
                val seg = sam.segment(image, arm)
                timings.segmentationMs += (System.nanoTime() - t) / 1_000_000
                t = System.nanoTime()
                val v = StandaloneAruco.viewFrom(kv.corners, seg.softMask, arm, widths)
                timings.widthMs += (System.nanoTime() - t) / 1_000_000
                diags[i] = KeyframeDiagnostics(v?.let { it.edgeLeft.distanceTo(it.edgeRight) }, if (v != null) 1 else 0, null, 0, null)
                if (v != null) views += v
            }
            val t = System.nanoTime()
            StandaloneMeasurement.run(views, capture.calibration, config).also { timings.fitMs = (System.nanoTime() - t) / 1_000_000 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "standalone measurement failed", e)
            MeasurementResult.Rejected(RejectionReason.INFERENCE_FAILED, e.javaClass.simpleName)
        }
        timings.totalMs = (System.nanoTime() - t0) / 1_000_000
        MeasurementOutcome(result, timings, diags.toList())
    }

    private suspend fun process(frames: List<CapturedFrame>, mode: MeasurementMode, timings: Timings,
                                diags: Array<KeyframeDiagnostics?>, t0: Long): MeasurementResult {
        val keyframes = ArrayList<KeyFrame>()
        val sam = segmenter()
        val first = KeyframeSubset.select(frames.map { it.thetaRad }, config.capture.reducedKeyframes)
        val order = first + frames.indices.filter { it !in first }
        for ((n, i) in order.withIndex()) {
            coroutineContext.ensureActive()
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000
            if (n >= first.size && n > 0 && elapsedMs + elapsedMs / n > config.capture.processingBudgetMs) {
                Log.i(TAG, "time budget reached after $n keyframes (${elapsedMs} ms)")
                break
            }
            val f = frames[i]
            val arm = f.evaluation.arm ?: continue
            val snap = f.snapshot
            if (!snap.hasImage) continue
            var t = System.nanoTime()
            val image = YuvConverter.toArgb(snap.y!!, snap.u!!, snap.v!!, snap.imageWidth, snap.imageHeight)
            val cardMmPerPx = if (mode == MeasurementMode.CARD) {
                snap.luma()?.let { luma -> aruco.detect(luma, snap.imageWidth, snap.imageHeight).firstOrNull { it.id == config.card.markerId } }
                    ?.let { CardScale.mmPerPx(it, config.card.markerSideMm) }
            } else null
            timings.conversionMs += (System.nanoTime() - t) / 1_000_000
            if (mode == MeasurementMode.CARD && cardMmPerPx == null) {
                diags[i] = KeyframeDiagnostics(null, 0, null, 0, null) // marker hidden on this keyframe
                continue
            }
            t = System.nanoTime()
            val seg = sam.segment(image, arm)
            timings.segmentationMs += (System.nanoTime() - t) / 1_000_000
            t = System.nanoTime()
            val mask = seg.softMask
            val (kf, diag) = measurer.measure(
                mask, arm, snap.intrinsics, f.thetaRad, QualityFlags(), snap.depth, f.evaluation.zSurfaceMm,
                cardMmPerPx,
            )
            timings.widthMs += (System.nanoTime() - t) / 1_000_000
            diags[i] = diag
            if (kf != null) keyframes += kf
        }
        val t = System.nanoTime()
        val result = pipeline.run(keyframes, mode)
        timings.fitMs = (System.nanoTime() - t) / 1_000_000
        return result
    }

    private companion object {
        const val TAG = "MuacScan"
    }
}
