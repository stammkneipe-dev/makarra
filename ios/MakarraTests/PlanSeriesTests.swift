import Foundation
import Testing
@testable import Makarra

/// The plan-editing contract: additive plan fields, the capability probe, series preview, and the
/// bodies the app sends. Shapes come from makarra-plan-api.md version 1.
@Suite("Plan editing contract")
struct PlanSeriesTests {
    @Test func capabilityReadsWeekScopeAndDefaultsItOff() throws {
        let full = try MakarraJSON.decode(PlanEditingEnvelope.self, from: Data(#"""
        {"plan_editing":{"version":1,"start":true,"cancel":true,"move":true,"edit_exercises":true,
         "series_preview":true,"series_apply":true,"week_scope":true,"revision":"updated_at"}}
        """#.utf8))
        #expect(full.planEditing?.weekScope == true)

        let older = try MakarraJSON.decode(PlanEditingEnvelope.self, from: Data(#"""
        {"plan_editing":{"version":1,"start":true,"cancel":true,"move":true,"edit_exercises":true,
         "series_preview":true,"series_apply":true,"revision":"updated_at"}}
        """#.utf8))
        #expect(older.planEditing?.weekScope == false)
    }

    @Test func workerPreviewFixtureWithSkipAndExerciseEchoDecodes() throws {
        let envelope = try MakarraJSON.decode(PlanSeriesPreviewEnvelope.self, from: Data(#"""
        {"preview":{"source":{"kind":"program","id":"r1","title":"Ganzkörper A/B"},
         "change":{"kind":"exercises","plan_id":"p1","exercises":[{"exercise_id":"bench-press","sets":[{"reps":8,"weight_kg":60,"rest_seconds":120}]}]},
         "week_start":null, "skip_plan_ids":[], "revision":"9f2c","today":"2026-12-20",
         "entries":[
          {"plan_id":"p1","action":"move","reason":"weekday_changed","from_on":"2026-12-23","to_on":"2026-12-22","from_weekday":3,"to_weekday":2,"title":"Ganzkörper B","program_session":9},
          {"plan_id":"p7","action":"skip","reason":"explicit","from_on":"2026-12-24","to_on":"2026-12-24","from_weekday":4,"to_weekday":4,"title":"Ganzkörper A","program_session":10}],
         "creates":[], "conflicts":[], "summary":{"move":1,"edit":0,"keep":0,"create":0,"conflicts":0}}}
        """#.utf8))
        let preview = envelope.preview
        #expect(preview.source.sourceID == "r1")
        #expect(preview.change.kind == "exercises")
        #expect(preview.change.planID == "p1")
        #expect(preview.entries.last?.action == "skip")
        #expect(preview.entries.last?.reason == "explicit")
        #expect(preview.entries.last?.toOn == preview.entries.last?.fromOn)
        #expect(preview.today == CalendarDate("2026-12-20"))
    }

    @Test func workerAppliedFixtureRepeatsSkipsAndToleratesAnOlderOne() throws {
        let applied = try MakarraJSON.decode(PlanSeriesAppliedEnvelope.self, from: Data(#"""
        {"applied":{"source":{"kind":"routine","id":"t1","title":"Ganzkörper A/B"},
         "change":{"kind":"weekdays","weekdays":[2,4]},"revision":"9f2c",
         "moved":[{"plan_id":"p1","from_on":"2026-12-23","to_on":"2026-12-22"}],"edited":[{"plan_id":"p1"}],
         "kept":[{"plan_id":"p2","reason":"started"}],"created":[],
         "skipped":[{"plan_id":"p7"}],
         "source_updated_at":"2026-12-20T18:00:00.000Z","plans":[]}}
        """#.utf8)).applied
        #expect(applied.skipped.map(\.planID) == ["p7"])
        #expect(applied.source.kind == "routine")
        #expect(applied.moved.first?.toOn == CalendarDate("2026-12-22"))

        let older = try MakarraJSON.decode(PlanSeriesAppliedEnvelope.self, from: Data(#"""
        {"applied":{"source":{"kind":"routine","template_id":"t1","title":"A/B"},
         "change":{"kind":"weekdays","weekdays":[2,4]},"revision":"9f2c",
         "moved":[],"edited":[],"kept":[],"created":[],
         "source_updated_at":"2026-12-20T18:00:00.000Z","plans":[]}}
        """#.utf8)).applied
        #expect(older.skipped.isEmpty)
        #expect(older.source.sourceID == "t1")
    }

    @Test func planReadsOriginAndEditFields() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(#"""
        {"id":"p1","client_request_id":"routine:t1:2026-12-16","planned_on":"2026-12-16","title":"Ganzkörper B",
         "notes":null,"status":"planned","session_id":null,
         "origin":{"kind":"routine","template_id":"t1","origin_on":"2026-12-16","origin_weekday":3,"moved":false},
         "started_at":null,"cancelled_at":null,"edited_at":"2026-12-16T10:00:00.000Z",
         "exercises":[],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-16T10:00:00.000Z"}
        """#.utf8))
        #expect(plan.origin == .routine(templateID: "t1", originOn: try #require(CalendarDate("2026-12-16")), originWeekday: 3, moved: false))
        #expect(plan.editedAt != nil)
        #expect(plan.startedAt == nil)
        #expect(plan.isEditable)
    }

    @Test func unknownOriginKindStaysReadable() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(#"""
        {"id":"p1","client_request_id":null,"planned_on":"2026-12-16","title":"A","notes":null,"status":"planned","session_id":null,
         "origin":{"kind":"future-thing","origin_on":"2026-12-16","origin_weekday":3,"moved":true},
         "exercises":[],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
        """#.utf8))
        #expect(plan.origin == .unknown(kind: "future-thing"))
    }

    @Test func startedPlanIsNotEditable() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(#"""
        {"id":"p1","client_request_id":null,"planned_on":"2026-12-16","title":"A","notes":null,"status":"planned","session_id":null,
         "started_at":"2026-12-16T17:00:00.000Z","exercises":[],
         "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-16T17:00:00.000Z"}
        """#.utf8))
        #expect(!plan.isEditable)
    }

    @Test func moveBodyCarriesTheRevisionAndOmitsTheOtherFields() throws {
        let day = try #require(CalendarDate("2026-12-17"))
        let updated = try #require(Timestamp.parse("2026-12-16T10:00:00.000Z"))
        let data = try MakarraJSON.encode(PlanEditBody(plannedOn: day, expectedUpdatedAt: updated))
        let object = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        #expect(object["planned_on"] as? String == "2026-12-17")
        #expect(object["expected_updated_at"] != nil)
        #expect(object["exercises"] == nil)
    }

    @Test func seriesBodySendsWeekStartOnlyForAWeekChange() throws {
        let monday = try #require(CalendarDate("2026-12-14"))
        let source = PlanSeriesSource.program(programRunID: "r1")
        let change = PlanSeriesChange.weekdays([.tuesday, .thursday])
        let permanent = try MakarraJSON.encode(PlanSeriesPreviewBody(source: source, change: change))
        let week = try MakarraJSON.encode(PlanSeriesPreviewBody(source: source, change: change, weekStart: monday))
        let permanentObject = try #require(try JSONSerialization.jsonObject(with: permanent) as? [String: Any])
        let weekObject = try #require(try JSONSerialization.jsonObject(with: week) as? [String: Any])
        #expect(permanentObject["week_start"] == nil)
        #expect(weekObject["week_start"] as? String == "2026-12-14")
        let sourceObject = try #require(weekObject["source"] as? [String: Any])
        #expect(sourceObject["kind"] as? String == "program")
        #expect(sourceObject["program_run_id"] as? String == "r1")
    }

    @Test func seriesBodySendsSkipsOnlyWhenGiven() throws {
        let monday = try #require(CalendarDate("2026-12-14"))
        let source = PlanSeriesSource.routine(templateID: "t1")
        let change = PlanSeriesChange.weekdays([.tuesday])
        let withSkips = try MakarraJSON.encode(PlanSeriesPreviewBody(source: source, change: change, weekStart: monday, skipPlanIDs: ["p2", "p1"]))
        let without = try MakarraJSON.encode(PlanSeriesPreviewBody(source: source, change: change))
        let skipObject = try #require(try JSONSerialization.jsonObject(with: withSkips) as? [String: Any])
        let plainObject = try #require(try JSONSerialization.jsonObject(with: without) as? [String: Any])
        #expect(skipObject["skip_plan_ids"] as? [String] == ["p2", "p1"])
        #expect(plainObject["skip_plan_ids"] == nil)
    }

    @Test func previewDecodesTheContractExample() throws {
        let envelope = try MakarraJSON.decode(PlanSeriesPreviewEnvelope.self, from: Data(#"""
        {"preview":{"source":{"kind":"routine","template_id":"t1","title":"Ganzkörper A/B"},
         "change":{"kind":"weekdays","weekdays":[2,4]},
         "revision":"9f2c","today":"2026-12-20",
         "entries":[
          {"plan_id":"p1","action":"move","reason":"weekday_changed","from_on":"2026-12-23","to_on":"2026-12-22","from_weekday":3,"to_weekday":2,"title":"Ganzkörper B","program_session":null},
          {"plan_id":"p2","action":"keep","reason":"started","from_on":"2026-12-21","to_on":"2026-12-21","from_weekday":1,"to_weekday":2,"title":"Ganzkörper A","program_session":null}],
         "creates":[{"planned_on":"2026-12-24","origin_weekday":4,"title":"Ganzkörper A","program_session":null}],
         "conflicts":[{"plan_id":"p1","reason":"target_occupied","target_on":"2026-12-22","occupied_by":"p9"}],
         "summary":{"move":1,"edit":0,"keep":1,"create":1,"conflicts":1}}}
        """#.utf8))
        let preview = envelope.preview
        #expect(preview.source.sourceID == "t1")
        #expect(preview.entries.map(\.action) == ["move", "keep"])
        #expect(preview.entries[0].moves)
        #expect(preview.creates.count == 1)
        #expect(preview.conflicts.first?.occupiedBy == "p9")
        #expect(preview.summary.conflicts == 1)
    }

    @Test @MainActor func conflictReasonMapsToAPlanConflict() {
        let body = ErrorBody(
            error: .init(
                code: .conflict,
                message: "The unit was started on another device. Reload it.",
                details: .init(id: "p1", reason: "started", issues: nil, storeURL: nil)))
        let error = APIError(body)
        #expect(error == .planConflict(message: body.error.message, id: "p1", reason: "started"))
        #expect(PlanEditsModel.Conflict(reason: "started") == .started)
        #expect(PlanEditsModel.Conflict(reason: "stale") == .stale)
        #expect(PlanEditsModel.Conflict(reason: "target_occupied").needsReload)
        #expect(!PlanEditsModel.Conflict(reason: "order").needsReload)
    }

    @Test func seriesSourceFallsBackForOlderPlans() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(#"""
        {"id":"p1","client_request_id":"routine:t7:2026-12-16","planned_on":"2026-12-16","title":"A","notes":null,
         "status":"planned","session_id":null,"exercises":[],
         "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
        """#.utf8))
        #expect(plan.seriesSource == .routine(templateID: "t7"))
    }
}
