import XCTest
@testable import MuacScan

/// A simulated measurement must always be labelled, whatever was typed in the household field (twin of Android
/// SimulationLabelTest).
final class SimulationLabelTests: XCTestCase {
    func testEmptyFieldGivesTheLabel() {
        XCTAssertEqual(simulationLabel(nil), "SIMULATION")
        XCTAssertEqual(simulationLabel("   "), "SIMULATION")
    }

    func testTypedCodeIsKeptAfterTheLabel() {
        XCTAssertEqual(simulationLabel("M-042"), "SIMULATION M-042")
        XCTAssertEqual(simulationLabel(" M-042 "), "SIMULATION M-042")
    }

    func testLabelIsNotDoubled() {
        XCTAssertEqual(simulationLabel("SIMULATION"), "SIMULATION")
        XCTAssertEqual(simulationLabel("SIMULATION M-042"), "SIMULATION M-042")
    }
}
