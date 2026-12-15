import Foundation

/// Catalogue of the vision models (references and candidates). Port of
/// android/core/.../models/ModelCatalog.kt; ids, roles, statuses and platforms must stay identical
/// (checked by research/scripts/check_model_catalog.py). The normal measurement flow always uses
/// `ModelCatalog.reference(.ios)`. No model is validated on children.
public enum ModelRole: String, CaseIterable, Sendable { case pose = "POSE", armSegmentation = "ARM_SEGMENTATION", clothing = "CLOTHING" }

public enum ModelStatus: String, Sendable {
    /// Bundled, used by the normal flow. Not validated on children.
    case reference = "REFERENCE"
    /// Weights licence not stated by the authors: nothing downloaded until M5 confirms.
    case candidateLicencePending = "CANDIDATE_LICENCE_PENDING"
    /// Licence forbids our use as published (non-commercial): needs written permission.
    case candidateLicenceBlocked = "CANDIDATE_LICENCE_BLOCKED"
    /// Model to train on authorised paediatric data.
    case planned = "PLANNED"
}

public enum ModelPlatform: String, CaseIterable, Sendable { case android = "ANDROID", ios = "IOS" }

public struct ModelDescriptor: Sendable, Identifiable {
    public let id: String
    public let role: ModelRole
    public let displayName: String
    public let version: String
    public let platforms: Set<ModelPlatform>
    public let status: ModelStatus
    public let licence: String
    public let files: [String]
    public let source: String
    public let note: String
    public var runnable: Bool { status == .reference }
}

public struct ModelSelection: Sendable, Equatable {
    public var pose: String
    public var armSegmentation: String
    public var clothing: String
    public func id(for role: ModelRole) -> String {
        switch role {
        case .pose: return pose
        case .armSegmentation: return armSegmentation
        case .clothing: return clothing
        }
    }
}

public enum ModelCatalog {
    public static let blazePoseFull = "blazepose_full"
    public static let appleVisionBody = "apple_vision_body_pose"
    public static let rtmPoseS = "rtmpose_s_body8_256x192"
    public static let rtmPoseM = "rtmpose_m_body8_256x192"
    public static let rtmPoseL = "rtmpose_l_body8_256x192"
    public static let mobileSam = "mobilesam_fp16"
    public static let edgeSam = "edgesam"
    public static let pediatricArmSeg = "pediatric_arm_segmenter"
    public static let selfieMulticlass = "mediapipe_selfie_multiclass_256"
    public static let pediatricClothing = "pediatric_clothing_detector"

    private static let both: Set<ModelPlatform> = [.android, .ios]
    private static let rtmURL = "https://github.com/open-mmlab/mmpose/tree/main/configs/body_2d_keypoint/rtmpose/body8"
    private static let rtmNote = "Top-down: needs a person detector; code Apache 2.0, weights licence not stated (M5 checking)"

