import Foundation
import Testing
@testable import Makarra

/// `GET /api/programs` from prod, trimmed to the first built-in program.
let builtinProgramsJSON = #"""
{"programs":[{"id":"ganzkoerper-einsteiger-3","client_request_id":null,"title":"Ganzkörper Einsteiger","description":"Zwei Ganzkörper-Trainings im Wechsel, dreimal pro Woche. Wenige Grundübungen, jede Einheit etwas mehr Gewicht.","experience":"beginner","equipment":"gym","sessions_per_week":3,"weeks":8,"deload_week":null,"deload_load_percent":70,"next_program_id":"oberkoerper-unterkoerper-4","created_at":"2026-12-03T00:00:00.000Z","updated_at":"2026-12-03T00:00:00.000Z","builtin":true,"workouts":[{"id":"ganzkoerper-einsteiger-3:a","position":1,"title":"Ganzkörper A","exercises":[{"id":"ganzkoerper-einsteiger-3:a:1","position":1,"notes":null,"exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge mit Langhantel","sets":3,"reps":5,"rest_seconds":180,"duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10},"warmup_sets":[]},{"id":"ganzkoerper-einsteiger-3:a:2","position":2,"notes":null,"exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press - Medium Grip","exercise_name_de":"Bankdrücken mit Langhantel, mittlerer Griff","sets":3,"reps":5,"rest_seconds":180,"duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10},"warmup_sets":[]},{"id":"ganzkoerper-einsteiger-3:a:3","position":3,"notes":null,"exercise_id":"wide-grip-lat-pulldown","exercise_name":"Wide-Grip Lat Pulldown","exercise_name_de":"Latziehen mit breitem Griff","sets":3,"reps":8,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"main":false,"progression":{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10},"warmup_sets":[]},{"id":"ganzkoerper-einsteiger-3:a:4","position":4,"notes":null,"exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz","sets":3,"reps":1,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null,"main":false,"progression":{"kind":"none"},"warmup_sets":[]}]},{"id":"ganzkoerper-einsteiger-3:b","position":2,"title":"Ganzkörper B","exercises":[{"id":"ganzkoerper-einsteiger-3:b:1","position":1,"notes":null,"exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge mit Langhantel","sets":3,"reps":5,"rest_seconds":180,"duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10},"warmup_sets":[]},{"id":"ganzkoerper-einsteiger-3:b:2","position":2,"notes":null,"exercise_id":"standing-military-press","exercise_name":"Standing Military Press","exercise_name_de":"Schulterdrücken mit Langhantel, stehend","sets":3,"reps":5,"rest_seconds":180,"duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10},"warmup_sets":[]},{"id":"ganzkoerper-einsteiger-3:b:3","position":3,"notes":null,"exercise_id":"romanian-deadlift","exercise_name":"Romanian Deadlift","exercise_name_de":"Rumänisches Kreuzheben","sets":3,"reps":8,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10},"warmup_sets":[]},{"id":"ganzkoerper-einsteiger-3:b:4","position":4,"notes":null,"exercise_id":"seated-cable-rows","exercise_name":"Seated Cable Rows","exercise_name_de":"Rudern sitzend am Kabelzug","sets":3,"reps":8,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"main":false,"progression":{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10},"warmup_sets":[]}]}]}]}
"""#

/// The example run of issue #68, section 5, completed with a summary.
let completedRunJSON = #"""
{"run":{"id":"r1","client_request_id":"app-91aa","program_id":"ganzkoerper-einsteiger-3","title":"Ganzkörper Einsteiger","status":"completed",
 "weekdays":[1,3,5],"progressive":true,"sessions_per_week":3,"weeks":8,"deload_week":null,"sessions_done":24,"sessions_total":24,
 "started_on":"2026-10-05","finished_on":"2026-11-30","next":null,
 "workouts":[{"title":"Ganzkörper A","exercise_ids":["barbell-squat"]}],
 "exercises":[{"exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge mit Langhantel","sets":3,"reps":5,"rest_seconds":180,
   "duration_s":null,"distance_m":null,"level":null,"main":true,"progression":{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10},
   "warmup_sets":[],"start_weight_kg":60,"weight_kg":100,"last_lifted_kg":97.5,"fail_streak":0}],
 "summary":{"sessions_done":24,"volume_kg":41250,"lifts":[{"exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge mit Langhantel",
   "start_weight_kg":60,"last_lifted_kg":97.5,"gained_kg":37.5}]},
 "created_at":"2026-10-05T08:00:00.000Z","updated_at":"2026-11-30T08:00:00.000Z"}}
