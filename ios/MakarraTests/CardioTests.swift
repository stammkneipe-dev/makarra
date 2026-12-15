import Foundation
import Testing
@testable import Makarra

private let german = Locale(identifier: "de_DE")

private let cardioPlanJSON = #"""
{"id":"p2","client_request_id":null,"planned_on":"2026-12-03","title":"Oberkörper","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"rowing-machine","exercise_name":"Rowing Machine","exercise_name_de":"Rudergerät","position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":120,"duration_s":300,"distance_m":null,"level":3}]},
  {"id":"pe2","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":null,"position":2,"notes":null,
   "sets":[{"id":"s2","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private let cardioSetJSON = #"{"id":"c1","set_number":1,"reps":1,"weight_kg":0,"duration_s":600,"distance_m":1500,"level":null}"#

private func exercise(_ id: String, kind: String, name: String) throws -> Exercise {
    let json = #"{"id":""# + id + #"","user_id":null,"name":""# + name + #"","muscle_group":"x","kind":""# + kind
        + #"","video_url":null,"name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z"}"#
    return try MakarraJSON.decode(Exercise.self, from: Data(json.utf8))
}

struct CardioFormatTests {
    @Test func formatsDurationLevelAndDistance() {
        #expect(CardioFormat.duration(300) == "5:00")
        #expect(CardioFormat.duration(90) == "1:30")
        #expect(CardioFormat.duration(3905) == "1:05:05")
        #expect(CardioFormat.interval(CardioInterval(durationS: 300, level: 3, distanceM: nil)) == "5:00 · Stufe 3")
        #expect(CardioFormat.interval(CardioInterval(durationS: 300, level: nil, distanceM: nil)) == "5:00")
        #expect(CardioFormat.interval(CardioInterval(durationS: 600, level: nil, distanceM: 1500), locale: german) == "10:00 · 1,5 km")
        #expect(CardioFormat.distance(800) == "800 m")
    }

    @Test func aLoggedSetReadsByItsKind() throws {
        let cardio = try MakarraJSON.decode(SetEntry.self, from: Data(cardioSetJSON.utf8))
        #expect(LogFormat.set(cardio, locale: german) == "10:00 · 1,5 km")
        let strength = SetEntry(id: "s", setNumber: 1, reps: 8, weightKg: 60, durationS: nil, distanceM: nil, level: nil)
        #expect(LogFormat.set(strength, locale: german) == "8 × 60 kg")
    }

    @Test func aPlanSummarisesItsWarmUp() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(cardioPlanJSON.utf8))
        #expect(plan.exercises.map(\.setsSummary) == ["5:00 · Stufe 3", "1 × 8 · 60 kg"])
    }
}

struct CardioDecodingTests {
    @Test func decodesTheCardioKindAndIntervalFields() throws {
        let rowing = try exercise("rowing-machine", kind: "cardio", name: "Rowing Machine")
        #expect(rowing.kind == .cardio)
        let set = try MakarraJSON.decode(SetEntry.self, from: Data(cardioSetJSON.utf8))
        #expect(set.cardio == CardioInterval(durationS: 600, level: nil, distanceM: 1500))
        let plan = try MakarraJSON.decode(Plan.self, from: Data(cardioPlanJSON.utf8))
        #expect(plan.exercises[0].sets[0].cardio == CardioInterval(durationS: 300, level: 3, distanceM: nil))
        #expect(plan.exercises[1].sets[0].cardio == nil)
    }

    @Test func rejectsASetWithoutTheIntervalKeys() {
        let old = #"{"id":"s","set_number":1,"reps":8,"weight_kg":60}"#
        #expect(throws: MalformedPayload.self) { try MakarraJSON.decode(SetEntry.self, from: Data(old.utf8)) }
    }

    @Test func aDraftSavedBeforeCardioStillLoads() throws {
        let old = #"""
        {"clientRequestID":"app-1","planID":null,"title":"Frei","performedOn":"2026-12-02","rest":{"state":{"idle":{}}},
         "exercises":[{"id":"3F2504E0-4F89-11D3-9A0C-0305E82C3301","exerciseID":"row","name":"Row","sets":[
           {"id":"3F2504E0-4F89-11D3-9A0C-0305E82C3302","reps":8,"restSeconds":90,"done":true}]}]}
        """#
        let draft = try MakarraJSON.decode(WorkoutDraft.self, from: Data(old.utf8))
        #expect(draft.exercises[0].sets[0].cardio == nil)
    }
}

struct CardioDraftTests {
    @Test func takesTheWarmUpFromThePlanAndPostsItsInterval() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(cardioPlanJSON.utf8))
        var draft = WorkoutDraft.from(plan: plan, performedOn: try #require(CalendarDate("2026-12-03")), clientRequestID: "app-2")
        #expect(draft.exercises[0].sets[0].cardio?.durationS == 300)
        draft.exercises[0].sets[0].done = true
        draft.exercises[1].sets[0].done = true
        #expect(draft.cardioSeconds == 300)
        guard case .strength(_, _, _, let exercises) = try #require(draft.newWorkout()) else {
            Issue.record("expected a strength workout")
            return
        }
        #expect(exercises[0].sets == [RatedSet(.cardio(CardioInterval(durationS: 300, level: 3, distanceM: nil)))])
        #expect(exercises[1].sets == [RatedSet(.strength(reps: 8, weightKg: 60))])
    }

    @Test func encodesACardioSetWithoutRepsOrWeight() throws {
        let body = try MakarraJSON.encode(NewSet.cardio(CardioInterval(durationS: 300, level: 3, distanceM: nil)))
        #expect(String(decoding: body, as: UTF8.self) == #"{"distance_m":null,"duration_s":300,"level":3}"#)
    }
}

struct CardioPickerTests {
    @Test func offersCardioUnderAusdauerFirstAndLeavesBikeOut() throws {
        let list = ExerciseList(exercises: [
            try exercise("squat", kind: "strength", name: "Squat"),
            try exercise("ergometer", kind: "bike", name: "Zwift"),
            try exercise("rowing-machine", kind: "cardio", name: "Rowing Machine"),
        ])
        let groups = ExerciseCatalog.groups(ExerciseCatalog.attachable(list.exercises))
        #expect(groups.map(\.title) == ["Ausdauer", "Kraft"])
        #expect(groups.map { $0.exercises.map(\.id) } == [["rowing-machine"], ["squat"]])
    }
}

struct IntervalTimerTests {
    /// A draft saved by the countdown app still decodes; the interval runs out like a rest.
    @Test func aSavedIntervalCountdownStillDecodes() throws {
        let saved = #"{"state":{"interval":{"endsAt":"2026-12-02T12:05:00.000Z","total":300}}}"#
        let timer = try MakarraJSON.decode(RestTimer.self, from: Data(saved.utf8))
        #expect(timer.isInterval)
        #expect(timer.total == 300)
    }
}
