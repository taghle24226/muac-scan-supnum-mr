package mr.supnum.muacscan.core.models

/**
 * Catalogue of the vision models the app knows (references and candidates). Pure data, shared by
 * the measurement flow (which always uses [ModelCatalog.REFERENCE]) and the team diagnostic screen.
 * Mirrored in ios/MuacCore/Sources/MuacCore/ModelCatalog.swift (checked by research/scripts/check_model_catalog.py).
 *
 * Rules (decisions of 16/12/2026, docs/pre_anthrovision/MODEL_SELECTION_REPORT.md):
 * - no model is validated on children;
 * - a model is replaced only after an objective comparison on the same authorised images;
 * - no weights are downloaded or bundled while their licence is not confirmed.
 */
enum class ModelRole { POSE, ARM_SEGMENTATION, CLOTHING }

enum class ModelStatus {
    /** Bundled, used by the normal flow. Not validated on children. */
    REFERENCE,

    /** Candidate whose weights licence is not stated by its authors: nothing downloaded until M5 confirms. */
    CANDIDATE_LICENCE_PENDING,

    /** Candidate whose licence forbids our use as published (e.g. non-commercial): needs written permission. */
    CANDIDATE_LICENCE_BLOCKED,

    /** Placeholder for a model that does not exist yet (to be trained on authorised paediatric data). */
    PLANNED,
}

enum class Platform { ANDROID, IOS }

data class ModelDescriptor(
    val id: String,
    val role: ModelRole,
    val displayName: String,
    val version: String,
    val platforms: Set<Platform>,
    val status: ModelStatus,
    val licence: String,
    /** Files the implementation needs (bundled assets for references; expected names for candidates). */
    val files: List<String>,
    val source: String,
    val note: String = "",
) {
    /** Only bundled references can run today; candidates stay listed but disabled. */
    val runnable: Boolean get() = status == ModelStatus.REFERENCE
}

/** Which model fills each role. */
data class ModelSelection(val pose: String, val armSegmentation: String, val clothing: String) {
    fun idFor(role: ModelRole) = when (role) {
        ModelRole.POSE -> pose
        ModelRole.ARM_SEGMENTATION -> armSegmentation
        ModelRole.CLOTHING -> clothing
    }
}

object ModelCatalog {
    const val BLAZEPOSE_FULL = "blazepose_full"
    const val APPLE_VISION_BODY = "apple_vision_body_pose"
    const val RTMPOSE_S = "rtmpose_s_body8_256x192"
    const val RTMPOSE_M = "rtmpose_m_body8_256x192"
    const val RTMPOSE_L = "rtmpose_l_body8_256x192"
    const val MOBILE_SAM = "mobilesam_fp16"
    const val EDGE_SAM = "edgesam"
    const val PEDIATRIC_ARM_SEG = "pediatric_arm_segmenter"
    const val SELFIE_MULTICLASS = "mediapipe_selfie_multiclass_256"
    const val PEDIATRIC_CLOTHING = "pediatric_clothing_detector"

    private val both = setOf(Platform.ANDROID, Platform.IOS)
    private const val RTM_URL = "https://github.com/open-mmlab/mmpose/tree/main/configs/body_2d_keypoint/rtmpose/body8"
    private const val RTM_NOTE = "Top-down: needs a person detector; code Apache 2.0, weights licence not stated (M5 checking)"