"""#

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try MakarraJSON.decode(type, from: Data(json.utf8))
}

struct ProgramDecodingTests {
    @Test func decodesTheBuiltinProgramFromProd() throws {
        let list = try decode(ProgramList.self, builtinProgramsJSON)
        let program = try #require(list.programs.first)
        #expect(program.id == "ganzkoerper-einsteiger-3")
        #expect(program.builtin)
        #expect(program.experience == .beginner)
        #expect(program.equipment == .gym)
        #expect(program.sessionsTotal == 24)
        #expect(program.nextProgramID == "oberkoerper-unterkoerper-4")
        #expect(program.workouts.map(\.title) == ["Ganzkörper A", "Ganzkörper B"])
        let squat = try #require(program.workouts.first?.exercises.first)
        #expect(squat.displayName == "Kniebeuge mit Langhantel")
        #expect(squat.progression == .linear(incrementKg: 5, deloadAfter: 3, deloadPercent: 10))
        #expect(program.mainExercises.map(\.exerciseID).first == "barbell-squat")
        #expect(Set(program.mainExercises.map(\.exerciseID)).count == program.mainExercises.count)
    }

    @Test func skipsAProgramWithUnknownEquipment() throws {
        let json = builtinProgramsJSON.replacingOccurrences(of: #""equipment":"gym""#, with: #""equipment":"kettlebells""#)
        #expect(try decode(ProgramList.self, json).programs.isEmpty)
    }

    @Test func unknownRuleExperienceAndStatusDecodeAsUnknown() throws {
        let json = builtinProgramsJSON
            .replacingOccurrences(of: #""experience":"beginner""#, with: #""experience":"advanced""#)
            .replacingOccurrences(of: #"{"kind":"linear","increment_kg":5,"deload_after":3,"deload_percent":10}"#, with: #"{"kind":"wave","steps":[1,2]}"#)
        let program = try #require(try decode(ProgramList.self, json).programs.first)
        #expect(program.experience == .unknown)
        #expect(program.workouts.first?.exercises.first?.progression == .unknown)
        let run = completedRunJSON.replacingOccurrences(of: #""status":"completed""#, with: #""status":"paused""#)
        #expect(try decode(CurrentProgramRun.self, run).run?.status == .unknown)
    }

    @Test func decodesTheDoubleRule() throws {
        let rule = try decode(ProgressionRule.self, #"{"kind":"double","rep_min":8,"rep_max":12,"increment_kg":2.5,"deload_after":3,"deload_percent":10}"#)
        #expect(rule == .double(repMin: 8, repMax: 12, incrementKg: 2.5, deloadAfter: 3, deloadPercent: 10))
    }

    @Test func decodesACompletedRunWithItsSummary() throws {
        let run = try #require(try decode(CurrentProgramRun.self, completedRunJSON).run)
        #expect(run.status == .completed)
        #expect(run.weekdays == [.monday, .wednesday, .friday])
        #expect(run.next == nil)
        #expect(run.summary?.volumeKg == 41250)
        #expect(run.summary?.lifts.first?.gainedKg == 37.5)
        #expect(run.exercises.first?.lastLiftedKg == 97.5)
    }

    @Test func noRunIsNull() throws {
        #expect(try decode(CurrentProgramRun.self, #"{"run":null}"#).run == nil)
        #expect(throws: MalformedPayload.self) { try decode(CurrentProgramRun.self, "{}") }
    }

    @Test func planDecodesWithAndWithoutProgramFields() throws {
        let base = #"{"id":"p1","client_request_id":null,"planned_on":"2026-12-04","title":"Ganzkörper A","notes":"Trainingsplan","status":"planned","session_id":null,"exercises":[],"created_at":"2026-12-03T08:00:00.000Z","updated_at":"2026-12-03T08:00:00.000Z""#
        let old = try decode(Plan.self, base + "}")
        #expect(old.programRunID == nil && old.programSession == nil)
        let fresh = try decode(Plan.self, base + #","program_run_id":"r1","program_session":4}"#)
        #expect(fresh.programRunID == "r1")
        #expect(fresh.programSession == 4)
        let outside = try decode(Plan.self, base + #","program_run_id":null,"program_session":null}"#)
        #expect(outside.programRunID == nil)
    }
}

struct ProgramBodyTests {
    private func json<T: Encodable>(_ value: T) throws -> String {
        String(decoding: try MakarraJSON.encode(value), as: UTF8.self)
    }

    @Test func startBodyOmitsEmptyWeightsAndReplace() throws {
        let body = NewProgramRunBody(clientRequestID: "app-1", source: .program(id: "ganzkoerper-einsteiger-3"), weekdays: [], progressive: true, startWeights: [], replace: false)
        #expect(try json(body) == #"{"client_request_id":"app-1","program_id":"ganzkoerper-einsteiger-3","progressive":true,"weekdays":[]}"#)
    }

    @Test func repeatBodyNamesTheRunAndReplaces() throws {
        let body = NewProgramRunBody(clientRequestID: "app-2", source: .repeating(runID: "r1"), weekdays: [.monday], progressive: false,
                                     startWeights: [StartWeight(exerciseID: "barbell-squat", weightKg: 60)], replace: true)
        #expect(try json(body) == #"{"client_request_id":"app-2","progressive":false,"repeat_of":"r1","replace":true,"start_weights":[{"exercise_id":"barbell-squat","weight_kg":60}],"weekdays":[1]}"#)
    }

    @Test func patchesSendOneField() throws {
        #expect(try json(ProgramRunPatch.end) == #"{"status":"ended"}"#)
        #expect(try json(ProgramRunPatch.dismiss) == #"{"dismissed":true}"#)
        #expect(try json(ProgramRunPatch.weekdays([.friday, .monday])) == #"{"weekdays":[1,5]}"#)
        #expect(try json(ProgramRunPatch.progressive(false)) == #"{"progressive":false}"#)
    }

    @Test func composerBodyWritesANullDeloadWeek() throws {
        let body = NewProgramBody(clientRequestID: "app-3", title: "Mein Plan", sessionsPerWeek: 2, weeks: 6, deloadWeek: nil,
                                  workouts: [.init(title: "Beine", templateID: "t1")])
        #expect(try json(body) == #"{"client_request_id":"app-3","deload_week":null,"sessions_per_week":2,"title":"Mein Plan","weeks":6,"workouts":[{"template_id":"t1","title":"Beine"}]}"#)
    }
}
