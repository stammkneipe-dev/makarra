import Foundation
import Testing

@testable import Makarra

@Suite("Measurements")
struct MeasurementTests {
    @Test func decodesAnUnknownKindInsteadOfFailingTheList() throws {
        let json = """
        {"id":"m1","measured_on":"2026-12-01","kind":"tail","value_cm":40.5,"notes":null,"created_at":"2026-12-01T08:00:00Z"}
        """
        let entry = try MakarraJSON.decode(Makarra.Measurement.self, from: Data(json.utf8))
        #expect(entry.kind == "tail")
        #expect(MeasurementKind.title(of: entry.kind) == "tail")
        #expect(entry.valueCm == 40.5)
        #expect(entry.notes == nil)
        #expect(entry.measuredOn.description == "2026-12-01")
    }

    @Test func decodesTheTrend() throws {
        let json = """
        {"kind":"waist","from":"2026-05-29","to":"2026-06-11",
         "points":[{"id":"p1","measured_on":"2026-06-01","value_cm":80.5,"notes":null}],
         "latest":{"id":"p1","measured_on":"2026-06-01","value_cm":80.5,"notes":null},
         "delta_cm":null,"window_delta_cm":-1.5,"slope_cm_per_week":-1.026}
        """
        let trend = try MakarraJSON.decode(MeasurementTrend.self, from: Data(json.utf8))
        #expect(trend.kind == "waist")
        #expect(trend.points.count == 1)
        #expect(trend.latest?.valueCm == 80.5)
        #expect(trend.deltaCm == nil)
        #expect(trend.windowDeltaCm == -1.5)
        #expect(trend.slopeCmPerWeek == -1.026)
    }

    @Test func parsesCommaDotAndRange() {
        #expect(MeasurementInput.parse("84,5") == 84.5)
        #expect(MeasurementInput.parse("84.5") == 84.5)
        #expect(MeasurementInput.parse("0") == nil)
        #expect(MeasurementInput.parse("500.5") == nil)
        #expect(MeasurementInput.parse("abc") == nil)
    }

    @Test func everyKnownKindRoundTrips() {
        for kind in MeasurementKind.allCases {
            #expect(MeasurementKind(rawValue: kind.rawValue) == kind)
            #expect(MeasurementKind.title(of: kind.rawValue) == kind.title)
        }
    }
}
