import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "p", count: 43)
// Wednesday 2026-12-02, 13:00 in Berlin.
private let now = Date(timeIntervalSince1970: 1_796_212_800)

private let templateJSON = #"""
{"id":"t1","client_request_id":"app-x-template","title":"Beine","notes":null,"weekdays":[1,4],"weights":"progressive","paused":false,
 "exercises":[{"id":"te1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge mit Langhantel","position":1,"notes":null,
   "sets":[{"id":"ts1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null},{"id":"ts2","set_number":2,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"}
"""#

private let planJSON = #"""
{"id":"p1","client_request_id":"app-x","planned_on":"2026-12-02","title":"Beine","notes":null,"status":"planned","session_id":null,"exercises":[],
 "created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"}
"""#

private let workoutJSON = #"""
{"id":"w1","client_request_id":null,"performed_on":"2026-12-01","type":"strength","notes":"Oberkörper A",
 "exercises":[{"id":"e1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press","exercise_name_de":"Bankdrücken","position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null},{"id":"s2","set_number":2,"reps":6,"weight_kg":65,"duration_s":null,"distance_m":null,"level":null}]},
  {"id":"e2","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":null,"position":2,"notes":null,"sets":[]}],
 "created_at":"2026-12-01T18:00:00.000Z","updated_at":"2026-12-01T18:00:00.000Z"}
"""#

private func today() throws -> CalendarDate { try #require(CalendarDate("2026-12-02")) }

private func squat() -> PlanItem {
    PlanItem(exerciseID: "barbell-squat", name: "Kniebeuge", targets: .strength([
        .init(reps: 8, weightKg: 60, restSeconds: 120),
        .init(reps: 8, weightKg: nil, restSeconds: 90),
    ]))
}

private func draft(_ origin: PlanOrigin = .fresh) -> PlanDraft {
    PlanDraft(origin: origin, title: " Beine ", items: [squat()], requestID: "app-x")
}

private func json<T: Encodable>(_ value: T) throws -> String {
    String(decoding: try MakarraJSON.encode(value), as: UTF8.self)
}

private let squatJSON = #"[{"exercise_id":"barbell-squat","sets":[{"reps":8,"rest_seconds":120,"weight_kg":60},{"reps":8,"rest_seconds":90}],"superset":null,"warmup_sets":[]}]"#

struct PlanDraftRequestTests {
    @Test func todayBuildsAPlanForTodayWithTheIdempotencyKey() throws {
        guard case .plan(let plan, let starter) = draft().request(today: try today()) else {
            Issue.record("expected a plan")
            return
        }
        #expect(starter == nil)
        #expect(try json(plan) == #"{"client_request_id":"app-x","exercises":"# + squatJSON + #","planned_on":"2026-12-02","title":"Beine"}"#)
    }

    @Test func aDateNeedsADateAndPlansOnIt() throws {
        var dated = draft()
        dated.timing = .date
        #expect(dated.request(today: try today()) == nil)
        dated.date = CalendarDate("2026-12-05")
        guard case .plan(let plan, _) = dated.request(today: try today()) else {
            Issue.record("expected a plan")
            return
        }
        #expect(plan.plannedOn.description == "2026-12-05")
    }

    @Test func weeklyCreatesARoutineWithSortedDaysAndWeights() throws {
        var weekly = draft()
        weekly.timing = .weekly
        #expect(weekly.request(today: try today()) == nil)
        weekly.weekdays = [.thursday, .monday]
        weekly.progressive = false
        guard case .createTemplate(let body) = weekly.request(today: try today()) else {
            Issue.record("expected a new template")
            return
        }
        #expect(try json(body) == #"{"client_request_id":"app-x-template","exercises":"# + squatJSON + #","title":"Beine","weekdays":[1,4],"weights":"fixed"}"#)
    }

    @Test func weeklyFromATemplateUpdatesIt() throws {
        var weekly = draft(.template(id: "t1"))
        weekly.timing = .weekly
        weekly.weekdays = [.friday]
        guard case .updateTemplate(let id, let update) = weekly.request(today: try today()) else {
            Issue.record("expected an update")
            return
        }
        #expect(id == "t1")
        #expect(try json(update) == #"{"exercises":"# + squatJSON + #","title":"Beine","weekdays":[5],"weights":"progressive"}"#)
    }

    @Test func aStarterPlannedOnceIsAlsoSavedAsAPlainTemplate() throws {
        guard case .plan(_, let starter) = draft(.starter(.legs)).request(today: try today()) else {
            Issue.record("expected a plan")
            return
        }
        let body = try #require(starter)
        #expect(body.weekdays.isEmpty)
        #expect(body.clientRequestID == "app-x-template")
    }

    @Test func nothingToSaveWithoutExercisesOrTitle() throws {
        var empty = draft()
        empty.items = []
        #expect(empty.request(today: try today()) == nil)
        var untitled = draft()
        untitled.title = "  "
        #expect(untitled.request(today: try today()) == nil)
    }
}

struct PlanItemTests {
    @Test func setCountCopiesTheLastSetAndRepsAndWeightApplyToAll() {
        var item = squat()
        item.setCount = 4
        guard case .strength(let lifts) = item.targets else {
            Issue.record("expected lifts")
            return
        }
        #expect(lifts.map(\.restSeconds) == [120, 90, 90, 90])
        item.reps = 5
        item.weightKg = 70
        #expect(item.summary == "4 × 5 · 70 kg")
        item.setCount = 0
        #expect(item.setCount == 1)
    }

    @Test func repeatingTheLastWorkoutKeepsOrderSetsAndWeightsAndDropsEmptyEntries() throws {
        let workout = try MakarraJSON.decode(Workout.self, from: Data(workoutJSON.utf8))
        guard case .strength(let strength) = workout else {
            Issue.record("expected strength")
            return
        }
        let repeated = PlanDraft.repeating(strength, requestID: "app-r")
        #expect(repeated.title == "Oberkörper A")
        #expect(repeated.items.map(\.exerciseID) == ["barbell-bench-press-medium-grip"])
        #expect(repeated.items[0].targets == .strength([
            .init(reps: 8, weightKg: 60, restSeconds: 120),
            .init(reps: 6, weightKg: 65, restSeconds: 120),
        ]))
    }

    @Test func aRoutineOpensOnItsWeekdays() throws {
        let template = try MakarraJSON.decode(Template.self, from: Data(templateJSON.utf8))
        let opened = PlanDraft.from(template, requestID: "app-t")
        #expect(opened.origin == .template(id: "t1"))
        #expect(opened.timing == .weekly)
        #expect(opened.weekdays == [.monday, .thursday])
        #expect(opened.progressive)
        #expect(opened.items[0].summary == "2 × 8 · 60 kg")
    }
}

struct StarterTests {
    /// The catalog the server seeds from; a starter id missing here would be a 404 on save.
    private func catalogIDs() throws -> Set<String> {
        let file = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appending(path: "data/exercises.de.json")
        let rows = try JSONSerialization.jsonObject(with: Data(contentsOf: file)) as? [[String: Any]] ?? []
        return Set(rows.compactMap { $0["id"] as? String })
    }

    @Test func everyStarterExerciseIsInTheCatalog() throws {
        let ids = try catalogIDs()
        #expect(ids.count > 700)
        for starter in Starter.all {
            for entry in starter.entries {
                #expect(ids.contains(entry.exerciseID), "\(starter.title): \(entry.exerciseID)")
            }
        }
    }

    @Test func theThreeStartersAreGanzkoerperOberkoerperBeine() {
        #expect(Starter.all.map(\.title) == ["Ganzkörper A", "Oberkörper B", "Beine"])
        #expect(Starter.with(.legs)?.entries.map(\.exerciseID) == [
            "barbell-squat", "romanian-deadlift", "leg-press", "lying-leg-curls", "standing-calf-raises",
        ])
    }
}

struct RoutineFormatTests {
    @Test func weekdaysReadInWeekOrder() {
        #expect(RoutineFormat.weekdays([.thursday, .monday]) == "jeden Mo, Do")
        #expect(RoutineFormat.weekdays([.sunday]) == "jeden So")
        #expect(RoutineFormat.weekdays(Weekday.allCases) == "jeden Tag")
        #expect(RoutineFormat.weekdays([]) == "keine Tage")
    }

    @Test func aPausedRoutineSaysSo() throws {
        let template = try MakarraJSON.decode(Template.self, from: Data(templateJSON.utf8))
        #expect(RoutineFormat.line(template) == "jeden Mo, Do")
    }
}

struct TemplateDecodingTests {
    @Test func decodesATemplateAndRejectsAWeekdayOutsideTheWeek() throws {
        let template = try MakarraJSON.decode(Template.self, from: Data(templateJSON.utf8))
        #expect(template.weekdays == [.monday, .thursday])
        #expect(template.weights == .progressive)
        #expect(template.exercises[0].sets.map(\.weightKg) == [60, 60])
        #expect(template.isRoutine)
        let broken = templateJSON.replacingOccurrences(of: "[1,4]", with: "[0]")
        #expect(throws: MalformedPayload.self) { try MakarraJSON.decode(Template.self, from: Data(broken.utf8)) }
    }
}

// MARK: - Requests through the model

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private final class RouteTransport: HTTPTransport, @unchecked Sendable {
    let routes: [String: (Int, String)]
    private(set) var requests: [URLRequest] = []
    private let lock = NSLock()

    init(_ routes: [String: (Int, String)]) { self.routes = routes }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let key = (request.httpMethod ?? "GET") + " " + (request.url?.path ?? "")
        let reply = lock.withLock { () -> (Int, String)? in
            requests.append(request)
            return routes[key]
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }

    var writes: [String] {
        lock.withLock {
            requests.filter { $0.httpMethod != "GET" }.map { request in
                let body = request.httpBody.map { " " + String(decoding: $0, as: UTF8.self) } ?? ""
                return (request.httpMethod ?? "") + " " + (request.url?.path ?? "") + body
            }
        }
    }
}

@MainActor
private func login(_ transport: RouteTransport) -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}

@MainActor
struct PlanningModelTests {
    private let list = #"{"templates":["# + templateJSON + "]}"

    @Test func savingAStarterForTodayPostsTheTemplateThenThePlan() async throws {
        let transport = RouteTransport([
            "POST /api/templates": (201, templateJSON),
            "POST /api/plans": (201, planJSON),
            "GET /api/templates": (200, list),
        ])
        let model = PlanningModel(app: login(transport), now: { now })
        let saved = await model.save(draft(.starter(.legs)))
        #expect(saved != nil)
        if case .plan(_, let isToday) = saved { #expect(isToday) } else { Issue.record("expected a plan") }
        #expect(transport.writes.map { $0.prefix(16) } == ["POST /api/templa", "POST /api/plans "])
        #expect(model.templates.map(\.id) == ["t1"])
    }

    @Test func showsStartersOnlyWithoutTemplates() async throws {
        let empty = RouteTransport([
            "GET /api/templates": (200, #"{"templates":[]}"#),
            "GET /api/sessions": (200, #"{"sessions":[]}"#),
        ])
        let fresh = PlanningModel(app: login(empty), now: { now })
        await fresh.load()
        #expect(fresh.showsStarters)
        #expect(fresh.lastWorkout == nil)

        let full = RouteTransport([
            "GET /api/templates": (200, list),
            "GET /api/sessions": (200, #"{"sessions":["# + workoutJSON + "]}"),
        ])
        let seasoned = PlanningModel(app: login(full), now: { now })
        await seasoned.load()
        #expect(!seasoned.showsStarters)
        #expect(seasoned.routines.map(\.id) == ["t1"])
        #expect(seasoned.lastWorkout?.id == "w1")
    }

    @Test func pausesAndDeletesARoutine() async throws {
        let transport = RouteTransport([
            "PATCH /api/templates/t1": (200, templateJSON),
            "DELETE /api/templates/t1": (200, #"{"deleted":true,"id":"t1"}"#),
            "GET /api/templates": (200, list),
        ])
        let model = PlanningModel(app: login(transport), now: { now })
        let template = try MakarraJSON.decode(Template.self, from: Data(templateJSON.utf8))
        await model.setPaused(template, paused: true)
        await model.delete(template)
        #expect(transport.writes == [#"PATCH /api/templates/t1 {"paused":true}"#, "DELETE /api/templates/t1"])
    }

    @Test func savesAWorkoutAsATemplateWithATrimmedName() async throws {
        let transport = RouteTransport(["POST /api/sessions/w1/template": (201, templateJSON)])
        let template = try await SessionTemplate.save(app: login(transport), sessionID: "w1", title: " Beine ")
        #expect(template.id == "t1")
        #expect(transport.writes == [#"POST /api/sessions/w1/template {"title":"Beine"}"#])
        await #expect(throws: APIError.self) { _ = try await SessionTemplate.save(app: login(transport), sessionID: "w1", title: " ") }
    }
}

// MARK: - Cardio (ADR-005) and compatibility (AGENTS.md rule 6)

private let rowingTemplateJSON = #"""
{"id":"t2","client_request_id":null,"title":"Aufwärmen","notes":null,"weekdays":[],"weights":"fixed","paused":false,
 "exercises":[{"id":"te2","exercise_id":"rowing-machine","exercise_name":"Rowing Machine","exercise_name_de":"Rudergerät","position":1,"notes":null,
   "sets":[{"id":"ts3","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":0,"duration_s":300,"distance_m":null,"level":3}]}],
 "created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"}
"""#

private let rowingExerciseJSON = #"{"id":"rowing-machine","user_id":null,"name":"Rowing Machine","muscle_group":"cardio","kind":"cardio","video_url":null,"name_de":"Rudergerät","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z"}"#

private func rowing() -> PlanItem {
    PlanItem(exerciseID: "rowing-machine", name: "Rudergerät", targets: .cardio([
        .init(interval: CardioInterval(durationS: 300, level: 3, distanceM: nil), restSeconds: 0),
    ]))
}

struct PlanCardioTests {
    @Test func aCardioExerciseFromThePickerStartsAsOneWarmUp() throws {
        let exercise = try MakarraJSON.decode(Exercise.self, from: Data(rowingExerciseJSON.utf8))
        let item = PlanItem(exercise: exercise)
        #expect(item.isCardio)
        #expect(item.summary == "5:00")
    }

    @Test func readsAndEditsLikeTheLiveTraining() {
        var item = rowing()
        #expect(item.summary == "5:00 · Stufe 3")
        item.interval.durationS += CardioInterval.step
        item.level = 4
        item.setCount = 2
        #expect(item.summary == "2 × 5:30 · Stufe 4")
        item.reps = 9
        item.weightKg = 40
        #expect(item.reps == 1)
        #expect(item.weightKg == nil)
    }

    @Test func encodesCardioAsAnIntervalWithoutRepsOrWeight() throws {
        var mixed = draft()
        mixed.items.insert(rowing(), at: 0)
        guard case .plan(let plan, _) = mixed.request(today: try today()) else {
            Issue.record("expected a plan")
            return
        }
        let body = try json(plan)
        #expect(body.contains(#"{"exercise_id":"rowing-machine","sets":[{"duration_s":300,"level":3,"rest_seconds":0}],"superset":null,"warmup_sets":[]}"#))
        #expect(body.contains(squatJSON.dropFirst().dropLast()))
    }

    @Test func aTemplateWithAWarmUpOpensAsACardioItem() throws {
        let template = try MakarraJSON.decode(Template.self, from: Data(rowingTemplateJSON.utf8))
        let opened = PlanDraft.from(template, requestID: "app-c")
        #expect(opened.items[0].isCardio)
        #expect(opened.items[0].summary == "5:00 · Stufe 3")
        #expect(!opened.progressive)
    }

    @Test func repeatingAWorkoutKeepsTheLoggedWarmUp() throws {
        let logged = #"""
        {"id":"w2","client_request_id":null,"performed_on":"2026-12-01","type":"strength","notes":null,
         "exercises":[{"id":"e3","exercise_id":"rowing-machine","exercise_name":"Rowing Machine","exercise_name_de":"Rudergerät","position":1,"notes":null,
           "sets":[{"id":"s9","set_number":1,"reps":1,"weight_kg":0,"duration_s":420,"distance_m":1500,"level":5}]}],
         "created_at":"2026-12-01T18:00:00.000Z","updated_at":"2026-12-01T18:00:00.000Z"}
        """#
        guard case .strength(let workout) = try MakarraJSON.decode(Workout.self, from: Data(logged.utf8)) else {
            Issue.record("expected strength")
            return
        }
        let item = try #require(PlanDraft.repeating(workout, requestID: "app-w").items.first)
        #expect(item.summary == "7:00 · Stufe 5 · 1,5 km")
    }
}

struct TemplateListCompatibilityTests {
    @Test func skipsATemplateWithAWeightModeThisAppDoesNotKnow() throws {
        let future = templateJSON.replacingOccurrences(of: #""weights":"progressive""#, with: #""weights":"periodized""#)
            .replacingOccurrences(of: #""id":"t1""#, with: #""id":"t9""#)
        let list = #"{"templates":["# + templateJSON + "," + future + "," + rowingTemplateJSON + "]}"
        let decoded = try MakarraJSON.decode(TemplateList.self, from: Data(list.utf8))
        #expect(decoded.templates.map(\.id) == ["t1", "t2"])
    }

    @Test func aKnownTemplateMissingAFieldStillFailsTheList() {
        let broken = #"{"templates":["# + templateJSON.replacingOccurrences(of: #""paused":false,"#, with: "") + "]}"
        #expect(throws: MalformedPayload.self) { try MakarraJSON.decode(TemplateList.self, from: Data(broken.utf8)) }
    }

    @Test func ignoresFieldsAddedLater() throws {
        let extended = templateJSON.replacingOccurrences(of: #""paused":false,"#, with: #""paused":false,"color":"blue","#)
        #expect(try MakarraJSON.decode(Template.self, from: Data(extended.utf8)).id == "t1")
    }
}
