import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "q", count: 43)
// Wednesday 2026-12-02, 13:00 in Berlin.
private let now = Date(timeIntervalSince1970: 1_796_212_800)

private func program() throws -> Program {
    try #require(try MakarraJSON.decode(ProgramList.self, from: Data(builtinProgramsJSON.utf8)).programs.first)
}

private func json<T: Encodable>(_ value: T) throws -> String {
    String(decoding: try MakarraJSON.encode(value), as: UTF8.self)
}

struct ProgramStartDraftTests {
    @Test func savesWithNoDaysOrExactlyTheSessionsPerWeek() throws {
        var draft = ProgramStartDraft(program: try program(), weeklyTarget: 3, requestID: "app-1")
        #expect(draft.canSave)
        draft.fixedDays = true
        #expect(!draft.canSave)
        draft.weekdays = [.friday, .monday]
        #expect(!draft.canSave)
        draft.weekdays.insert(.wednesday)
        #expect(draft.canSave)
        draft.weekdays.insert(.sunday)
        #expect(!draft.canSave)
    }

    @Test func bodyHasSortedDaysProgressiveByDefaultAndOnlyTypedWeights() throws {
        var draft = ProgramStartDraft(program: try program(), weeklyTarget: 3, requestID: "app-1")
        #expect(draft.progressive)
        #expect(!draft.pausesRoutines)
        draft.fixedDays = true
        draft.weekdays = [.friday, .monday, .wednesday]
        let squat = try #require(draft.weights.firstIndex { $0.exerciseID == "barbell-squat" })
        draft.weights[squat].text = "62,5"
        let body = try #require(draft.body(replace: false))
        #expect(try json(body) == #"{"client_request_id":"app-1","program_id":"ganzkoerper-einsteiger-3","progressive":true,"start_weights":[{"exercise_id":"barbell-squat","weight_kg":62.5}],"weekdays":[1,3,5]}"#)
    }

    @Test func anInvalidWeightBlocksTheSave() throws {
        var draft = ProgramStartDraft(program: try program(), weeklyTarget: 3, requestID: "app-1")
        draft.weights[0].text = "viel"
        #expect(!draft.canSave)
        #expect(draft.body(replace: false) == nil)
    }

    @Test func weightRowsAreTheMainLiftsOnce() throws {
        let draft = ProgramStartDraft(program: try program(), weeklyTarget: 3)
        #expect(draft.weights.map(\.exerciseID) == ["barbell-squat", "barbell-bench-press-medium-grip", "standing-military-press", "romanian-deadlift"])
    }

    @Test func weeklyTargetSwitchIsOnOnlyWhenTheProfileDiffers() throws {
        #expect(!ProgramStartDraft(program: try program(), weeklyTarget: 3).setsWeeklyTarget)
        #expect(ProgramStartDraft(program: try program(), weeklyTarget: 2).setsWeeklyTarget)
    }

    @Test func overlapsOnlyActiveRoutinesOnChosenDays() throws {
        var draft = ProgramStartDraft(program: try program(), weeklyTarget: 3)
        let routines = try MakarraJSON.decode(TemplateList.self, from: Data(routinesJSON.utf8)).templates
        #expect(draft.overlapping(routines).isEmpty)
        draft.fixedDays = true
        draft.weekdays = [.monday, .wednesday, .friday]
        let overlaps = draft.overlapping(routines)
        #expect(overlaps.map(\.routine.title) == ["Beine"])
        #expect(overlaps.first?.days == [.monday])
        #expect(ProgramFormat.adverbial([.thursday, .monday]) == "montags und donnerstags")
    }

