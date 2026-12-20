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

    @Test func editDraftRoundtripsVariableSetsAndTimedHolds() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(variablePlanJSON().utf8))
        let draft = PlanDraft.from(plan)
        let rebuilt = draft.items.map(\.body)

        #expect(rebuilt[0].sets == [
            .strength(reps: 8, weightKg: 60, restSeconds: 120),
            .strength(reps: 10, weightKg: 65, restSeconds: 90),
            .strength(reps: 12, weightKg: 70, restSeconds: 60),
        ])
        #expect(rebuilt[1].sets == [
            .hold(seconds: 30, weightKg: nil, restSeconds: 60),
            .hold(seconds: 45, weightKg: 5, restSeconds: 45),
        ])
        #expect(rebuilt[0].superset == 1)
        #expect(rebuilt[0].warmupSets.count == 1)
    }

    @Test func replacingAnExerciseKeepsTheShapeButDropsWeightsAndWarmups() {
        var item = PlanItem(
            exerciseID: "bench",
            name: "Bankdrücken",
            targets: .strength([.init(reps: 8, weightKg: 60, restSeconds: 120), .init(reps: 8, weightKg: 60, restSeconds: 120)]),
            warmups: [.init(reps: 10, weightKg: 40, restSeconds: 60)])
        item.replace(with: TestExercise(id: "row", name: "Rudern", kind: .strength, measure: .reps))
        #expect(item.exerciseID == "row")
        #expect(item.setCount == 2)
        #expect(item.reps == 8)
        #expect(item.restSeconds == 120)
        #expect(item.weightKg == nil)
        #expect(item.warmups.isEmpty)

        var timed = PlanItem(
            exerciseID: "plank",
            name: "Unterarmstütz",
            targets: .hold([.init(seconds: 30, weightKg: 5, restSeconds: 60)]))
        timed.replace(with: TestExercise(id: "carry", name: "Tragen", kind: .strength, measure: .time))
        #expect(timed.isTimed)
        #expect(timed.holdSeconds == 30)
        #expect(timed.weightKg == nil)

        var cardio = PlanItem(
            exerciseID: "rower",
            name: "Rudergerät",
            targets: .cardio([.init(interval: .starter, restSeconds: 0)]))
        cardio.replace(with: TestExercise(id: "bike", name: "Rad", kind: .cardio, measure: .reps))
        #expect(cardio.isCardio)
        #expect(cardio.setCount == 1)
    }

    @Test func weekScopeIsTheCurrentBerlinMonday() throws {
        let today = try #require(CalendarDate("2026-12-16"))
        #expect(PlanSeriesScope.week.weekStart(today: today) == CalendarDate("2026-12-14"))
        #expect(PlanSeriesScope.permanent.weekStart(today: today) == nil)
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

/// A plan with per-set differences and a timed exercise, so an untouched edit must keep them.
private func variablePlanJSON() -> String {
    #"""
    {"id":"pv","client_request_id":null,"planned_on":"2026-12-16","title":"Ganzkörper B","notes":null,"status":"planned","session_id":null,
     "exercises":[
      {"id":"pv-e1","exercise_id":"bench","exercise_name":"Bench Press","exercise_name_de":"Bankdrücken","position":1,"notes":null,"superset":1,
       "warmup_sets":[{"id":"pv-w1","set_number":1,"reps":10,"weight_kg":40,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null,"warmup":true}],
       "sets":[
        {"id":"pv-s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null},
        {"id":"pv-s2","set_number":2,"reps":10,"weight_kg":65,"rest_seconds":90,"duration_s":null,"distance_m":null,"level":null},
        {"id":"pv-s3","set_number":3,"reps":12,"weight_kg":70,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null}],
       "exercise_measure":"reps","exercise_equipment":"barbell"},
      {"id":"pv-e2","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":null,"position":2,"notes":null,
       "sets":[
        {"id":"pv-s4","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":30,"distance_m":null,"level":null},
        {"id":"pv-s5","set_number":2,"reps":1,"weight_kg":5,"rest_seconds":45,"duration_s":45,"distance_m":null,"level":null}],
       "exercise_measure":"time"}],
     "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
    """#
}

/// The least a `PlanItem` replace needs from a catalog row.
private struct TestExercise: ExerciseRow {
    let id: String
    let name: String
    let kind: ExerciseKind
    let measure: ExerciseMeasure

    var userID: String? { nil }
    var muscleGroup: String { "chest" }
    var videoURL: String? { nil }
    var nameDE: String? { nil }
    var imageCount: Int { 0 }
    var muscles: ExerciseMuscles { ExerciseMuscles(elements: []) }
    var equipmentRaw: String? { nil }
    var notes: String? { nil }
    var archivedAt: Date? { nil }
    var measureRaw: String? { measure.rawValue }
    var localizedName: String? { nil }
}
