import Foundation
import CoreGraphics
import UIKit
import MuacCore

#if canImport(MediaPipeTasksVision)
import MediaPipeTasksVision

/// Sleeve check: MediaPipe multiclass selfie segmenter, fraction of "clothes" pixels among skin + clothes in a band of
/// +/- sleeveBandHalfHeightMm around M. `arm` must be expressed in pixels of `image` (upright, downsampled).
/// MediaPipe comes from CocoaPods (ios/Podfile). API names to verify against the installed MediaPipeTasksVision version.
final class SleeveDetector {
    private let segmenter: ImageSegmenter
    private let config: MeasurementConfig.Quality
    private(set) var lastHistogram: [Int]?

    init?(config: MeasurementConfig.Quality) {
        self.config = config
        guard let path = Bundle.main.path(forResource: "selfie_multiclass_256x256", ofType: "tflite") else { return nil }
        let options = ImageSegmenterOptions()
        options.baseOptions.modelAssetPath = path
        options.runningMode = .image
        options.shouldOutputCategoryMask = true
        options.shouldOutputConfidenceMasks = false
        guard let s = try? ImageSegmenter(options: options) else { return nil }
        segmenter = s
    }

    func clothesFraction(image: CGImage, arm: ArmFrame, pxPerMm: Double, armHalfWidthPx: Double) -> Double? {
        let ui = UIImage(cgImage: image)
        guard let mp = try? MPImage(uiImage: ui), let result = try? segmenter.segment(image: mp),
              let mask = result.categoryMask else { return nil }
        let pointer: UnsafePointer<UInt8>? = mask.uint8Data   // optional or not, depending on the MediaPipe version
        guard let data = pointer else { return nil }
        let count = mask.width * mask.height
        let classes = (0..<count).map { Int(data[$0]) }
        lastHistogram = SleeveAnalyzer.classHistogram(
            classMap: classes, mapWidth: mask.width, mapHeight: mask.height, imageWidth: image.width, imageHeight: image.height,
            arm: arm, halfHeightPx: config.sleeveBandHalfHeightMm * pxPerMm, halfWidthPx: armHalfWidthPx)
        return SleeveAnalyzer.clothesFraction(
            classMap: classes, mapWidth: mask.width, mapHeight: mask.height, imageWidth: image.width, imageHeight: image.height,
            arm: arm, halfHeightPx: config.sleeveBandHalfHeightMm * pxPerMm, halfWidthPx: armHalfWidthPx,
            skinClass: config.skinClassId, clothesClass: config.clothesClassId)
    }
}
#else
/// Without MediaPipe (pod not installed) the sleeve can never be measured: the quality checker treats "unknown" as a
/// failed check, so capture never starts. This is deliberate (never assume a value is fine); install the pod.
final class SleeveDetector {
    private(set) var lastHistogram: [Int]?
    init?(config: MeasurementConfig.Quality) { return nil }
    func clothesFraction(image: CGImage, arm: ArmFrame, pxPerMm: Double, armHalfWidthPx: Double) -> Double? { nil }
}
#endif
