package mr.supnum.muacscan.vision

import android.content.Context

/** Model files bundled in assets/models (T3.1). Never downloaded at run time (§0 rule 2). */
object ModelAssets {
    const val DIR = "models"
    const val POSE = "$DIR/pose_landmarker_lite.task"
    const val SELFIE_MULTICLASS = "$DIR/selfie_multiclass_256x256.tflite"
    const val SAM_ENCODER = "$DIR/mobile_sam_encoder.onnx"
    const val SAM_DECODER = "$DIR/mobile_sam_decoder.onnx"

    fun readBytes(context: Context, path: String): ByteArray = context.assets.open(path).use { it.readBytes() }
}
