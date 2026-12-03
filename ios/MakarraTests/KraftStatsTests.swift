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
  {"session_id":"w3","performed_on":"2026-11-30","sets":[{"id":"a","set_number":1,"reps":8,"weight_kg":62.5,"duration_s":null,"distance_m":null,"level":null},{"id":"b","set_number":2,"reps":6,"weight_kg":62.5,"duration_s":null,"distance_m":null,"level":null}]},
  {"session_id":"w2","performed_on":"2026-11-27","sets":[{"id":"c","set_number":1,"reps":10,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null}]},
  {"session_id":"w1","performed_on":"2026-11-24","sets":[]}
 ]}
"""#

struct KraftStatsTests {
    @Test func ringFractionCapsAtFullAndHandlesAZeroTarget() {
        #expect(KraftStats.ringFraction(done: 2, target: 3) == 2.0 / 3.0)
        #expect(KraftStats.ringFraction(done: 5, target: 3) == 1)
        #expect(KraftStats.ringFraction(done: 0, target: 0) == 1)
    }

    @Test func marksEachDayOfTheWeekWithItsKindsOfTraining() throws {
        let list = try MakarraJSON.decode(WorkoutList.self, from: Data(sessionsJSON.utf8))
        let days = KraftStats.weekDays(list.sessions, today: try #require(CalendarDate("2026-11-27")))
        #expect(days.map(\.short) == ["Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"])
        #expect(days.first?.date.description == "2026-11-23")
        #expect(days.map(\.strength) == [false, false, true, false, false, true, false])
        #expect(days.map(\.bike) == [false, false, false, false, true, false, false])
        #expect(days.map(\.timing) == [.past, .past, .past, .past, .today, .future, .future])
    }

    @Test func readsTheWeekAsOneSentence() throws {
        let list = try MakarraJSON.decode(WorkoutList.self, from: Data(sessionsJSON.utf8))
        let days = KraftStats.weekDays(list.sessions, today: try #require(CalendarDate("2026-11-28")))
        #expect(KraftStats.weekAccessibilityLabel(days) == "Diese Woche: Mittwoch Kraft, Freitag Rad, Samstag Kraft")
        let empty = KraftStats.weekDays([], today: try #require(CalendarDate("2026-11-28")))
        #expect(KraftStats.weekAccessibilityLabel(empty) == "Diese Woche: noch kein Training")
    }

    @Test func marksOpenPlansFromTodayOn() throws {
        let list = try MakarraJSON.decode(WorkoutList.self, from: Data(sessionsJSON.utf8))
        func plan(_ day: String, _ status: String) -> String {
            #"{"id":"p\#(day)","client_request_id":null,"planned_on":"\#(day)","title":"A","notes":null,"status":"\#(status)","session_id":null,"exercises":[],"created_at":"2026-11-20T08:00:00.000Z","updated_at":"2026-11-20T08:00:00.000Z"}"#
        }
        let plansJSON = #"{"plans":["# + [plan("2026-11-24", "planned"), plan("2026-11-28", "planned"), plan("2026-11-29", "planned"), plan("2026-11-27", "skipped")].joined(separator: ",") + "]}"
        let plans = try MakarraJSON.decode(PlanList.self, from: Data(plansJSON.utf8)).plans
        let days = KraftStats.weekDays(list.sessions, planned: plans, today: try #require(CalendarDate("2026-11-27")))
        // Tuesday is past, Friday's plan is skipped, Saturday already has strength.
        #expect(days.map(\.planned) == [false, false, false, false, false, false, true])
        #expect(KraftStats.weekAccessibilityLabel(days) == "Diese Woche: Mittwoch Kraft, Freitag Rad, Samstag Kraft, Sonntag geplant")
    }

    @Test func numbersIsoWeeksAcrossTheYearBoundary() throws {
        let weeks: [(String, Int)] = [
            ("2026-11-30", 49), ("2026-12-28", 53), ("2027-01-03", 53), ("2027-01-04", 1),
            ("2024-12-30", 1), ("2026-01-01", 1), ("2021-01-03", 53),
        ]
        for (text, number) in weeks {
            #expect(KraftStats.isoWeekNumber(try #require(CalendarDate(text))) == number, "\(text)")
        }
    }

    @Test func labelsWeekBarsWithTheCalendarWeek() throws {
        let response = try MakarraJSON.decode(WeeksResponse.self, from: Data(Fixture.weeks.utf8))
        #expect(response.weeks.map(KraftStats.weekLabel) == ["KW 47", "KW 48", "KW 49"])
        #expect(response.weeks.map(KraftStats.barAccessibilityLabel) == [
            "KW 47: 3 Krafttrainings", "KW 48: 0 Krafttrainings", "KW 49: 2 Krafttrainings",
        ])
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

private let e1rmHistoryJSON = #"""
{"exercise":{"id":"bench","user_id":null,"name":"Bench","muscle_group":"chest","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"},
 "entries":[
  {"session_id":"w2","performed_on":"2026-11-30","sets":[{"id":"a","set_number":1,"reps":6,"weight_kg":70,"duration_s":null,"distance_m":null,"level":null}],"e1rm":{"e1rm_kg":84,"set_number":1,"reps":6,"weight_kg":70}},
  {"session_id":"w1","performed_on":"2026-11-27","sets":[{"id":"c","set_number":1,"reps":20,"weight_kg":40,"duration_s":null,"distance_m":null,"level":null}],"e1rm":null}
 ]}
"""#

struct OneRepMaxTests {
    private let de = Locale(identifier: "de_DE")

    @Test func progressPointsCarryTheEstimate() throws {
        let history = try MakarraJSON.decode(ExerciseHistory.self, from: Data(e1rmHistoryJSON.utf8))
        let points = KraftStats.progressPoints(history)
        #expect(points.map(\.e1rmKg) == [nil, 84])
        #expect(points.compactMap { KraftStats.value($0, metric: .e1rm) } == [84])
        #expect(points.compactMap { KraftStats.value($0, metric: .heaviest) } == [40, 70])
    }

    @Test func historyWithoutE1rmStillDecodes() throws {
        let history = try MakarraJSON.decode(ExerciseHistory.self, from: Data(historyJSON.utf8))
        #expect(history.entries.allSatisfy { $0.e1rm == nil })
    }

    @Test func writesTheEstimateAndItsSourceSet() {
        #expect(KraftStats.e1rmText(84, locale: de) == "84 kg")
        #expect(KraftStats.e1rmText(116.67, locale: de) == "116,7 kg")
        #expect(KraftStats.e1rmSource(weightKg: 70, reps: 6, locale: de) == "aus 70 kg × 6")
        #expect(KraftStats.e1rmSource(weightKg: 62.5, reps: 8, locale: de) == "aus 62,5 kg × 8")
    }

    @Test func progressionOverviewDecodesWithAndWithoutLastE1rm() throws {
        let old = try MakarraJSON.decode(ProgressionOverview.self, from: Data(Fixture.progressionOverview.utf8))
        #expect(old.exercises.allSatisfy { $0.lastE1rmKg == nil })
        let withField = Fixture.progressionOverview.replacingOccurrences(
            of: #""sessions_in_window""#, with: #""last_e1rm_kg": 84, "sessions_in_window""#)
        let new = try MakarraJSON.decode(ProgressionOverview.self, from: Data(withField.utf8))
        #expect(new.exercises.allSatisfy { $0.lastE1rmKg == 84 })
        #expect(new.exercises.first.flatMap { KraftStats.lastE1rm($0, locale: de) } == "1RM geschätzt 84 kg")
    }
}
