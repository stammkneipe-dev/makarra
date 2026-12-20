import Foundation
import Testing
@testable import Makarra

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let validToken = "ft_" + String(repeating: "b", count: 43)

private let planJSON = #"""
{"id":"p1","client_request_id":"coach-1","planned_on":"2026-12-02","title":"Beine","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":null,"position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private let workoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":"Beine","exercises":[],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private func setJSON(_ extra: String = "") -> String {
    #"{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null,"warmup":false\#(extra)}"#
}

private func strength(_ set: String) throws -> StrengthWorkout {
    let json = #"""
    {"id":"w1","client_request_id":null,"performed_on":"2026-12-02","type":"strength","notes":null,
     "exercises":[{"id":"e1","exercise_id":"squat","exercise_name":"Squat","exercise_name_de":null,"position":1,"notes":null,
       "warmup_sets":[],"sets":[\#(set)]}],
     "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
    """#
    guard case .strength(let workout) = try MakarraJSON.decode(Workout.self, from: Data(json.utf8)) else {
        throw CocoaError(.coderReadCorrupt)
    }
    return workout
}

private func object(_ data: Data) throws -> [String: Any] {
    let value = try JSONSerialization.jsonObject(with: data) as? [String: Any]
    return try #require(value)
}

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private struct QuietNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

private struct NoActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private final class RouteTransport: HTTPTransport, @unchecked Sendable {
    var routes: [String: (Int, String)]
    var requests: [URLRequest] = []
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
}

@MainActor
private func makeModel(_ transport: RouteTransport, store: MemoryDraftStore) -> TrainingModel {
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    return TrainingModel(
        app: login, store: store, notifier: QuietNotifier(), activity: NoActivity(), now: { start },
        defaultRest: { 90 }, session: FakeWorkoutSession(), feedback: RecordingRestFeedback(),
        sleep: { try await Task.sleep(for: $0) }
    )
}

@Suite("Set effort decoding")
struct SetEffortDecodingTests {
    @Test func readsSetTypeRPEAndRIR() throws {
        let workout = try strength(setJSON(#","set_type":"drop","rpe":8.5,"rir":2"#))
        let set = try #require(workout.exercises.first?.sets.first)
        #expect(set.setType == .drop)
        #expect(set.rpe == 8.5)
        #expect(set.rir == 2)
    }

    @Test func readsAnUnknownSetTypeAsNormal() throws {
        let workout = try strength(setJSON(#","set_type":"cluster""#))
        let set = try #require(workout.exercises.first?.sets.first)
        #expect(set.setType == .normal)
    }

    @Test func formatsTheRecordedEffort() {
        let set = SetEntry(
            id: "s", setNumber: 1, reps: 8, weightKg: 60, durationS: nil, distanceM: nil, level: nil,
            setTypeRaw: "drop", rpe: 8.5, rir: 2
        )
        #expect(LogFormat.effort(set, locale: Locale(identifier: "de_DE")) == "Drop · RPE 8,5 · RIR 2")
        #expect(LogFormat.effort(set, locale: Locale(identifier: "en_US")) == "Drop · RPE 8.5 · RIR 2")
    }

    @Test func aPlainSetHasNoEffortLine() {
        let set = SetEntry(id: "s", setNumber: 1, reps: 8, weightKg: 60, durationS: nil, distanceM: nil, level: nil)
        #expect(LogFormat.effort(set) == nil)
    }

    @Test func readsAnOldWorkerAsPlainSet() throws {
        let workout = try strength(setJSON())
        let set = try #require(workout.exercises.first?.sets.first)
        #expect(set.setType == .normal)
        #expect(set.rpe == nil)
        #expect(set.rir == nil)
    }
}

@Suite("Set effort on the wire")
struct SetEffortWireTests {
    @Test func aPlainSetEncodesExactlyAsBefore() throws {
        let body = try object(try MakarraJSON.encode(RatedSet(.strength(reps: 8, weightKg: 60))))
        #expect(Set(body.keys) == ["reps", "weight_kg"])
    }

    @Test func effortFieldsAreOptionalAndAdditive() throws {
        let body = try object(
            try MakarraJSON.encode(RatedSet(.strength(reps: 8, weightKg: 60), setType: .restPause, rpe: 9.5, rir: 1))
        )
        #expect((body["set_type"] as? String) == "rest_pause")
        #expect((body["rpe"] as? Double) == 9.5)
        #expect((body["rir"] as? Int) == 1)
    }

    @Test func aNormalSetOmitsTheTypeKey() throws {
        let body = try object(try MakarraJSON.encode(RatedSet(.strength(reps: 8, weightKg: 60), setType: .normal)))
        #expect(body["set_type"] == nil)
    }

    @Test
    @MainActor
    func theDraftLogsTheEffortOfADoneSet() async throws {
        let transport = RouteTransport([
            "POST /api/sessions": (201, workoutJSON),
            "PATCH /api/plans/p1": (
                200,
                #"{"id":"p1","client_request_id":"coach-1","planned_on":"2026-12-02","title":"Beine","notes":null,"status":"done","session_id":"w1","exercises":[],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#
            ),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let store = MemoryDraftStore()
        let model = makeModel(transport, store: store)
        let plan = try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8))
        model.start(plan: plan)
        let exercise = try #require(model.draft?.exercises.first)
        let set = try #require(exercise.sets.first)
        model.setSetType(.failure, exerciseID: exercise.id, setID: set.id)
        model.setRPE(9.5, exerciseID: exercise.id, setID: set.id)
        model.setRIR(1, exerciseID: exercise.id, setID: set.id)
        #expect(model.draft?.exercises[0].sets[0].hasEffort == true)
        #expect(store.stored?.exercises[0].sets[0].rpe == 9.5)
        await model.toggleSet(exerciseID: exercise.id, setID: set.id)
        await model.finish()
        let post = try #require(transport.requests.first { $0.httpMethod == "POST" && $0.url?.path == "/api/sessions" })
        let body = String(decoding: try #require(post.httpBody), as: UTF8.self)
        #expect(body.contains(#""set_type":"failure""#))
        #expect(body.contains(#""rpe":9.5"#))
        #expect(body.contains(#""rir":1"#))
    }
}
