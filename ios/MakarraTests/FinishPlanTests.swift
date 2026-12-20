import Foundation
import Testing
@testable import Makarra

// Issue #128: once `POST /api/sessions` saved the workout, a failing plan update must not keep the draft.

private let validToken = "ft_" + String(repeating: "f", count: 43)
private let start = Date(timeIntervalSince1970: 1_796_000_000)

private let planJSON = #"""
{"id":"p1","client_request_id":"coach-1","planned_on":"2026-12-02","title":"Oberkörper A","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press - Medium Grip","exercise_name_de": null,"position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private let workoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":"Oberkörper A","exercises":[],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private struct SilentNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

@MainActor
private struct NoActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Answers by method and path; an unknown route fails like an unreachable server.
private final class RouteTransport: HTTPTransport, @unchecked Sendable {
    private var routes: [String: (Int, String)]
    private(set) var requests: [URLRequest] = []
    private let lock = NSLock()

    init(_ routes: [String: (Int, String)]) { self.routes = routes }

    func set(_ key: String, _ reply: (Int, String)) {
        lock.withLock { routes[key] = reply }
    }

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
}

@MainActor
private func finishWithPlanDown(_ transport: RouteTransport, store: MemoryDraftStore) async throws -> TrainingModel {
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    let model = TrainingModel(
        app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
        session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), sleep: { _ in }, watch: RecordingMirror(),
        watchStarter: FakeWatchStarter()
    )
    model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8)))
    let exercise = try #require(model.draft?.exercises.first)
    await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
    await model.finish()
    return model
}

@MainActor
struct FinishPlanTests {
    @Test func aFailedPlanUpdateAfterASavedSessionClearsTheDraft() async throws {
        let transport = RouteTransport([
            "POST /api/sessions": (201, workoutJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let store = MemoryDraftStore()
        let model = try await finishWithPlanDown(transport, store: store)
        #expect(model.draft == nil)
        #expect(store.stored == nil)
        #expect(model.finished?.id == "w1")
        // Not the "Nicht gespeichert" alert: the workout is on the server.
        #expect(model.finishError == nil)
        #expect(model.unmarkedPlan?.planID == "p1")
        #expect(model.unmarkedPlan?.sessionID == "w1")
    }

    @Test func retryMarksThePlanDoneWithTheSavedSession() async throws {
        let transport = RouteTransport([
            "POST /api/sessions": (201, workoutJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let model = try await finishWithPlanDown(transport, store: MemoryDraftStore())
        transport.set("PATCH /api/plans/p1", (200, planJSON))
        await model.retryPlanCompletion(try #require(model.unmarkedPlan))
        #expect(model.unmarkedPlan == nil)
        let posts = transport.requests.filter { $0.httpMethod == "POST" && $0.url?.path == "/api/sessions" }
        #expect(posts.count == 1)
        let patch = try #require(transport.requests.last { $0.httpMethod == "PATCH" })
        #expect(String(decoding: try #require(patch.httpBody), as: UTF8.self).contains("\"session_id\":\"w1\""))
    }

    @Test func aFailedRetryKeepsThePlanOpenForTheNextTry() async throws {
        let transport = RouteTransport([
            "POST /api/sessions": (201, workoutJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let model = try await finishWithPlanDown(transport, store: MemoryDraftStore())
        let pending = try #require(model.unmarkedPlan)
        model.dismissUnmarkedPlan()
        await model.retryPlanCompletion(pending)
        #expect(model.unmarkedPlan == pending)
    }
}
