import Foundation
import Testing
@testable import Makarra

private let sessionsJSON = #"""
{"sessions":[
 {"id":"w2","client_request_id":null,"performed_on":"2026-11-28","type":"strength","notes":null,"created_at":"2026-11-28T18:00:00.000Z","updated_at":"2026-11-28T18:00:00.000Z",
  "exercises":[{"id":"e3","exercise_id":"pullups","exercise_name":"Pullups","exercise_name_de": null,"position":1,"notes":null,"sets":[]},
               {"id":"e4","exercise_id":"bench","exercise_name":"Bench","exercise_name_de": null,"position":2,"notes":null,"sets":[]}]},
 {"id":"r1","client_request_id":null,"performed_on":"2026-11-27","type":"bike","notes":null,"duration_min":45,"distance_km":null,"kcal":null,"created_at":"2026-11-27T18:00:00.000Z","updated_at":"2026-11-27T18:00:00.000Z"},
 {"id":"w1","client_request_id":null,"performed_on":"2026-11-25","type":"strength","notes":null,"created_at":"2026-11-25T18:00:00.000Z","updated_at":"2026-11-25T18:00:00.000Z",
  "exercises":[{"id":"e1","exercise_id":"bench","exercise_name":"Bench","exercise_name_de": null,"position":1,"notes":null,"sets":[]},
               {"id":"e2","exercise_id":"row","exercise_name":"Row","exercise_name_de": null,"position":2,"notes":null,"sets":[]}]}
]}
"""#

private let historyJSON = #"""
{"exercise":{"id":"bench","user_id":null,"name":"Bench","muscle_group":"chest","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"},
 "entries":[
  {"session_id":"w3","performed_on":"2026-11-30","sets":[{"id":"a","set_number":1,"reps":8,"weight_kg":62.5},{"id":"b","set_number":2,"reps":6,"weight_kg":62.5}]},
  {"session_id":"w2","performed_on":"2026-11-27","sets":[{"id":"c","set_number":1,"reps":10,"weight_kg":60}]},
  {"session_id":"w1","performed_on":"2026-11-24","sets":[]}
 ]}
"""#

struct KraftStatsTests {
    @Test func ringFractionCapsAtFullAndHandlesAZeroTarget() {
        #expect(KraftStats.ringFraction(done: 2, target: 3) == 2.0 / 3.0)
        #expect(KraftStats.ringFraction(done: 5, target: 3) == 1)
        #expect(KraftStats.ringFraction(done: 0, target: 0) == 1)
    }

    @Test func listsTrainedExercisesMostRecentFirstAndOnce() throws {
        let list = try MakarraJSON.decode(WorkoutList.self, from: Data(sessionsJSON.utf8))
        #expect(KraftStats.trainedExercises(list.sessions).map(\.id) == ["pullups", "bench", "row"])
    }

    @Test func plotsTheHeaviestSetOldestFirstAndSkipsEmptySessions() throws {
        let history = try MakarraJSON.decode(ExerciseHistory.self, from: Data(historyJSON.utf8))
        let points = KraftStats.progressPoints(history)
        #expect(points.map(\.sessionID) == ["w2", "w3"])
        #expect(points.last?.weightKg == 62.5)
        #expect(points.last?.reps == 8)
    }

    @Test func limitsThePlotToTheLatestSessions() throws {
        let history = try MakarraJSON.decode(ExerciseHistory.self, from: Data(historyJSON.utf8))
        #expect(KraftStats.progressPoints(history, limit: 1).map(\.sessionID) == ["w3"])
    }

    @Test func writesOneSuggestionPerProgressionKind() {
        #expect(KraftStats.suggestion(.noHistory(sets: 3, reps: 8)).symbol == "sparkles")
        #expect(KraftStats.suggestion(.addWeight(weightKg: 62.5, reps: 8, sets: 3)).text.contains("3 × 8"))
        #expect(KraftStats.suggestion(.addReps(weightKg: 60, targets: [])).symbol == "arrow.up")
        #expect(KraftStats.suggestion(.repeat(sets: [])).text == "Letzte Sätze wiederholen")
    }
}
