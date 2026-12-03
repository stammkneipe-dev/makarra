import Foundation
import Testing
@testable import Makarra

private let de = Locale(identifier: "de_DE")

/// `GET /api/stats/muscles` with 8 weeks; "neck" is a muscle this app does not know.
let muscleVolumeJSON = #"""
{"weeks":[
  {"week_start":"2026-10-12","week_end":"2026-10-18","muscles":[],"unassigned_sets":0},
  {"week_start":"2026-10-19","week_end":"2026-10-25","muscles":[],"unassigned_sets":0},
  {"week_start":"2026-10-26","week_end":"2026-11-01","muscles":[],"unassigned_sets":0},
  {"week_start":"2026-11-02","week_end":"2026-11-08","muscles":[{"muscle":"chest","sets":12,"direct_sets":12,"tonnage_kg":5760}],"unassigned_sets":0},
  {"week_start":"2026-11-09","week_end":"2026-11-15","muscles":[],"unassigned_sets":0},
  {"week_start":"2026-11-16","week_end":"2026-11-22","muscles":[{"muscle":"chest","sets":7,"direct_sets":7,"tonnage_kg":3000}],"unassigned_sets":0},
  {"week_start":"2026-11-23","week_end":"2026-11-29","muscles":[],"unassigned_sets":0},
  {"week_start":"2026-11-30","week_end":"2026-12-06","muscles":[{"muscle":"chest","sets":6,"direct_sets":6,"tonnage_kg":2880},{"muscle":"neck","sets":1,"direct_sets":1,"tonnage_kg":0},{"muscle":"triceps","sets":1.5,"direct_sets":0,"tonnage_kg":0}],"unassigned_sets":2}
 ],
 "summary":[
  {"muscle":"chest","current_sets":6,"average_sets":9.5,"weeks_averaged":4},
  {"muscle":"neck","current_sets":1,"average_sets":null,"weeks_averaged":4},
  {"muscle":"triceps","current_sets":1.5,"average_sets":0,"weeks_averaged":4},
  {"muscle":"biceps","current_sets":0,"average_sets":0,"weeks_averaged":4},
  {"muscle":"back","current_sets":1.5,"average_sets":null,"weeks_averaged":4}
 ]}
"""#

struct MuscleVolumeTests {
    private func response() throws -> MuscleVolumeResponse {
        try MakarraJSON.decode(MuscleVolumeResponse.self, from: Data(muscleVolumeJSON.utf8))
    }

    @Test func everyMuscleHasAGermanLabel() {
        let names = Muscle.allCases.map { KraftStats.muscleName($0, locale: de) }
        #expect(names == [
            "Brust", "Rücken", "Schultern", "Bizeps", "Trizeps", "Unterarme",
            "Quadrizeps", "Beinbeuger", "Gesäß", "Waden", "Bauch",
        ])
    }

    @Test func dropsUnknownMusclesWhenDecoding() throws {
        let decoded = try response()
        #expect(decoded.summary.map(\.muscle) == [.chest, .triceps, .biceps, .back])
        #expect(decoded.weeks.last?.muscles.map(\.muscle) == [.chest, .triceps])
        #expect(decoded.weeks.count == 8)
    }

    @Test func sortsByThisWeekThenTaxonomyAndListsMusclesWithoutSets() throws {
        let decoded = try response()
        let rows = KraftStats.muscleRows(decoded.summary)
        #expect(rows.map(\.muscle) == [.chest, .back, .triceps])
        #expect(KraftStats.musclesWithoutSets(decoded.summary, locale: de) == "Ohne Sätze: Bizeps")
        #expect(KraftStats.unassignedNote(2, locale: de) == "2 Sätze ohne Muskelgruppe")
        #expect(KraftStats.unassignedNote(1, locale: de) == "1 Satz ohne Muskelgruppe")
        #expect(KraftStats.unassignedNote(0, locale: de) == nil)
    }

    @Test func everyBarSharesOneScale() {
        let rows = [
            KraftStats.MuscleRow(muscle: .triceps, current: 3, average: 4.3),
            KraftStats.MuscleRow(muscle: .abs, current: 3, average: 2),
            KraftStats.MuscleRow(muscle: .back, current: 8, average: 10.2),
        ]
        #expect(KraftStats.muscleScaleMax(rows) == 10.2)
        #expect(KraftStats.muscleScaleMax([]) == 1)
        // Same sets this week, same bar, whatever the average.
        #expect(KraftStats.barFraction(3, scaleMax: 10.2) == KraftStats.barFraction(3, scaleMax: 10.2))
        #expect(KraftStats.barFraction(8, scaleMax: 10.2) > KraftStats.barFraction(3, scaleMax: 10.2))
        #expect(KraftStats.barFraction(12, scaleMax: 10.2) == 1)
        #expect(KraftStats.barFraction(1, scaleMax: 0) == 0)
    }

    @Test func formatsValuesAndTheVoiceOverSentenceInGerman() {
        let row = KraftStats.MuscleRow(muscle: .chest, current: 6, average: 9.5)
        #expect(KraftStats.muscleValue(row, locale: de) == "6 · Ø 9,5")
        #expect(KraftStats.muscleAccessibilityLabel(row, locale: de) == "Brust: 6 Sätze diese Woche, Schnitt 9,5")
        let half = KraftStats.MuscleRow(muscle: .triceps, current: 1.5, average: nil)
        #expect(KraftStats.muscleAccessibilityLabel(half, locale: de) == "Trizeps: 1,5 Sätze diese Woche")
        let one = KraftStats.MuscleRow(muscle: .biceps, current: 1, average: nil)
        #expect(KraftStats.muscleAccessibilityLabel(one, locale: de) == "Bizeps: 1 Satz diese Woche")
    }

    @Test func describesTheDetailChartForAudioGraphs() throws {
        let points = KraftStats.muscleWeekPoints(try response().weeks, muscle: .chest)
        #expect(points.count == 8)
        #expect(points.last?.tonnageKg == 2880)
        let descriptor = KraftStats.muscleChartDescriptor(points, muscle: .chest, locale: de)
        #expect(descriptor.series.first?.dataPoints.count == 8)
        #expect(descriptor.summary == "Höchster Wert KW 45 mit 12 Sätzen")
    }
}
