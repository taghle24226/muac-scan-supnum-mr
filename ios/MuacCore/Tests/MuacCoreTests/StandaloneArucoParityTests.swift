import Foundation
import XCTest
@testable import MuacCore

/// Parity with the Python reference (research/muac/aruco_standalone.py) and the Kotlin port on the SAME synthetic data
/// (android/core/src/test/resources/aruco_standalone_cases.json): same status, reason and rejected views, perimeter
/// within 1e-3 mm. Synthetic only: not a physical or clinical validation.
final class StandaloneArucoParityTests: XCTestCase {
    private static let repoRoot = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    private func fixture() throws -> [String: Any] {
        let url = Self.repoRoot.appendingPathComponent("android/core/src/test/resources/aruco_standalone_cases.json")
        return try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
    }

    private func num(_ o: Any?) -> Double { (o as! NSNumber).doubleValue }
    private func pt(_ o: Any?) -> Point2 { let a = o as! [NSNumber]; return Point2(a[0].doubleValue, a[1].doubleValue) }

    func testThresholdsAreThePythonOnes() throws {
        let c = try XCTUnwrap(fixture()["config"] as? [String: Any])
        let k = StandaloneAruco.Config()
        XCTAssertEqual(num(c["marker_side_mm"]), k.markerSideMm)
        XCTAssertEqual(Int(num(c["min_views"])), k.minViews)
        XCTAssertEqual(num(c["min_marker_side_px"]), k.minMarkerSidePx)
        XCTAssertEqual(num(c["max_reprojection_px"]), k.maxReprojectionPx)
        XCTAssertEqual(num(c["min_ambiguity_ratio"]), k.minAmbiguityRatio)
        XCTAssertEqual(num(c["max_ambiguous_centre_mm"]), k.maxAmbiguousCentreMm)
        XCTAssertEqual(num(c["max_marker_tilt_deg"]), k.maxMarkerTiltDeg)
        XCTAssertEqual(num(c["min_coverage_deg"]), k.minCoverageDeg)
        XCTAssertEqual(num(c["max_axis_residual_mm"]), k.maxAxisResidualMm)
        XCTAssertEqual(num(c["max_tangent_rms_mm"]), k.maxTangentRmsMm)
        XCTAssertEqual(num(c["min_semi_axis_mm"]), k.minSemiAxisMm)
        XCTAssertEqual(num(c["max_semi_axis_mm"]), k.maxSemiAxisMm)
        XCTAssertEqual(num(c["max_card_arm_distance_mm"]), k.maxCardArmDistanceMm)
    }

    func testSameResultsAsPython() throws {
        let cases = try XCTUnwrap(fixture()["cases"] as? [[String: Any]])
        XCTAssertEqual(cases.count, 15)
        for c in cases {
            let id = c["id"] as! String
            let k = c["intrinsics"] as! [String: Any]
            let cal = StandaloneAruco.Calibration(
                fx: num(k["fx"]), fy: num(k["fy"]), cx: num(k["cx"]), cy: num(k["cy"]),
                distortion: (k["distortion"] as? [NSNumber])?.map(\.doubleValue),
                source: (k["source"] as! String) == "factory" ? .factory : .unknown)
            let views = (c["views"] as! [[String: Any]]).map { v in
                StandaloneAruco.View(corners: (v["corners"] as! [Any]).map(pt), edgeLeft: pt(v["edge_left"]),
                                     edgeRight: pt(v["edge_right"]), shoulder: pt(v["shoulder"]), elbow: pt(v["elbow"]))
            }
            let exp = c["expected"] as! [String: Any]
            let r = StandaloneAruco.measure(views, cal)
            let expRejected = exp["rejected_views"] as! [String: String]
            XCTAssertEqual(expRejected, Dictionary(uniqueKeysWithValues: r.rejectedViews.map { (String($0.key), $0.value.rawValue) }),
                           "\(id) rejected views")
            switch (exp["status"] as! String, r) {
            case ("success", .success(let s)):
                XCTAssertEqual(s.perimeterMm, num(exp["perimeter_mm"]), accuracy: 1e-3, "\(id) perimeter")
                XCTAssertEqual(s.aMm, num(exp["a_mm"]), accuracy: 1e-3, "\(id) a")
                XCTAssertEqual(s.bMm, num(exp["b_mm"]), accuracy: 1e-3, "\(id) b")
                XCTAssertEqual(s.coverageDeg, num(exp["coverage_deg"]), accuracy: 1e-6, "\(id) coverage")
                XCTAssertEqual(s.viewsUsed, Int(num(exp["views_used"])), id)
                if id.hasPrefix("exact") { XCTAssertEqual(s.perimeterMm, num(c["true_perimeter_mm"]), accuracy: 1e-6, id) }
            case ("rejected", .rejected(let reason, _, _)):
                XCTAssertEqual(reason.rawValue, exp["reason"] as! String, id)
            default:
                XCTFail("\(id): expected \(exp["status"]!), got \(r)")
            }
        }
    }
}
