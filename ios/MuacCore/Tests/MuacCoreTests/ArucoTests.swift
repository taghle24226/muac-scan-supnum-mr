import XCTest
@testable import MuacCore

final class ArucoTests: XCTestCase {
    func testDictionaryHas50DistinctCodes() {
        XCTAssertEqual(Set(Dict4x4.codes).count, 50)
    }

    func testHomographyMapsUnitSquareCorners() throws {
        let q = [Point2(10, 10), Point2(110, 20), Point2(100, 120), Point2(5, 100)]
        let hm = try XCTUnwrap(Homography.fromUnitSquare(q))
        let uv: [(Double, Double)] = [(0, 0), (1, 0), (1, 1), (0, 1)]
        for (i, c) in uv.enumerated() {
            let p = hm.map(c.0, c.1)
            XCTAssertEqual(p.x, q[i].x, accuracy: 1e-9)
            XCTAssertEqual(p.y, q[i].y, accuracy: 1e-9)
        }
    }

    func testMmPerPxFromSquareMarker() {
        let corners = [Point2(0, 0), Point2(100, 0), Point2(100, 100), Point2(0, 100)]
        XCTAssertEqual(ScaleConverter.mmPerPxFromMarker(corners: corners, markerSideMm: 50), 0.5, accuracy: 1e-12)
    }

    #if canImport(ImageIO)
    /// Same renders and tolerances as the Kotlin ArucoDetectorTest: corners within 0.5 px on average, 1 px at most,
    /// scale within 0.5 %.
    func testDetectsMarkerZeroWithSubPixelCorners() throws {
        let ref = try Repo.json("android/core/src/test/resources/aruco_reference/reference.json")
        let cases = try XCTUnwrap(ref["cases"] as? [[String: Any]])
        let detector = ArucoDetector()
        var errors: [Double] = []
        for c in cases {
            let name = c["name"] as! String
            let img = try loadGray("android/core/src/test/resources/aruco_reference/\(name).png")
            let found = detector.detect(gray: img.pixels, width: img.width, height: img.height)
            XCTAssertEqual(found.count, 1, "\(name): \(found.count) markers")
            guard let m = found.first else { continue }
            XCTAssertEqual(m.id, 0)
            let truth = (c["corners"] as! [[Double]]).map { Point2($0[0], $0[1]) }
            errors.append((0..<4).map { m.corners[$0].distance(to: truth[$0]) }.reduce(0, +) / 4)
            let trueSide = (0..<4).map { truth[$0].distance(to: truth[($0 + 1) % 4]) }.reduce(0, +) / 4
            let scaleErr = abs(CardScale.mmPerPx(marker: m, markerSideMm: 50) / (50 / trueSide) - 1)
            XCTAssertLessThan(scaleErr, 0.005, name)
        }
        XCTAssertFalse(errors.isEmpty)
        XCTAssertLessThan(errors.reduce(0, +) / Double(errors.count), 0.5)
        XCTAssertLessThan(errors.max() ?? 0, 1.0)
    }

    func testNoFalsePositiveOnBlackSquare() throws {
        let img = try loadGray("android/core/src/test/resources/aruco_reference/no_marker.png")
        XCTAssertTrue(ArucoDetector().detect(gray: img.pixels, width: img.width, height: img.height).isEmpty)
    }
    #endif
}
