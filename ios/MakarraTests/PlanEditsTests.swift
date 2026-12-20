import Foundation
import Testing
@testable import Makarra

/// The pre-start editor and the one-off move read the same plan shapes the server sends.
@Suite("Plan edits")
struct PlanEditsTests {
    @Test func editDraftKeepsExercisesSetsAndGroups() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(planJSON(id: "p1", day: "2026-12-16").utf8))
        let draft = PlanDraft.from(plan)

        #expect(draft.title == "Ganzkörper B")
        #expect(draft.date == CalendarDate("2026-12-16"))
        #expect(draft.items.map(\.name) == ["Bankdrücken", "Plank"])
        #expect(draft.items.map(\.setCount) == [3, 2])
        #expect(draft.items[0].reps == 8)
        #expect(draft.items[0].weightKg == 60)
        #expect(draft.items[0].superset == 1)
        #expect(draft.items[0].warmups.count == 1)
        #expect(draft.items[1].isTimed)
        #expect(draft.items[1].holdSeconds == 30)
    }

    @Test func moveStaysInsideTheWeekFromToday() throws {
        let week = PlanWeek(start: try #require(CalendarDate("2026-12-14")))
        let today = try #require(CalendarDate("2026-12-16"))
        let plan = try decodePlan(id: "p1", day: "2026-12-16")
        let move = PlanMove(plan: plan, today: today, week: week, plans: [plan])

        let end = try #require(CalendarDate("2026-12-20"))
        let monday = try #require(CalendarDate("2026-12-15"))
        let nextWeek = try #require(CalendarDate("2026-12-21"))
        let thursday = try #require(CalendarDate("2026-12-17"))
        #expect(move.days.first == today)
        #expect(move.days.last == end)
        #expect(move.problem(for: monday) == .beforeToday)
        #expect(move.problem(for: nextWeek) == .outsideWeek)
        #expect(move.problem(for: thursday) == nil)
    }

    @Test func moveBlocksTheSameSeriesOnTheTargetDayOnly() throws {
        let week = PlanWeek(start: try #require(CalendarDate("2026-12-14")))
        let today = try #require(CalendarDate("2026-12-16"))
        let plan = try decodePlan(id: "p1", day: "2026-12-16", requestID: "routine:t1:2026-12-16")
        let sibling = try decodePlan(id: "p2", day: "2026-12-17", requestID: "routine:t1:2026-12-17")
        let independent = try decodePlan(id: "p3", day: "2026-12-17", requestID: "routine:t2:2026-12-17")
        let move = PlanMove(plan: plan, today: today, week: week, plans: [plan, sibling, independent])

        let thursday = try #require(CalendarDate("2026-12-17"))
        #expect(move.problem(for: thursday) == .sameSeriesOnDay("Ganzkörper B"))

        let other = PlanMove(plan: plan, today: today, week: week, plans: [plan, independent])
        #expect(other.problem(for: thursday) == nil)
    }

    @Test func moveNeverOvertakesTheNextSession() throws {
        let week = PlanWeek(start: try #require(CalendarDate("2026-12-14")))
        let today = try #require(CalendarDate("2026-12-16"))
        let plan = try decodePlan(id: "p1", day: "2026-12-16", run: "r1", session: 3)
        let next = try decodePlan(id: "p2", day: "2026-12-18", run: "r1", session: 4)
        let move = PlanMove(plan: plan, today: today, week: week, plans: [plan, next])

        let saturday = try #require(CalendarDate("2026-12-19"))
        let thursday = try #require(CalendarDate("2026-12-17"))
        #expect(move.problem(for: saturday) == .overtakesNext("Ganzkörper B"))
        #expect(move.problem(for: thursday) == nil)
    }
}

/// One plan shaped like openapi.json's `Plan`, with the fields these tests vary.
private func planJSON(
    id: String,
    day: String,
    requestID: String? = nil,
    run: String? = nil,
    session: Int? = nil
) -> String {
    let request = requestID.map { "\"client_request_id\":\"\($0)\"," } ?? "\"client_request_id\":null,"
    let runFields = run.map { "\"program_run_id\":\"\($0)\",\"program_session\":\(session ?? 1)," } ?? ""
    return #"""
    {"id":"\#(id)",\#(request)"planned_on":"\#(day)","title":"Ganzkörper B","notes":null,"status":"planned","session_id":null,\#(runFields)
     "exercises":[
      {"id":"\#(id)-e1","exercise_id":"bench","exercise_name":"Bench Press","exercise_name_de":"Bankdrücken","position":1,"notes":null,"superset":1,
       "warmup_sets":[{"id":"\#(id)-w1","set_number":1,"reps":10,"weight_kg":40,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null,"warmup":true}],
       "sets":[{"id":"\#(id)-s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null},
               {"id":"\#(id)-s2","set_number":2,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null},
               {"id":"\#(id)-s3","set_number":3,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null}],
       "exercise_measure":null,"exercise_equipment":"barbell"},
      {"id":"\#(id)-e2","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":null,"position":2,"notes":null,
       "sets":[{"id":"\#(id)-s4","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":30,"distance_m":null,"level":null},
               {"id":"\#(id)-s5","set_number":2,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":30,"distance_m":null,"level":null}],
       "exercise_measure":"time"}
     ],
     "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
    """#
}

private func decodePlan(
    id: String,
    day: String,
    requestID: String? = nil,
    run: String? = nil,
    session: Int? = nil
) throws -> Plan {
    try MakarraJSON.decode(Plan.self, from: Data(planJSON(id: id, day: day, requestID: requestID, run: run, session: session).utf8))
}