    val ALL: List<ModelDescriptor> = listOf(
        ModelDescriptor(BLAZEPOSE_FULL, ModelRole.POSE, "BlazePose Full (MediaPipe Pose Landmarker)", "pose_landmarker_full.task 2023-04-28, Tasks 1.2.3",
            setOf(Platform.ANDROID), ModelStatus.REFERENCE, "Apache-2.0", listOf("pose_landmarker_full.task"),
            "https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker", "Landmarks 11 (left shoulder), 13 (left elbow)"),
        ModelDescriptor(APPLE_VISION_BODY, ModelRole.POSE, "Apple Vision VNDetectHumanBodyPoseRequest", "iOS system framework",
            setOf(Platform.IOS), ModelStatus.REFERENCE, "Apple SDK (system)", emptyList(),
            "https://developer.apple.com/documentation/vision/vndetecthumanbodyposerequest", "No file: part of iOS"),
        ModelDescriptor(RTMPOSE_S, ModelRole.POSE, "RTMPose-s Body8", "rtmpose-s_simcc-body7_pt-body7_420e-256x192-acd4a1ef_20230504",
            both, ModelStatus.CANDIDATE_LICENCE_PENDING, "code Apache-2.0; weights not stated", listOf("rtmpose_s.onnx", "person_detector.onnx"), RTM_URL, RTM_NOTE),
        ModelDescriptor(RTMPOSE_M, ModelRole.POSE, "RTMPose-m Body8 (priority candidate)", "rtmpose-m_simcc-body7_pt-body7_420e-256x192-e48f03d0_20230504",
            both, ModelStatus.CANDIDATE_LICENCE_PENDING, "code Apache-2.0; weights not stated", listOf("rtmpose_m.onnx", "person_detector.onnx"), RTM_URL, RTM_NOTE),
        ModelDescriptor(RTMPOSE_L, ModelRole.POSE, "RTMPose-l Body8", "rtmpose-l_simcc-body7_pt-body7_420e-256x192-4dba18fc_20230504",
            both, ModelStatus.CANDIDATE_LICENCE_PENDING, "code Apache-2.0; weights not stated", listOf("rtmpose_l.onnx", "person_detector.onnx"), RTM_URL, RTM_NOTE),
        ModelDescriptor(MOBILE_SAM, ModelRole.ARM_SEGMENTATION, "MobileSAM (TinyViT encoder + SAM decoder)", "ONNX fp16, exported by research/scripts/export_mobilesam_onnx.py",
            both, ModelStatus.REFERENCE, "Apache-2.0", listOf("mobile_sam_encoder.onnx", "mobile_sam_decoder.onnx"),
            "https://github.com/ChaoningZhang/MobileSAM", "iOS: needs ONNX Runtime (pod not installable on 16/12/2026)"),
        ModelDescriptor(EDGE_SAM, ModelRole.ARM_SEGMENTATION, "EdgeSAM", "edge_sam_encoder/decoder (ONNX, Core ML)",
            both, ModelStatus.CANDIDATE_LICENCE_BLOCKED, "S-Lab License 1.0 (non-commercial without the authors' permission)",
            listOf("edge_sam_encoder.onnx", "edge_sam_decoder.onnx"), "https://github.com/chongzhou96/EdgeSAM",
            "Blocked by the licence rule; benchmark only with written permission"),
        ModelDescriptor(PEDIATRIC_ARM_SEG, ModelRole.ARM_SEGMENTATION, "Paediatric arm segmenter (to train)", "-",
            both, ModelStatus.PLANNED, "to define (own weights)", listOf("pediatric_arm_seg.onnx"), "research/training",
            "DeepLabV3 MobileNetV3 / PP-LiteSeg on authorised data only"),
        ModelDescriptor(SELFIE_MULTICLASS, ModelRole.CLOTHING, "MediaPipe Selfie Multiclass 256x256", "selfie_multiclass_256x256.tflite float32",
            both, ModelStatus.REFERENCE, "Apache-2.0", listOf("selfie_multiclass_256x256.tflite"),
            "https://ai.google.dev/edge/mediapipe/solutions/vision/image_segmenter", "Classes 2 (body skin) and 4 (clothes)"),
        ModelDescriptor(PEDIATRIC_CLOTHING, ModelRole.CLOTHING, "Paediatric clothing detector (to train)", "-",
            both, ModelStatus.PLANNED, "to define (own weights)", listOf("pediatric_clothing.onnx"), "research/training", ""),
    )

    /** The stable configuration of the normal measurement flow on each platform. */
    fun reference(platform: Platform) = ModelSelection(
        pose = if (platform == Platform.ANDROID) BLAZEPOSE_FULL else APPLE_VISION_BODY,
        armSegmentation = MOBILE_SAM,
        clothing = SELFIE_MULTICLASS,
    )

    fun byId(id: String): ModelDescriptor? = ALL.firstOrNull { it.id == id }

    fun forRole(role: ModelRole, platform: Platform): List<ModelDescriptor> =
        ALL.filter { it.role == role && platform in it.platforms }
}
