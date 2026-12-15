import Foundation
import ARKit
import SwiftUI
import RealityKit
import MuacCore

/// What the phone can do, from ARKit. Depth needs a LiDAR scanner (iPhone Pro models); other iPhones use the card mode.
enum ArSupport {
    static var worldTrackingSupported: Bool { ARWorldTrackingConfiguration.isSupported }
    static var depthSupported: Bool {
        ARWorldTrackingConfiguration.supportsFrameSemantics(.sceneDepth)
    }
}

/// Owns the ARSession and forwards every frame. Frames arrive on the main queue (ARKit default).
final class ArSessionController: NSObject, ARSessionDelegate, ObservableObject {
    let session = ARSession()
    var onFrame: ((ARFrame) -> Void)?
    @Published private(set) var status: String?

    override init() {
        super.init()
        session.delegate = self
    }

    func start(withDepth: Bool) {
        let c = ARWorldTrackingConfiguration()
        c.isAutoFocusEnabled = true
        if withDepth && ArSupport.depthSupported { c.frameSemantics = [.sceneDepth, .smoothedSceneDepth] }
        // Highest-resolution video format whose image is at least minCpuImageWidthPx wide, else the largest.
        let formats = ARWorldTrackingConfiguration.supportedVideoFormats
        let wanted = MeasurementConfig.default.capture.minCpuImageWidthPx
        if let f = formats.filter({ Int($0.imageResolution.width) >= wanted }).min(by: { $0.imageResolution.width < $1.imageResolution.width })
            ?? formats.max(by: { $0.imageResolution.width < $1.imageResolution.width }) {
            c.videoFormat = f
        }
        session.run(c, options: [.resetTracking, .removeExistingAnchors])
    }

    func pause() { session.pause() }

    func session(_ session: ARSession, didUpdate frame: ARFrame) { onFrame?(frame) }
    func session(_ session: ARSession, didFailWithError error: Error) { status = error.localizedDescription }
}

/// Camera preview (RealityKit ARView bound to the session), portrait, no scene content.
struct ArCameraView: UIViewRepresentable {
    let controller: ArSessionController

    func makeUIView(context: Context) -> ARView {
        let v = ARView(frame: .zero, cameraMode: .ar, automaticallyConfigureSession: false)
        v.session = controller.session
        v.renderOptions = [.disableMotionBlur, .disableDepthOfField, .disableHDR, .disableFaceMesh, .disablePersonOcclusion]
        return v
    }

    func updateUIView(_ uiView: ARView, context: Context) {}
}

extension ARFrame {
    /// Sensor pixels to view points (portrait): through ARKit's display transform.
    func toView(_ p: Point2, viewSize: CGSize) -> CGPoint {
        let w = camera.imageResolution.width, h = camera.imageResolution.height
        let t = displayTransform(for: .portrait, viewportSize: viewSize)
        let n = CGPoint(x: p.x / w, y: p.y / h).applying(t)
        return CGPoint(x: n.x * viewSize.width, y: n.y * viewSize.height)
    }

    /// View points (portrait) to sensor pixels: inverse of `toView` (Android ArFrameData.viewToImage).
    func toSensor(_ p: CGPoint, viewSize: CGSize) -> Point2 {
        let t = displayTransform(for: .portrait, viewportSize: viewSize).inverted()
        let n = CGPoint(x: p.x / viewSize.width, y: p.y / viewSize.height).applying(t)
        return Point2(Double(n.x) * Double(camera.imageResolution.width), Double(n.y) * Double(camera.imageResolution.height))
    }
}
