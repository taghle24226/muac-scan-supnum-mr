import Foundation
import CoreImage
import CoreVideo
import CoreGraphics
import ARKit
import MuacCore

/// Conversions between ARKit camera data and the pure-Swift MuacCore types.
///
/// Conventions (to verify on a device, see ios/README.md):
/// - `ARFrame.capturedImage` is the sensor image in landscape-right orientation (W x H, top-left origin). The app is
///   locked to portrait, so the "upright" image is the sensor image rotated 90 degrees clockwise.
/// - MuacCore works in sensor pixels (like ARCore's CPU image). Upright pixel (ux, uy) of an upright image of size
///   (H x W) corresponds to sensor pixel (x, y) = (uy, H - ux).
enum CameraGeometry {
    /// Sensor pixel to upright pixel (portrait).
    static func sensorToUpright(_ p: Point2, sensorHeight: Int) -> Point2 { Point2(Double(sensorHeight) - p.y, p.x) }

    /// Vision normalized point (origin bottom-left, of the image passed with orientation .right) to sensor pixels.
    static func visionToSensor(nx: Double, ny: Double, sensorWidth: Int, sensorHeight: Int) -> Point2 {
        Point2((1 - ny) * Double(sensorWidth), (1 - nx) * Double(sensorHeight))
    }

    /// ARKit camera transform (metres) to a MuacCore Pose (millimetres). ARKit and ARCore camera axes agree:
    /// +X right, +Y up, the camera looks along -Z.
    static func pose(_ t: simd_float4x4) -> Pose {
        let q = simd_quatf(t)
        return Pose(translation: Point3(Double(t.columns.3.x) * 1000, Double(t.columns.3.y) * 1000, Double(t.columns.3.z) * 1000),
                    rotation: Quaternion(x: Double(q.imag.x), y: Double(q.imag.y), z: Double(q.imag.z), w: Double(q.real)))
    }

    static func intrinsics(_ camera: ARCamera) -> Intrinsics {
        let k = camera.intrinsics
        return Intrinsics(fx: Double(k[0][0]), fy: Double(k[1][1]), cx: Double(k[2][0]), cy: Double(k[2][1]),
                          width: Int(camera.imageResolution.width), height: Int(camera.imageResolution.height))
    }

    /// Depth maps from ARKit (LiDAR): Float32 metres to millimetres. Confidence 0/1/2 (low/medium/high) is mapped to
    /// 0/128/255 so only "high" passes the configured minimum confidence (200). Dense = the temporally smoothed map.
    static func depthMap(_ frame: ARFrame) -> DepthMap? {
        guard let raw = frame.sceneDepth else { return nil }
        let w = CVPixelBufferGetWidth(raw.depthMap), h = CVPixelBufferGetHeight(raw.depthMap)
        let depth = millimetres(raw.depthMap)
        var conf = [Int](repeating: 255, count: w * h)
        if let cm = raw.confidenceMap {
            CVPixelBufferLockBaseAddress(cm, .readOnly)
            defer { CVPixelBufferUnlockBaseAddress(cm, .readOnly) }
            let base = CVPixelBufferGetBaseAddress(cm)!.assumingMemoryBound(to: UInt8.self)
            let stride = CVPixelBufferGetBytesPerRow(cm)
            for y in 0..<h { for x in 0..<w { conf[y * w + x] = [0, 128, 255][Int(min(base[y * stride + x], 2))] } }
        }
        var dense: [Int]?
        if let s = frame.smoothedSceneDepth?.depthMap,
           CVPixelBufferGetWidth(s) == w, CVPixelBufferGetHeight(s) == h { dense = millimetres(s) }
        return DepthMap(width: w, height: h, depthMm: depth, confidence: conf, denseMm: dense)
    }

    private static func millimetres(_ buffer: CVPixelBuffer) -> [Int] {
        CVPixelBufferLockBaseAddress(buffer, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
        let w = CVPixelBufferGetWidth(buffer), h = CVPixelBufferGetHeight(buffer)
        let stride = CVPixelBufferGetBytesPerRow(buffer) / MemoryLayout<Float32>.size
        let base = CVPixelBufferGetBaseAddress(buffer)!.assumingMemoryBound(to: Float32.self)
        var out = [Int](repeating: 0, count: w * h)
        for y in 0..<h {
            for x in 0..<w {
                let m = base[y * stride + x]
                out[y * w + x] = m.isFinite && m > 0 ? Int((m * 1000).rounded()) : 0
            }
        }
        return out
    }

    /// Luminance plane of the sensor image (0...255), row-major, sensor orientation.
    static func luma(_ buffer: CVPixelBuffer) -> [Float] {
        CVPixelBufferLockBaseAddress(buffer, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
        let w = CVPixelBufferGetWidthOfPlane(buffer, 0), h = CVPixelBufferGetHeightOfPlane(buffer, 0)
        let stride = CVPixelBufferGetBytesPerRowOfPlane(buffer, 0)
        let base = CVPixelBufferGetBaseAddressOfPlane(buffer, 0)!.assumingMemoryBound(to: UInt8.self)
        var out = [Float](repeating: 0, count: w * h)
        for y in 0..<h { for x in 0..<w { out[y * w + x] = Float(base[y * stride + x]) } }
        return out
    }
}

/// Image conversions that need Core Image (kept off the pure core).
final class ImageConverter {
    private let context = CIContext(options: [.useSoftwareRenderer: false])

    /// Full-resolution JPEG of the sensor image, sensor orientation (research mode only, Android quality 92).
    func jpeg(_ buffer: CVPixelBuffer) -> Data? {
        context.jpegRepresentation(of: CIImage(cvPixelBuffer: buffer), colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!,
                                   options: [kCGImageDestinationLossyCompressionQuality as CIImageRepresentationOption: 0.92])
    }
    private let colorSpace = CGColorSpaceCreateDeviceRGB()

    /// Sensor image resized so its longest side is `target` (MobileSAM input), as 0xAARRGGBB pixels, sensor orientation.
    func resizedArgb(_ buffer: CVPixelBuffer, longestSide target: Int) -> (width: Int, height: Int, pixels: [UInt32])? {
        let ci = CIImage(cvPixelBuffer: buffer)
        guard let full = context.createCGImage(ci, from: ci.extent) else { return nil }
        let (rw, rh) = SamTransforms.resizedSize(width: full.width, height: full.height, target: target)
        return draw(full, width: rw, height: rh)
    }

    /// Upright (portrait) image downsampled by an integer factor, for the sleeve segmenter.
    func upright(_ buffer: CVPixelBuffer, downsample: Int) -> CGImage? {
        let ci = CIImage(cvPixelBuffer: buffer).oriented(.right)
        let scale = 1.0 / CGFloat(max(downsample, 1))
        let scaled = ci.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        return context.createCGImage(scaled, from: scaled.extent)
    }

    private func draw(_ image: CGImage, width: Int, height: Int) -> (width: Int, height: Int, pixels: [UInt32])? {
        var pixels = [UInt32](repeating: 0, count: width * height)
        let info = CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
        let ok: Bool = pixels.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: width, height: height, bitsPerComponent: 8,
                                      bytesPerRow: width * 4, space: colorSpace, bitmapInfo: info) else { return false }
            ctx.interpolationQuality = .high
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return ok ? (width: width, height: height, pixels: pixels) : nil
    }
}
