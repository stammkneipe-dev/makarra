import Foundation
import Testing
@testable import Makarra

private func set(_ id: String, _ number: Int, reps: Int, kg: Double, warmup: Bool) -> String {
    #"{"id":"\#(id)","set_number":\#(number),"reps":\#(reps),"weight_kg":\#(kg),"duration_s":null,"distance_m":null,"level":null,"warmup":\#(warmup)}"#
}

private func planSet(_ id: String, _ number: Int, reps: Int, kg: Double, rest: Int, warmup: Bool) -> String {
    #"{"id":"\#(id)","set_number":\#(number),"reps":\#(reps),"weight_kg":\#(kg),"rest_seconds":\#(rest),"duration_s":null,"distance_m":null,"level":null,"warmup":\#(warmup)}"#
}

/// Squat with two warm-ups and two work sets, from a Worker with ADR-009.
private let planJSON = #"""
{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Beine","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge","position":1,"notes":null,
   "warmup_sets":[\#(planSet("w1", 1, reps: 10, kg: 20, rest: 60, warmup: true)),\#(planSet("w2", 2, reps: 5, kg: 50, rest: 60, warmup: true))],
   "sets":[\#(planSet("s1", 3, reps: 5, kg: 100, rest: 180, warmup: false)),\#(planSet("s2", 4, reps: 5, kg: 100, rest: 180, warmup: false))]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private func strength(_ json: String) throws -> StrengthWorkout {
    guard case .strength(let workout) = try MakarraJSON.decode(Workout.self, from: Data(json.utf8)) else {
        throw CocoaError(.coderReadCorrupt)
    }
    return workout
}

private let warmedWorkoutJSON = #"""
{"id":"w1","client_request_id":null,"performed_on":"2026-12-02","type":"strength","notes":null,
 "exercises":[{"id":"e1","exercise_id":"squat","exercise_name":"Squat","exercise_name_de":null,"position":1,"notes":null,
   "warmup_sets":[\#(set("a", 1, reps: 10, kg: 20, warmup: true)),\#(set("b", 2, reps: 1, kg: 200, warmup: true))],
   "sets":[\#(set("c", 3, reps: 5, kg: 100, warmup: false))]}],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private func draft() throws -> WorkoutDraft {
    let plan = try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8))
    return WorkoutDraft.from(plan: plan, performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
}

@Suite("Warm-up ramp")
struct WarmupRampTests {
    @Test(arguments: [
        (100.0, [WarmupRamp.Step(reps: 10, weightKg: 20), .init(reps: 5, weightKg: 50), .init(reps: 3, weightKg: 70), .init(reps: 1, weightKg: 85)]),
        (60.0, [.init(reps: 10, weightKg: 20), .init(reps: 5, weightKg: 30), .init(reps: 3, weightKg: 42.5), .init(reps: 1, weightKg: 50)]),
        (61.25, [.init(reps: 10, weightKg: 20), .init(reps: 5, weightKg: 30), .init(reps: 3, weightKg: 42.5), .init(reps: 1, weightKg: 52.5)]),
        (30.0, [.init(reps: 10, weightKg: 20), .init(reps: 1, weightKg: 25)]),
        (22.5, [.init(reps: 10, weightKg: 20)]),
        (20.0, []),
    ])
    func rampsUpAndNeverReachesTheWorkWeight(workingKg: Double, ramp: [WarmupRamp.Step]) {
        #expect(WarmupRamp.sets(workingKg: workingKg) == ramp)
    }

    @Test func suggestsNothingWithoutAWeight() {
        #expect(WarmupRamp.sets(workingKg: nil).isEmpty)
    }
}

@Suite("Warm-ups in the app")
struct WarmupAppTests {
    @Test func decodesWarmupsApartAndAnOldWorkerAsNone() throws {
        let workout = try strength(warmedWorkoutJSON)
        let exercise = try #require(workout.exercises.first)
        #expect(exercise.warmupSets.map(\.warmup) == [true, true])
        #expect(exercise.sets.map(\.warmup) == [false])
        #expect(exercise.allSets.map(exercise.label(of:)) == ["Aufwärmen 1", "Aufwärmen 2", "Satz 1"])

        let old = try strength(Fixture.strengthSession)
        #expect(old.exercises.first?.warmupSets == [])
        #expect(old.exercises.first?.sets.map(\.warmup) == [false, false])
    }

    @Test func refusesAWarmupFlagOfTheWrongType() {
        let json = warmedWorkoutJSON.replacingOccurrences(of: #""warmup":true"#, with: #""warmup":"yes""#)
        #expect(throws: MalformedPayload.self) { try strength(json) }
    }

    @Test func sharedVolumeLeavesWarmupsOut() throws {
        #expect(ShareStats.volume(try strength(warmedWorkoutJSON)) == 500)
    }

    @Test func aPlanStartsWithItsWarmupsFirstAndLogsThemApart() throws {
        var current = try draft()
        let sets = try #require(current.exercises.first).sets
        #expect(sets.map(\.isWarmup) == [true, true, false, false])
        #expect(sets.map(\.restSeconds) == [60, 60, 180, 180])
        current.exercises[0].sets[0].done = true
        current.exercises[0].sets[2].done = true
        guard case .strength(_, _, _, let logged) = try #require(current.newWorkout()) else {
            Issue.record("expected strength")
            return
        }
        #expect(logged.first?.warmupSets == [RatedSet(.strength(reps: 10, weightKg: 20))])
        #expect(logged.first?.sets == [RatedSet(.strength(reps: 5, weightKg: 100))])
    }

    @Test func logsAnExerciseWithOnlyWarmupsDone() throws {
        var current = try draft()
        current.exercises[0].sets[0].done = true
        guard case .strength(_, _, _, let logged) = try #require(current.newWorkout()) else {
            Issue.record("expected strength")
            return
        }
        #expect(logged.first?.sets == [])
        #expect(logged.first?.warmupSets.count == 1)
    }

    @Test func warmupsAloneCannotFinishTheWorkout() throws {
        var current = try draft()
        #expect(!current.canFinish)
        current.exercises[0].sets[0].done = true
        current.exercises[0].sets[1].done = true
        #expect(current.doneWorkSetCount == 0)
        #expect(!current.canFinish)
        current.exercises[0].sets[2].done = true
        #expect(current.doneWorkSetCount == 1)
        #expect(current.canFinish)
    }

    @Test func aDraftSavedBeforeWarmupsStillLoads() throws {
        var old = try draft()
        old.exercises[0].sets = old.exercises[0].sets.filter { !$0.isWarmup }
        let json = String(decoding: try MakarraJSON.encode(old), as: UTF8.self)
        #expect(!json.contains("warmup"))
        let loaded = try MakarraJSON.decode(WorkoutDraft.self, from: Data(json.utf8))
        #expect(loaded.exercises.first?.sets.map(\.isWarmup) == [false, false])
    }

    @Test func suggestingReplacesOpenWarmupsWithTheRampToTheWorkWeight() throws {
        var current = try draft()
        let id = try #require(current.exercises.first).id
        let suggested = current.suggestWarmups(exerciseID: id)
        #expect(suggested)
        let sets = try #require(current.exercises.first).sets
        #expect(sets.filter(\.isWarmup).map(\.weightKg) == [20, 50, 70, 85])
        #expect(sets.filter { !$0.isWarmup }.count == 2)
    }

    @Test func togglingMovesASetIntoTheOtherGroup() throws {
        var current = try draft()
        let exercise = try #require(current.exercises.first)
        current.toggleWarmup(exerciseID: exercise.id, setID: exercise.sets[2].id)
        #expect(current.exercises[0].sets.map(\.isWarmup) == [true, true, true, false])
        current.addWarmupSet(exerciseID: exercise.id)
        #expect(current.exercises[0].sets.map(\.isWarmup) == [true, true, true, true, false])
    }

    @Test func planItemsKeepWarmupsAndAlwaysSendTheKey() throws {
        let template = try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8))
        let workout = try strength(warmedWorkoutJSON)
        let repeated = PlanDraft.repeating(workout, requestID: "app-x")
        #expect(repeated.items.first?.warmups.map(\.weightKg) == [20, 200])
        #expect(repeated.items.first?.warmups.map(\.restSeconds) == [60, 60])
        let empty = PlanItem(exerciseID: "squat", name: "Squat", targets: .strength([.init(reps: 5, weightKg: 100, restSeconds: 120)]))
        let body = String(decoding: try MakarraJSON.encode(empty.body), as: UTF8.self)
        #expect(body.contains(#""warmup_sets":[]"#))
        #expect(template.exercises.first?.warmupSets.count == 2)
    }

    @Test func aCardioItemNeverHoldsWarmups() {
        var item = PlanItem(exerciseID: "row", name: "Row", targets: .cardio([]), warmups: [.init(reps: 10, weightKg: 20, restSeconds: 60)])
        #expect(item.warmups.isEmpty)
        item.warmups = [.init(reps: 10, weightKg: 20, restSeconds: 60)]
        #expect(item.warmups.isEmpty)
    }
}
