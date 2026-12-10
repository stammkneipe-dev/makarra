import Foundation
import Testing
@testable import Makarra

// Issue #228, option A: a finished plan workout shows the plan's undone exercises as "nicht gemacht".

private func entry(_ id: String, _ exercise: String, position: Int, superset: Int? = nil) -> String {
    let group = superset.map { #","superset":\#($0)"# } ?? ""
    return #"{"id":"\#(id)","exercise_id":"\#(exercise)","exercise_name":"\#(exercise)","exercise_name_de":null,"position":\#(position),"notes":null\#(group),"sets":[{"id":"s-\#(id)","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null}]}"#
}

private func planned(_ id: String, _ exercise: String, position: Int, superset: Int? = nil) -> String {
    let group = superset.map { #","superset":\#($0)"# } ?? ""
    return #"{"id":"\#(id)","exercise_id":"\#(exercise)","exercise_name":"\#(exercise)","exercise_name_de":null,"position":\#(position),"notes":null\#(group),"exercise_measure":"reps","sets":[{"id":"ps-\#(id)","set_number":1,"reps":10,"weight_kg":40,"rest_seconds":90,"duration_s":null,"distance_m":null,"level":null}]}"#
}

private func entries(_ items: [String]) throws -> [WorkoutExercise] {
    try MakarraJSON.decode([WorkoutExercise].self, from: Data(("[" + items.joined(separator: ",") + "]").utf8))
}

private func plan(_ items: [String], sessionID: String? = "w1") throws -> Plan {
    let session = sessionID.map { #""\#($0)""# } ?? "null"
    let json = #"{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Oberkörper A","notes":null,"status":"done","session_id":\#(session),"exercises":[\#(items.joined(separator: ","))],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#
    return try MakarraJSON.decode(Plan.self, from: Data(json.utf8))
}

private func labels(_ rows: [DetailEntry]) -> [String] {
    rows.map { row in
        switch row {
        case .done(let entry): entry.exerciseID
        case .notDone(let planned): "-" + planned.exerciseID
        }
    }
}

struct PlannedEntriesTests {
    @Test func allDoneShowsTheEntriesOnly() throws {
        let logged = try entries([entry("e1", "bench", position: 1), entry("e2", "row", position: 2)])
        let rows = PlannedEntries.merge(logged, plan: try plan([planned("pe1", "bench", position: 1), planned("pe2", "row", position: 2)]))
        #expect(rows == logged.map(DetailEntry.done))
    }

    @Test func anUndoneExerciseSitsWhereThePlanHasIt() throws {
        let logged = try entries([entry("e1", "bench", position: 1), entry("e3", "curl", position: 2)])
        let rows = PlannedEntries.merge(logged, plan: try plan([
            planned("pe1", "bench", position: 1), planned("pe2", "row", position: 2), planned("pe3", "curl", position: 3),
        ]))
        #expect(labels(rows) == ["bench", "-row", "curl"])
        guard case .notDone(let undone) = rows[1] else { Issue.record("row 2 is not undone"); return }
        #expect(undone.id == "pe2")
    }

    @Test func undoneExercisesBeforeTheFirstDoneOneComeFirst() throws {
        let logged = try entries([entry("e2", "row", position: 1)])
        let rows = PlannedEntries.merge(logged, plan: try plan([planned("pe1", "bench", position: 1), planned("pe2", "row", position: 2)]))
        #expect(labels(rows) == ["-bench", "row"])
    }

    @Test func withoutAPlanTheEntriesStayAsToday() throws {
        let logged = try entries([entry("e1", "bench", position: 1)])
        #expect(PlannedEntries.merge(logged, plan: nil) == logged.map(DetailEntry.done))
    }

    @Test func theLoggedOrderIsKeptAndExtraEntriesStay() throws {
        // Done in another order than planned, plus a free exercise the plan does not have.
        let logged = try entries([entry("e1", "row", position: 1), entry("e2", "dip", position: 2), entry("e3", "bench", position: 3)])
        let rows = PlannedEntries.merge(logged, plan: try plan([
            planned("pe1", "bench", position: 1), planned("pe2", "row", position: 2), planned("pe3", "curl", position: 3),
        ]))
        #expect(labels(rows) == ["row", "-curl", "dip", "bench"])
    }

    @Test func aRepeatedPlanExerciseNeedsTwoEntries() throws {
        let logged = try entries([entry("e1", "bench", position: 1)])
        let rows = PlannedEntries.merge(logged, plan: try plan([planned("pe1", "bench", position: 1), planned("pe2", "bench", position: 2)]))
        #expect(rows.map(\.id) == ["done:e1", "planned:pe2"])
    }

    @Test func supersetNumbersAreKept() throws {
        let logged = try entries([entry("e1", "bench", position: 1, superset: 1)])
        let rows = PlannedEntries.merge(logged, plan: try plan([
            planned("pe1", "bench", position: 1, superset: 1), planned("pe2", "row", position: 2, superset: 1),
        ]))
        guard case .done(let done) = rows.first, case .notDone(let undone) = rows.last else {
            Issue.record("expected a done then an undone row")
            return
        }
        #expect(rows.count == 2)
        #expect(done.superset == 1)
        #expect(undone.superset == 1)
    }

    @Test func findsThePlanBySessionID() throws {
        let other = try plan([], sessionID: "w2")
        let linked = try plan([], sessionID: "w1")
        let open = try plan([], sessionID: nil)
        #expect(PlannedEntries.plan(of: "w1", in: [open, other, linked]) == linked)
        #expect(PlannedEntries.plan(of: "w3", in: [open, other, linked]) == nil)
    }

    @Test func aPlannedSetIsAddedAsPlanned() throws {
        let set = try #require(try plan([planned("pe1", "bench", position: 1)]).exercises.first?.sets.first)
        #expect(PlannedEntries.newSet(set, timed: false) == .strength(reps: 10, weightKg: 40))
    }
}