    @Test func adverbialListFollowsTheLocale() {
        let german = Locale(identifier: "de_DE")
        #expect(ProgramFormat.adverbial([.friday, .monday, .wednesday], locale: german) == "montags, mittwochs und freitags")
        #expect(ProgramFormat.adverbial([.monday], locale: german) == "montags")
        #expect(ProgramFormat.adverbial([], locale: german) == "")
        #expect(ProgramFormat.adverbial([.thursday, .monday], locale: Locale(identifier: "en_US")) == "montags and donnerstags")
        #expect(ProgramFormat.adverbial([.thursday, .monday], locale: Locale(identifier: "es_ES")) == "montags y donnerstags")
    }
}

struct ProgramFormatTests {
    @Test func countsAndRules() {
        #expect(ProgramFormat.session(4, of: 24) == "Einheit 4 von 24")
        #expect(ProgramFormat.week(2, of: 8) == "Woche 2 von 8")
        #expect(ProgramFormat.rule(.linear(incrementKg: 2.5, deloadAfter: 3, deloadPercent: 10)) == "+2,5 kg, wenn alle Sätze sitzen")
        #expect(ProgramFormat.rule(.double(repMin: 8, repMax: 12, incrementKg: 2.5, deloadAfter: 3, deloadPercent: 10)) == "bis 12 Wdh., dann +2,5 kg")
        #expect(ProgramFormat.rule(.double(repMin: 8, repMax: 15, incrementKg: 0, deloadAfter: 3, deloadPercent: 10)) == "bis 15 Wdh.")
        #expect(ProgramFormat.rule(.none) == "bleibt gleich")
        #expect(ProgramFormat.frequency(sessionsPerWeek: 3, weeks: 8) == "3× pro Woche · 8 Wochen")
    }

    @Test func liftResultReadsStartToEnd() {
        let lift = ProgramLiftResult(exerciseID: "barbell-squat", exerciseName: "Barbell Squat", exerciseNameDE: "Kniebeuge", startWeightKg: 60, lastLiftedKg: 97.5, gainedKg: 37.5)
        #expect(ProgramFormat.lift(lift) == "60 → 97,5 kg (+37,5 kg)")
        let fresh = ProgramLiftResult(exerciseID: "x", exerciseName: "X", exerciseNameDE: nil, startWeightKg: nil, lastLiftedKg: 40, gainedKg: nil)
        #expect(ProgramFormat.lift(fresh) == "40 kg")
        #expect(ProgramFormat.moved(41_250) == "41,3 t bewegt")
    }
}

@MainActor
struct ProgramModelTests {
    @Test func startPostsTheRunAndAConflictAsksToReplace() async throws {
        let conflict = #"{"error":{"code":"conflict","message":"A program is running.","details":{"id":"r0","reason":"active_run"}}}"#
        let transport = RecordingTransport(["/api/program-runs": [(409, conflict), (201, activeRunJSON)]])
        let app = login(transport)
        let model = ProgramModel(app: app, now: { now })
        let draft = ProgramStartDraft(program: try program(), weeklyTarget: nil, requestID: "app-1")
        let planning = PlanningModel(app: app)
        #expect(await model.start(draft, replace: false, routines: [], planning: planning) == .needsReplace)
        #expect(model.error == nil)
        guard case .started(let run) = await model.start(draft, replace: true, routines: [], planning: planning) else {
            Issue.record("expected a started run")
            return
        }
        #expect(run.id == "r2")
        #expect(model.run?.id == "r2")
        #expect(transport.requests.map(\.method) == ["POST", "POST"])
        #expect(transport.requests.last?.body.contains(#""replace":true"#) == true)
    }