    public static let all: [ModelDescriptor] = [
        ModelDescriptor(id: blazePoseFull, role: .pose, displayName: "BlazePose Full (MediaPipe Pose Landmarker)",
                        version: "pose_landmarker_full.task 2023-04-28, Tasks 1.2.3", platforms: [.android], status: .reference,
                        licence: "Apache-2.0", files: ["pose_landmarker_full.task"],
                        source: "https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker", note: "Landmarks 11 (left shoulder), 13 (left elbow)"),
        ModelDescriptor(id: appleVisionBody, role: .pose, displayName: "Apple Vision VNDetectHumanBodyPoseRequest",
                        version: "iOS system framework", platforms: [.ios], status: .reference, licence: "Apple SDK (system)", files: [],
                        source: "https://developer.apple.com/documentation/vision/vndetecthumanbodyposerequest", note: "No file: part of iOS"),
        ModelDescriptor(id: rtmPoseS, role: .pose, displayName: "RTMPose-s Body8", version: "rtmpose-s_simcc-body7_pt-body7_420e-256x192-acd4a1ef_20230504",
                        platforms: both, status: .candidateLicencePending, licence: "code Apache-2.0; weights not stated",
                        files: ["rtmpose_s.onnx", "person_detector.onnx"], source: rtmURL, note: rtmNote),
        ModelDescriptor(id: rtmPoseM, role: .pose, displayName: "RTMPose-m Body8 (priority candidate)", version: "rtmpose-m_simcc-body7_pt-body7_420e-256x192-e48f03d0_20230504",
                        platforms: both, status: .candidateLicencePending, licence: "code Apache-2.0; weights not stated",
                        files: ["rtmpose_m.onnx", "person_detector.onnx"], source: rtmURL, note: rtmNote),
        ModelDescriptor(id: rtmPoseL, role: .pose, displayName: "RTMPose-l Body8", version: "rtmpose-l_simcc-body7_pt-body7_420e-256x192-4dba18fc_20230504",
                        platforms: both, status: .candidateLicencePending, licence: "code Apache-2.0; weights not stated",
                        files: ["rtmpose_l.onnx", "person_detector.onnx"], source: rtmURL, note: rtmNote),
        ModelDescriptor(id: mobileSam, role: .armSegmentation, displayName: "MobileSAM (TinyViT encoder + SAM decoder)",
                        version: "ONNX fp16, exported by research/scripts/export_mobilesam_onnx.py", platforms: both, status: .reference,
                        licence: "Apache-2.0", files: ["mobile_sam_encoder.onnx", "mobile_sam_decoder.onnx"],
                        source: "https://github.com/ChaoningZhang/MobileSAM", note: "iOS: needs ONNX Runtime (pod not installable on 16/12/2026)"),
        ModelDescriptor(id: edgeSam, role: .armSegmentation, displayName: "EdgeSAM", version: "edge_sam_encoder/decoder (ONNX, Core ML)",
                        platforms: both, status: .candidateLicenceBlocked, licence: "S-Lab License 1.0 (non-commercial without the authors' permission)",
                        files: ["edge_sam_encoder.onnx", "edge_sam_decoder.onnx"], source: "https://github.com/chongzhou96/EdgeSAM",
                        note: "Blocked by the licence rule; benchmark only with written permission"),
        ModelDescriptor(id: pediatricArmSeg, role: .armSegmentation, displayName: "Paediatric arm segmenter (to train)", version: "-",
                        platforms: both, status: .planned, licence: "to define (own weights)", files: ["pediatric_arm_seg.onnx"],
                        source: "research/training", note: "DeepLabV3 MobileNetV3 / PP-LiteSeg on authorised data only"),
        ModelDescriptor(id: selfieMulticlass, role: .clothing, displayName: "MediaPipe Selfie Multiclass 256x256",
                        version: "selfie_multiclass_256x256.tflite float32", platforms: both, status: .reference, licence: "Apache-2.0",
                        files: ["selfie_multiclass_256x256.tflite"], source: "https://ai.google.dev/edge/mediapipe/solutions/vision/image_segmenter",
                        note: "Classes 2 (body skin) and 4 (clothes)"),
        ModelDescriptor(id: pediatricClothing, role: .clothing, displayName: "Paediatric clothing detector (to train)", version: "-",
                        platforms: both, status: .planned, licence: "to define (own weights)", files: ["pediatric_clothing.onnx"],
                        source: "research/training", note: ""),
    ]

    public static func reference(_ platform: ModelPlatform) -> ModelSelection {
        ModelSelection(pose: platform == .android ? blazePoseFull : appleVisionBody, armSegmentation: mobileSam, clothing: selfieMulticlass)
    }

    public static func byId(_ id: String) -> ModelDescriptor? { all.first { $0.id == id } }

    public static func forRole(_ role: ModelRole, platform: ModelPlatform) -> [ModelDescriptor] {
        all.filter { $0.role == role && $0.platforms.contains(platform) }
    }
}
