import XCTest
@testable import MuacCore

final class DataTests: XCTestCase {
    private func record(household: String?) -> MeasurementRecord {
        MeasurementRecord(id: "a1", timestampMs: 1_700_000_000_000, ageMonths: 24, sex: .f, householdCode: household,
                          rawMuacMm: 121.234, correctedMuacMm: 121.234, uncertaintyMm: 1.25, nutritionClass: "MAM",
                          color: "YELLOW", needsTapeCheck: false, oedema: "NO", mode: "ARCORE", model: "ELLIPSE",
                          keyframesUsed: 9, coverageDeg: 61.7, fitResidualMm: 0.456, computeMs: 2100, appVersion: "0.1.0")
    }

    func testCsvFormatMatchesAndroid() {
        let csv = CsvExporter.toCsv([record(household: "H1")], timeZone: TimeZone(identifier: "UTC")!)
        XCTAssertTrue(csv.hasPrefix("\u{FEFF}identifiant;date_heure;"))
        let lines = csv.split(separator: "\r\n", omittingEmptySubsequences: true)
        XCTAssertEqual(lines.count, 2)
        let cells = lines[1].split(separator: ";", omittingEmptySubsequences: false).map(String.init)
        XCTAssertEqual(cells.count, CsvExporter.header.count)
        XCTAssertEqual(cells[1], "2023-11-14 22:13:20")
        XCTAssertEqual(cells[5], "121,2")      // decimal comma, 1 decimal
        XCTAssertEqual(cells[15], "62")        // coverage, 0 decimals
        XCTAssertEqual(cells[16], "0,46")      // residual, 2 decimals
        XCTAssertEqual(cells[18], "")          // no tape value
    }

    /// Kotlin: `CSV retains tenths at the SAM boundary`.
    func testCsvRetainsTenthsAtSamBoundary() {
        var sample = record(household: "H1")
        sample.correctedMuacMm = 114.8
        sample.nutritionClass = "SAM"
        let lines = CsvExporter.toCsv([sample], timeZone: TimeZone(identifier: "UTC")!).split(separator: "\r\n")
        let row = lines[1].split(separator: ";", omittingEmptySubsequences: false).map(String.init)
        XCTAssertEqual(row[6], "114,8")
        XCTAssertEqual(row[8], "SAM")
    }

    func testCsvBlocksFormulaInjectionAndSeparators() {
        let csv = CsvExporter.toCsv([record(household: "=cmd;x")], timeZone: TimeZone(identifier: "UTC")!)
        XCTAssertTrue(csv.contains(";'=cmd,x;"))
    }

    func testRecordRoundTripsThroughJson() throws {
        let r = record(household: "H1")
        let back = try JSONDecoder().decode(MeasurementRecord.self, from: JSONEncoder().encode(r))
        XCTAssertEqual(back, r)
    }
}
