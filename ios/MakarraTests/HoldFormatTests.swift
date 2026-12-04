import Foundation
import Testing
@testable import Makarra

private let german = Locale(identifier: "de_DE")

private let holdPlanJSON = #"""
{"id":"p3","client_request_id":null,"planned_on":"2026-12-03","title":"Core","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz","exercise_measure":"time","position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":45,"distance_m":null,"level":null},
           {"id":"s2","set_number":2,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":45,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

/// ADR-016: a hold reads "30 s", a plank plan becomes stopwatch sets, an older Worker still decodes.
struct HoldFormatTests {
    @Test func formatsSecondsAndMinutes() {
        #expect(HoldFormat.duration(30) == "30 s")
        #expect(HoldFormat.duration(90) == "1:30 min")
        #expect(HoldFormat.duration(3605) == "1:00:05 h")
        #expect(HoldFormat.hold(seconds: 45, weightKg: 0, locale: german) == "45 s")
        #expect(HoldFormat.hold(seconds: 45, weightKg: 10, locale: german) == "45 s · 10 kg")
    }

    @Test func aLoggedHoldReadsAsTime() {
        let set = SetEntry(id: "s", setNumber: 1, reps: 1, weightKg: 0, durationS: 45, distanceM: nil, level: nil)
        #expect(LogFormat.set(set, timed: true, locale: german) == "45 s")
        #expect(LogFormat.set(set, locale: german) == "0:45")
    }

    @Test func aPlannedPlankStartsAsStopwatchSetsWithItsTarget() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(holdPlanJSON.utf8))
        #expect(plan.exercises[0].isTimed)
        #expect(plan.exercises[0].setsSummary == "2 × 45 s")
        let draft = WorkoutDraft.from(plan: plan, performedOn: try #require(CalendarDate("2026-12-03")), clientRequestID: "app-3")
        let sets = draft.exercises[0].sets
        #expect(sets.map(\.hold) == [45, 45])
        #expect(sets.allSatisfy { $0.cardio == nil && $0.usesStopwatch })
    }

    @Test func aPlanItemOfAHoldSendsSeconds() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(holdPlanJSON.utf8))
        let item = PlanItem(exerciseID: "plank", name: "Unterarmstütz", targets: PlanItem.targets(plan.exercises[0].sets.map {
            ($0.reps, $0.weightKg, $0.restSeconds, $0.cardio)
        }, timed: true))
        #expect(item.isTimed && item.summary == "2 × 45 s")
        #expect(item.body.sets == [.hold(seconds: 45, weightKg: nil, restSeconds: 60), .hold(seconds: 45, weightKg: nil, restSeconds: 60)])
        let starter = try #require(Starter.with(.fullBodyA)?.items.last)
        #expect(starter.isTimed && starter.holdSeconds == 30)
    }

    @Test func anOlderWorkerWithoutMeasureReadsAsReps() throws {
        let old = #"{"id":"plank","user_id":null,"name":"Plank","muscle_group":"core","kind":"strength","video_url":null,"name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z"}"#
        #expect(try MakarraJSON.decode(Exercise.self, from: Data(old.utf8)).measure == .reps)
        let newer = old.replacingOccurrences(of: #""image_count":0"#, with: #""image_count":0,"measure":"distance""#)
        #expect(try MakarraJSON.decode(Exercise.self, from: Data(newer.utf8)).measure == .reps)
    }

    @Test func theProgressionOfAHoldReadsAsSeconds() throws {
        let json = #"{"kind":"repeat","sets":[{"set_number":1,"reps":1,"weight_kg":0,"duration_s":35}]}"#
        let progression = try MakarraJSON.decode(Progression.self, from: Data(json.utf8))
        #expect(KraftStats.suggestion(progression).text == "35 s halten, +5 s je Training")
    }
}
