import Foundation
import Vision
import CoreVideo
import MuacCore

/// Left shoulder, elbow and wrist of the child in SENSOR pixels, plus the right shoulder and elbow (only used to tell the
/// agent that the wrong arm is shown). Confidence stands for MediaPipe's "visibility".
struct ArmLandmarks {
    var shoulder: Landmark
    var elbow: Landmark
    var wrist: Landmark
    var rightShoulder: Landmark?
    var rightElbow: Landmark?
}

/// Body pose from Apple's Vision framework (no model file, on device, no network). The Android app uses MediaPipe Pose;
/// Vision gives the same joints for this purpose. Risk to check on children: like MediaPipe, Vision is mostly trained on
/// adults (ios/README.md, "Points a valider").
final class PoseDetector {
    func detect(_ buffer: CVPixelBuffer) -> ArmLandmarks? {
        let request = VNDetectHumanBodyPoseRequest()
        // The sensor image is landscape-right; the phone is held in portrait, so the person is upright after .right.
        let handler = VNImageRequestHandler(cvPixelBuffer: buffer, orientation: .right, options: [:])
        do { try handler.perform([request]) } catch { return nil }
        guard let obs = request.results?.first else { return nil }
        let w = CVPixelBufferGetWidth(buffer), h = CVPixelBufferGetHeight(buffer)
        func lm(_ name: VNHumanBodyPoseObservation.JointName) -> Landmark? {
            guard let p = try? obs.recognizedPoint(name) else { return nil }
            return Landmark(point: CameraGeometry.visionToSensor(nx: Double(p.location.x), ny: Double(p.location.y),
                                                                 sensorWidth: w, sensorHeight: h),
                            visibility: Double(p.confidence))
        }
        guard let s = lm(.leftShoulder), let e = lm(.leftElbow) else { return nil }
        return ArmLandmarks(shoulder: s, elbow: e, wrist: lm(.leftWrist) ?? e,
                            rightShoulder: lm(.rightShoulder), rightElbow: lm(.rightElbow))
    }
}
