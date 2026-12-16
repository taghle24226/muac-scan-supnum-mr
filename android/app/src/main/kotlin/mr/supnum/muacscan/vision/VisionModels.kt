package mr.supnum.muacscan.vision

import android.content.Context
import android.graphics.Bitmap
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.models.ModelCatalog
import mr.supnum.muacscan.core.models.ModelDescriptor
import mr.supnum.muacscan.core.models.ModelRole
import mr.supnum.muacscan.core.models.ModelSelection
import mr.supnum.muacscan.core.models.Platform

/**
 * Interchangeable vision models. The measurement engine (core) only sees landmarks, masks and a
 * clothes fraction; which model produced them is chosen here. The normal flow always uses
 * [VisionModels.reference]; other models are only reachable from the team diagnostic screen,
 * and only once their weights are bundled with a confirmed licence.
 */
interface PoseEstimator : AutoCloseable {
    val descriptor: ModelDescriptor

    /** Left shoulder, elbow, wrist in pixels of [bitmap]; null if no person. Detector latency included. */
    fun detect(bitmap: Bitmap): ArmLandmarks?
}

/** Arm mask of one keyframe (full-resolution CPU image, sensor orientation). */
interface ArmSegmenter : FrameSegmenter, AutoCloseable {
    val descriptor: ModelDescriptor
}

/** Fraction of clothes over skin + clothes in a band around M. */
interface ClothingDetector : AutoCloseable {
    val descriptor: ModelDescriptor
    val lastHistogram: IntArray?
    val lastMaskSize: String?
    fun clothesFraction(bitmap: Bitmap, arm: ArmFrame, pxPerMm: Double, armHalfWidthPx: Double): Double?
}

/** Thrown when a catalogued model cannot run in this build (licence pending, weights not bundled, other platform). */
class ModelUnavailableException(val descriptor: ModelDescriptor?, reason: String) : IllegalStateException(reason)

object VisionModels {
    val reference: ModelSelection = ModelCatalog.reference(Platform.ANDROID)

    /** Why [d] cannot be instantiated on Android today, or null if it can. */
    fun unavailableReason(d: ModelDescriptor): String? = when {
        Platform.ANDROID !in d.platforms -> "not available on Android"
        !d.runnable -> "status ${d.status}: ${d.licence}"
        else -> null
    }

    private fun check(id: String, role: ModelRole): ModelDescriptor {
        val d = ModelCatalog.byId(id) ?: throw ModelUnavailableException(null, "unknown model $id")
        require(d.role == role) { "$id is not a $role model" }
        unavailableReason(d)?.let { throw ModelUnavailableException(d, it) }
        return d
    }

    fun pose(context: Context, id: String, config: MeasurementConfig.Guidance): PoseEstimator {
        check(id, ModelRole.POSE)
        return when (id) {
            ModelCatalog.BLAZEPOSE_FULL -> PoseDetector.image(context, config)
            else -> throw ModelUnavailableException(ModelCatalog.byId(id), "no Android implementation for $id")
        }
    }

    fun armSegmenter(context: Context, id: String, config: MeasurementConfig): ArmSegmenter {
        check(id, ModelRole.ARM_SEGMENTATION)
        return when (id) {
            ModelCatalog.MOBILE_SAM -> MobileSamSegmenter(context, config)
            else -> throw ModelUnavailableException(ModelCatalog.byId(id), "no Android implementation for $id")
        }
    }

    fun clothing(context: Context, id: String, config: MeasurementConfig.Quality): ClothingDetector {
        check(id, ModelRole.CLOTHING)
        return when (id) {
            ModelCatalog.SELFIE_MULTICLASS -> SleeveDetector(context, config)
            else -> throw ModelUnavailableException(ModelCatalog.byId(id), "no Android implementation for $id")
        }
    }
}
