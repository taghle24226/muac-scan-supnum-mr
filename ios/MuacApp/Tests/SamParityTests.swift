import XCTest
import CoreGraphics
import ImageIO
import Darwin
import MuacCore
@testable import MuacScan

/// iOS twin of android/segmentation/.../SamOnnxSegmenterTest.kt: MobileSAM through ONNX Runtime (onnxruntime-objc)
/// must reproduce the PyTorch masks written by research/scripts/export_mobilesam_onnx.py, on the SAME images and with
/// the SAME prompts (SamTransforms.armPrompts) as Android. Thresholds identical to Android: raw IoU > 0.99 (T3.4),
/// cleaned IoU > 0.95 (T3.5). Writes the per-image results to the test log for the cross-platform comparison.
final class SamParityTests: XCTestCase {
    private struct Case: Decodable { let name: String; let width: Int; let height: Int; let shoulder: [Double]; let elbow: [Double] }
    private struct Index: Decodable { let cases: [Case] }

    private var refDir: URL {
        Bundle(for: SamParityTests.self).resourceURL!.appendingPathComponent("sam_reference")
    }

    private func image(_ name: String) throws -> CGImage {
        let url = refDir.appendingPathComponent(name)
        guard let src = CGImageSourceCreateWithURL(url as CFURL, nil), let img = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
            throw XCTSkip("cannot read \(name)")
        }
        return img
    }

    /// Pixels as 0xAARRGGBB, like Android Bitmap.getPixels / BufferedImage.getRGB.
    private func argb(_ img: CGImage) -> [UInt32] {
        let w = img.width, h = img.height
        var px = [UInt32](repeating: 0, count: w * h)
        px.withUnsafeMutableBytes { buf in
            let ctx = CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                                space: CGColorSpaceCreateDeviceRGB(),
                                bitmapInfo: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue)!
            ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
        }
        return px
    }

    private func mask(_ name: String, _ w: Int, _ h: Int) throws -> [Bool] {
        argb(try image(name)).map { (($0 >> 16) & 0xFF) > 127 }
    }

    /// Process memory footprint (what iOS counts against the app), in MB. On the simulator it is the Mac's memory.
    private func footprintMb() -> Double {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let kr = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count) }
        }
        return kr == KERN_SUCCESS ? Double(info.phys_footprint) / 1_048_576 : -1
    }

    private func iou(_ a: [Bool], _ b: [Bool]) -> Double {
        var inter = 0, union = 0
        for i in a.indices { if a[i] && b[i] { inter += 1 }; if a[i] || b[i] { union += 1 } }
        return union == 0 ? 1 : Double(inter) / Double(union)
    }

    func testOnnxRuntimeReproducesPyTorchMasks() throws {
        try XCTSkipUnless(SamSegmenter.runtimeAvailable, "ONNX Runtime not in this build")
        let config = MeasurementConfig.default
        let before = footprintMb()
        let sam = try SamSegmenter(config: config)
        let loaded = footprintMb()
        let index = try JSONDecoder().decode(Index.self, from: Data(contentsOf: refDir.appendingPathComponent("index.json")))
        XCTAssertFalse(index.cases.isEmpty)
        var raw: [Double] = [], clean: [Double] = []
        for c in index.cases {
            let img = try image("\(c.name).png")
            let (w, h) = (img.width, img.height)
            XCTAssertTrue(SamTransforms.resizedSize(width: w, height: h, target: 1024) == (w, h))
            guard case .ok(let arm) = ArmGeometry.frame(shoulder: Landmark(point: Point2(c.shoulder[0], c.shoulder[1]), visibility: 1),
                                                        elbow: Landmark(point: Point2(c.elbow[0], c.elbow[1]), visibility: 1),
                                                        imageHeight: h, config: config.landmarks) else {
                return XCTFail("arm frame \(c.name)")
            }
            let r = try sam.segment(resizedArgb: argb(img), width: w, height: h, arm: arm,
                                    prompts: SamTransforms.armPrompts(arm: arm, config: config.landmarks))
            raw.append(iou(r.rawMask, try mask("\(c.name)_mask.png", w, h)))
            clean.append(iou(r.mask, try mask("\(c.name)_mask_clean.png", w, h)))
            print(String(format: "SAM_PARITY ios %@: IoU raw=%.4f clean=%.4f score=%.3f enc=%dms dec=%dms mem=%.0fMB",
                         c.name, raw.last!, clean.last!, r.score, r.encoderMs, r.decoderMs, footprintMb()))
        }
        print(String(format: "SAM_PARITY ios min raw %.4f, min clean %.4f", raw.min()!, clean.min()!))
        print(String(format: "SAM_PARITY ios memory footprint %.0f MB before sessions, %.0f MB after loading, %.0f MB after 10 images", before, loaded, footprintMb()))
        XCTAssertGreaterThan(raw.min()!, 0.99, "T3.4")
        XCTAssertGreaterThan(clean.min()!, 0.95, "T3.5")
    }
}
