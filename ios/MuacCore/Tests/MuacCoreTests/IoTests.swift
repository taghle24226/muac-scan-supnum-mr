import XCTest
@testable import MuacCore
#if canImport(ImageIO)
import ImageIO
#endif

/// Ports of Kotlin IoTest and the PinHasher test: same JSON text, same session ZIP contents as the Kotlin fixture
/// research/tests/fixtures/session_v1.zip (read by research/scripts/read_session_zip.py).
final class IoTests: XCTestCase {
    func testJsonWriterMatchesKotlin() {
        let s = Json.write(JsonObject([("a", 1), ("b", [1.5, nil, true] as [Any?]), ("c", "x\"y\n"), ("d", 1e-12),
                                       ("e", Double.nan), ("f", JsonObject())]))
        XCTAssertEqual(s, "{\n \"a\": 1,\n \"b\": [1.5, null, true],\n \"c\": \"x\\\"y\\n\",\n \"d\": 1e-12,\n \"e\": null,\n \"f\": {}\n}")
        XCTAssertEqual(Json.write([600.0, 0.123456789]), "[600, 0.123456789]")
    }

    #if canImport(ImageIO)
    private func decode16(_ png: [UInt8]) -> (Int, Int, Int, [Int])? {
        guard let src = CGImageSourceCreateWithData(Data(png) as CFData, nil),
              let img = CGImageSourceCreateImageAtIndex(src, 0, nil),
              let data = img.dataProvider?.data as Data? else { return nil }
        let w = img.width, h = img.height, row = img.bytesPerRow
        let big = img.bitmapInfo.contains(.byteOrder16Big) || !img.bitmapInfo.contains(.byteOrder16Little)
        var out: [Int] = []
        for y in 0..<h { for x in 0..<w {
            let i = y * row + 2 * x
            out.append(big ? Int(data[i]) << 8 | Int(data[i + 1]) : Int(data[i + 1]) << 8 | Int(data[i]))
        } }
        return (w, h, img.bitsPerComponent, out)
    }

    func testPng16RoundTrip() throws {
        let w = 7, h = 5
        let values = (0..<(w * h)).map { $0 * 1873 % 65536 }
        let d = try XCTUnwrap(decode16(Png.gray16(width: w, height: h, values: values)))
        XCTAssertEqual(d.0, w); XCTAssertEqual(d.1, h); XCTAssertEqual(d.2, 16)
        XCTAssertEqual(d.3, values)
        // More than one deflate block (> 65535 bytes of raw data).
        let big = (0..<(300 * 200)).map { $0 % 65536 }
        XCTAssertEqual(try XCTUnwrap(decode16(Png.gray16(width: 300, height: 200, values: big))).3, big)
    }
    #endif

    private func sampleFrames() -> [SessionArchive.Frame] {
        (0..<2).map { i in
            SessionArchive.Frame(index: i, timestampMs: 1000 + Int64(i), jpeg: [1, 2, 3], imageWidth: 1280, imageHeight: 960,
                                 intrinsics: Intrinsics(fx: 1000, fy: 1001, cx: 640, cy: 480, width: 1280, height: 960),
                                 pose: Pose(translation: Point3(1, 2, 3 + Double(i)), rotation: Quaternion(x: 0, y: 0, z: 0, w: 1)),
                                 thetaRad: 0.1 * Double(i), shoulder: Landmark(point: Point2(600, 300), visibility: 0.9),
                                 elbow: Landmark(point: Point2(610, 700), visibility: 0.8), wrist: nil,
                                 depthWidth: 4, depthHeight: 3, depthMm: (0..<12).map { 600 + $0 },
                                 confidence: [Int](repeating: 255, count: 12), extra: JsonObject([("z_live_mm", 601.5)]))
        }
    }
    private let meta = JsonObject([("session_id", "test-session"), ("app_version", "0.0.0"), ("mode", "ARCORE"), ("tape_muac_mm", 124.0)])

    #if os(macOS)
    /// Entries of a ZIP through /usr/bin/unzip (the archive must be readable by a standard tool).
    private func unzip(_ zip: [UInt8]) throws -> [(String, [UInt8])] {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let file = dir.appendingPathComponent("a.zip")
        try Data(zip).write(to: file)
        func run(_ args: [String]) throws -> Data {
            let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/bin/unzip"); p.arguments = args
            let pipe = Pipe(); p.standardOutput = pipe; p.standardError = Pipe()
            try p.run()
            let d = pipe.fileHandleForReading.readDataToEndOfFile()
            p.waitUntilExit()
            XCTAssertEqual(p.terminationStatus, 0, "unzip \(args)")
            return d
        }
        XCTAssertTrue(String(decoding: try run(["-t", file.path]), as: UTF8.self).contains("No errors"))
        let names = String(decoding: try run(["-Z1", file.path]), as: UTF8.self).split(separator: "\n").map(String.init)
        return try names.map { ($0, [UInt8](try run(["-p", file.path, $0]))) }
    }

    func testSessionArchiveMatchesKotlinFixture() throws {
        let a = SessionArchive.write(metadata: meta, frames: sampleFrames())
        // For research/scripts/read_session_zip.py (Python reader of the same format).
        if let out = ProcessInfo.processInfo.environment["MUAC_WRITE_SWIFT_SESSION"] { try Data(a).write(to: URL(fileURLWithPath: out)) }
        XCTAssertEqual(a, SessionArchive.write(metadata: meta, frames: sampleFrames()), "deterministic")
        let mine = try unzip(a)
        let fixture = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
            .appendingPathComponent("../../../../research/tests/fixtures/session_v1.zip").standardized
        let theirs = try unzip([UInt8](try Data(contentsOf: fixture)))
        XCTAssertEqual(mine.map(\.0), theirs.map(\.0), "same entries in the same order")
        for ((name, m), (_, k)) in zip(mine, theirs) {
            if name.hasSuffix(".png") {
                #if canImport(ImageIO)
                XCTAssertEqual(decode16(m)?.3, decode16(k)?.3, "\(name): same pixels")   // deflate bytes may differ
                #endif
            } else {
                XCTAssertEqual(m, k, "\(name): same bytes as Kotlin")
            }
        }
    }
    #endif

    func testPinHasher() {
        let h = PinHasher.hash("2026")!
        XCTAssertTrue(PinHasher.verify("2026", h))
        XCTAssertFalse(PinHasher.verify("2027", h))
        XCTAssertNotEqual(h, PinHasher.hash("2026")!)   // salted
        XCTAssertFalse(PinHasher.verify("2026", "garbage"))
        XCTAssertFalse(PinHasher.isValidPin("12a4"))
        XCTAssertNil(PinHasher.hash("123"))
        // Hash in the Kotlin format, computed independently (Python hashlib.pbkdf2_hmac, salt 00..0f).
        let reference = "pbkdf2$120000$AAECAwQFBgcICQoLDA0ODw==$LEs1YJC3i62WeISYRrjpEzGeVjLz3xhuKCENyVtmi9I="
        XCTAssertTrue(PinHasher.verify("2026", reference))
        XCTAssertFalse(PinHasher.verify("2025", reference))
    }
}
