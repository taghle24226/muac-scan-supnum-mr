import Foundation
import XCTest

/// Repository root and fixture helpers shared by the tests.
enum Repo {
    static let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    static func url(_ relative: String) -> URL { root.appendingPathComponent(relative) }

    static func json(_ relative: String) throws -> [String: Any] {
        let data = try Data(contentsOf: url(relative))
        return try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }
}

#if canImport(ImageIO)
import ImageIO
import CoreGraphics

/// Reads a grayscale PNG into row-major values 0...255 (macOS and iOS only; Linux tests skip PNG fixtures).
func loadGray(_ relative: String) throws -> (width: Int, height: Int, pixels: [Float]) {
    let url = Repo.url(relative)
    let src = try XCTUnwrap(CGImageSourceCreateWithURL(url as CFURL, nil))
    let img = try XCTUnwrap(CGImageSourceCreateImageAtIndex(src, 0, nil))
    let w = img.width, h = img.height
    var bytes = [UInt8](repeating: 0, count: w * h)
    let space = CGColorSpaceCreateDeviceGray()
    try bytes.withUnsafeMutableBytes { buf in
        let ctx = try XCTUnwrap(CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                          space: space, bitmapInfo: CGImageAlphaInfo.none.rawValue))
        ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
    }
    return (w, h, bytes.map { Float($0) })
}
#endif