    @Test func planTodayAsksForTheNextPlanOfToday() async throws {
        let transport = RecordingTransport([
            "/api/program-runs/current": [(200, #"{"run":"# + activeRunJSON + "}")],
            "/api/programs": [(200, builtinProgramsJSON)],
            "/api/program-runs/r2/next-plan": [(201, programPlanJSON)],
        ])
        let model = ProgramModel(app: login(transport), now: { now })
        await model.load()
        #expect(model.run?.next?.workoutTitle == "Ganzkörper B")
        let plan = try #require(await model.planToday())
        #expect(plan.programSession == 2)
        #expect(plan.programLine(run: model.run) == "Einheit 2 von 24")
        let request = try #require(transport.requests.last)
        #expect(request.method == "POST")
        #expect(request.body == #"{"planned_on":"2026-12-02"}"#)
    }

    @Test func aFailedLoadLeavesTheSectionOut() async {
        let transport = RecordingTransport([:])
        let model = ProgramModel(app: login(transport), now: { now })
        await model.load()
        #expect(!model.runLoaded)
        if case .failed = model.programs {} else { Issue.record("expected a failed list") }
    }

    @Test func endingClearsTheRun() async throws {
        let transport = RecordingTransport([
            "/api/program-runs/current": [(200, #"{"run":"# + activeRunJSON + "}")],
            "/api/programs": [(200, builtinProgramsJSON)],
            "/api/program-runs/r2": [(200, activeRunJSON)],
        ])
        let model = ProgramModel(app: login(transport), now: { now })
        await model.load()
        await model.update(.end)
        #expect(model.run == nil)
        #expect(transport.requests.last?.body == #"{"status":"ended"}"#)
    }
}

let activeRunJSON = #"""
{"id":"r2","client_request_id":"app-1","program_id":"ganzkoerper-einsteiger-3","title":"Ganzkörper Einsteiger","status":"active",
 "weekdays":[1,3,5],"progressive":true,"sessions_per_week":3,"weeks":8,"deload_week":null,"sessions_done":1,"sessions_total":24,
 "started_on":"2026-11-30","finished_on":null,
 "next":{"number":2,"week":1,"workout_title":"Ganzkörper B","deload":false,"plan_id":"p2","planned_on":"2026-12-02"},
 "workouts":[{"title":"Ganzkörper A","exercise_ids":["barbell-squat"]},{"title":"Ganzkörper B","exercise_ids":["barbell-squat"]}],
 "exercises":[],"summary":null,"created_at":"2026-11-30T08:00:00.000Z","updated_at":"2026-12-01T08:00:00.000Z"}
"""#

private let programPlanJSON = #"""
{"id":"p2","client_request_id":"program:r2:2026-12-02","planned_on":"2026-12-02","title":"Ganzkörper B","notes":"Trainingsplan","status":"planned","session_id":null,"exercises":[],
 "created_at":"2026-12-01T05:00:00.000Z","updated_at":"2026-12-01T05:00:00.000Z","program_run_id":"r2","program_session":2}
"""#

private let routinesJSON = #"""
{"templates":[
 {"id":"t1","client_request_id":null,"title":"Beine","notes":null,"weekdays":[1,4],"weights":"progressive","paused":false,"exercises":[],"created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"},
 {"id":"t2","client_request_id":null,"title":"Pausiert","notes":null,"weekdays":[3],"weights":"fixed","paused":true,"exercises":[],"created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"},
 {"id":"t3","client_request_id":null,"title":"Nur Vorlage","notes":null,"weekdays":[],"weights":"fixed","paused":false,"exercises":[],"created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"}]}
"""#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Replies per path in order and records method and body of every request.
private final class RecordingTransport: HTTPTransport, @unchecked Sendable {
    struct Sent {
        let method: String
        let body: String
    }

    private var routes: [String: [(Int, String)]]
    private(set) var requests: [Sent] = []
    private let lock = NSLock()

    init(_ routes: [String: [(Int, String)]]) { self.routes = routes }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let path = request.url?.path ?? ""
        let reply = lock.withLock { () -> (Int, String)? in
            requests.append(Sent(method: request.httpMethod ?? "", body: request.httpBody.map { String(decoding: $0, as: UTF8.self) } ?? ""))
            guard var queue = routes[path], !queue.isEmpty else { return nil }
            let next = queue.removeFirst()
            routes[path] = queue
            return next
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func login(_ transport: RecordingTransport) -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}
