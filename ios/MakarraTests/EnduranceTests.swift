import Foundation
import Testing
@testable import Makarra

private let planJSON = #"""
{"id":"e1","planned_on":"2026-12-21","title":"6×400 m","notes":null,"discipline":"run","recipe_version":1,
 "recipe":{"version":1,"discipline":"run","blocks":[{"repeat":6,"steps":[
   {"role":"work","distance_m":400,"target":{"kind":"pace_km","seconds":270}},
   {"role":"recovery","distance_m":200,"target":{"kind":"pace_km","seconds":390}}]}]},
 "revision":1,"created_at":"2026-12-20T10:00:00.000Z","updated_at":"2026-12-20T10:00:00.000Z",
 "summary":{"warmup_s":0,"work_s":648,"recovery_s":468,"cooldown_s":0,"total_s":1116,"work_m":2400,"total_m":3600}}
"""#

private func plan(_ discipline: String = "run", id: String = "e1") -> String {
    planJSON.replacingOccurrences(of: #""discipline":"run""#, with: #""discipline":""# + discipline + #"""#)
        .replacingOccurrences(of: #""id":"e1""#, with: #""id":""# + id + #"""#)
}

struct EnduranceDecodingTests {
    @Test func decodesRecipeAndSummary() throws {
        let decoded = try MakarraJSON.decode(EndurancePlan.self, from: Data(planJSON.utf8))
        #expect(decoded.id == "e1")
        #expect(decoded.discipline == .run)
        #expect(decoded.recipe.blocks.count == 1)
        #expect(decoded.recipe.blocks[0].repeatCount == 6)
        #expect(decoded.recipe.blocks[0].steps[0].distanceM == 400)
        #expect(decoded.summary?.totalS == 1116)
        #expect(decoded.summary?.totalM == 3600)
    }

    @Test func skipsAnUnknownDisciplineInsteadOfFailingTheList() throws {
        let json = #"{"endurance_plans":["# + plan(id: "known") + "," + plan("rowing", id: "future") + "]}"
        let list = try MakarraJSON.decode(EndurancePlanList.self, from: Data(json.utf8))
        #expect(list.endurancePlans.map(\.id) == ["known"])
    }
}

struct EnduranceTargetTests {
    @Test func resolvesPaceZonesAndRpe() {
        #expect(EnduranceFormat.target(EnduranceTarget(kind: "pace_km", seconds: 270, value: nil), ftpW: nil) == "4:30/km")
        #expect(EnduranceFormat.target(EnduranceTarget(kind: "pace_100m", seconds: 120, value: nil), ftpW: nil) == "2:00/100 m")
        #expect(EnduranceFormat.target(EnduranceTarget(kind: "hr_zone", seconds: nil, value: 4), ftpW: nil) == "HF Z4")
        #expect(EnduranceFormat.target(EnduranceTarget(kind: "rpe", seconds: nil, value: 8), ftpW: nil) == "RPE 8")
        #expect(EnduranceFormat.target(nil, ftpW: 250) == nil)
    }

    @Test func showsFtpWattsOnlyWhenAnFtpIsKnown() {
        let target = EnduranceTarget(kind: "ftp_pct", seconds: nil, value: 90)
        #expect(EnduranceFormat.target(target, ftpW: nil) == "90 % FTP")
        #expect(EnduranceFormat.target(target, ftpW: 250) == "90 % FTP · 225 W")
        #expect(EnduranceFormat.target(target, ftpW: 200) == "90 % FTP · 180 W")
    }

    @Test func separatesWorkAndRecoveryFromTheTotals() throws {
        let decoded = try MakarraJSON.decode(EndurancePlan.self, from: Data(planJSON.utf8))
        let summary = try #require(decoded.summary)
        #expect(summary.durationLabel == "Gesamt 18:36")
        #expect(summary.distanceLabel == EnduranceFormat.meters(3600))
        #expect(summary.splitLabels == ["Arbeit 10:48", "Erholung 7:48"])
    }

    @Test func aSummaryLineCarriesTotalsAndDistance() throws {
        let decoded = try MakarraJSON.decode(EndurancePlan.self, from: Data(planJSON.utf8))
        let line = try #require(decoded.summary?.line)
        #expect(line.contains("Gesamt 18:36"))
        #expect(line.contains("km"))
    }
}

struct DayEmptinessTests {
    @Test func aDayIsEmptyOnlyWithoutStrengthAndEndurance() {
        #expect(dayIsEmpty(strengthCount: 0, enduranceCount: 0))
        #expect(!dayIsEmpty(strengthCount: 1, enduranceCount: 0))
        #expect(!dayIsEmpty(strengthCount: 0, enduranceCount: 1))
        #expect(!dayIsEmpty(strengthCount: 2, enduranceCount: 3))
    }
}

@MainActor
struct EnduranceModelTests {
    @Test func loadsAndFiltersByDay() async throws {
        let first = try MakarraJSON.decode(EndurancePlan.self, from: Data(planJSON.utf8))
        let model = EnduranceModel { _, _ in [first] }
        await model.load(from: try #require(CalendarDate("2026-12-21")), to: try #require(CalendarDate("2026-12-27")))
        #expect(model.count(on: try #require(CalendarDate("2026-12-21"))) == 1)
        #expect(model.count(on: try #require(CalendarDate("2026-12-22"))) == 0)
        #expect(model.error == nil)
    }
}
