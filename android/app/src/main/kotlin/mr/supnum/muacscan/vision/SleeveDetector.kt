package mr.supnum.muacscan.vision

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import mr.supnum.muacscan.core.config.MeasurementConfig
import mr.supnum.muacscan.core.geometry.ArmFrame
import mr.supnum.muacscan.core.models.ModelCatalog
import mr.supnum.muacscan.core.quality.SleeveAnalyzer

/**
 * Sleeve check of §5.6 (T3.6): MediaPipe multiclass selfie segmenter, fraction of "clothes"
 * pixels among skin + clothes in a band of ± sleeveBandHalfHeightMm around M.
 * [arm] must be expressed in pixels of [bitmap].
 */
class SleeveDetector(context: Context, private val config: MeasurementConfig.Quality) : ClothingDetector {
    override val descriptor = ModelCatalog.byId(ModelCatalog.SELFIE_MULTICLASS)!!
    private val segmenter = ImageSegmenter.createFromOptions(
        context,
        ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(ModelAssets.SELFIE_MULTICLASS).build())
            .setRunningMode(RunningMode.IMAGE)
            .setOutputCategoryMask(true)
            .setOutputConfidenceMasks(false)
            .build(),
    )

    /** Diagnostics of the last call: pixels per class in the band (0 bg, 1 hair, 2 body skin, 3 face, 4 clothes, 5 other). */
    @Volatile override var lastHistogram: IntArray? = null
    @Volatile override var lastMaskSize: String? = null

    /** @param pxPerMm scale at the arm in [bitmap] pixels (from depth or card). Null if nothing classified. */
    override fun clothesFraction(bitmap: Bitmap, arm: ArmFrame, pxPerMm: Double, armHalfWidthPx: Double): Double? {
        bitmap.toOwnedMPImage().use { mpImage ->
            val result = segmenter.segment(mpImage)
            val categoryMask = result.categoryMask().orElse(null) ?: return null
            categoryMask.use { mask ->
                val buf = ByteBufferExtractor.extract(mask)
                val classes = IntArray(mask.width * mask.height) { buf.get(it).toInt() and 0xFF }
                lastHistogram = SleeveAnalyzer.classHistogram(
                    classes, mask.width, mask.height, bitmap.width, bitmap.height, arm,
                    halfHeightPx = config.sleeveBandHalfHeightMm * pxPerMm, halfWidthPx = armHalfWidthPx,
                )
                lastMaskSize = "${mask.width}x${mask.height}/${bitmap.width}x${bitmap.height}"
                return SleeveAnalyzer.clothesFraction(
                    classes, mask.width, mask.height, bitmap.width, bitmap.height, arm,
                    halfHeightPx = config.sleeveBandHalfHeightMm * pxPerMm,
                    halfWidthPx = armHalfWidthPx,
                    skinClass = config.skinClassId,
                    clothesClass = config.clothesClassId,
                )
            }
        }
    }

    override fun close() = segmenter.close()
}
