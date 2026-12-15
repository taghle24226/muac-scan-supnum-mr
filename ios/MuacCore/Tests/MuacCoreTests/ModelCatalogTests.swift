import XCTest
@testable import MuacCore

/// Same cases as ModelCatalogTest.kt.
final class ModelCatalogTests: XCTestCase {
    func testIdsAreUnique() {
        XCTAssertEqual(ModelCatalog.all.count, Set(ModelCatalog.all.map(\.id)).count)
    }

    func testReferenceSelectionUsesRunnableReferenceModelsOfThePlatform() throws {
        for platform in ModelPlatform.allCases {
            let sel = ModelCatalog.reference(platform)
            for role in ModelRole.allCases {
                let d = try XCTUnwrap(ModelCatalog.byId(sel.id(for: role)))
                XCTAssertEqual(d.role, role)
                XCTAssertEqual(d.status, .reference)
                XCTAssertTrue(d.platforms.contains(platform), "\(d.id) on \(platform)")
                XCTAssertTrue(d.runnable)
            }
        }
    }

    func testExactlyOneReferencePerRoleAndPlatform() {
        for platform in ModelPlatform.allCases {
            for role in ModelRole.allCases {
                XCTAssertEqual(ModelCatalog.forRole(role, platform: platform).filter { $0.status == .reference }.count, 1, "\(role) \(platform)")
            }
        }
    }

    func testCandidatesAreNeverRunnable() {
        let candidates = ModelCatalog.all.filter { $0.status != .reference }
        for id in [ModelCatalog.rtmPoseS, ModelCatalog.rtmPoseM, ModelCatalog.rtmPoseL, ModelCatalog.edgeSam] {
            XCTAssertTrue(candidates.contains { $0.id == id }, id)
        }
        candidates.forEach { XCTAssertFalse($0.runnable, $0.id) }
        XCTAssertEqual(ModelCatalog.byId(ModelCatalog.edgeSam)?.status, .candidateLicenceBlocked)
    }
}
