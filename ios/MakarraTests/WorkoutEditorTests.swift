import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "e", count: 43)
private let now = Date(timeIntervalSince1970: 1_796_000_000)

private let setJSON = #"{"id":"set1","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null}"#
private let lastSetJSON = #"{"id":"set2","set_number":2,"reps":6,"weight_kg":72.5,"duration_s":null,"distance_m":null,"level":null}"#
private let entryJSON = #"{"id":"e1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge","position":1,"notes":null,"sets":["# + setJSON + "," + lastSetJSON + "]}"
private let workoutJSON = #"{"id":"w1","client_request_id":null,"performed_on":"2026-11-20","type":"strength","notes":"Beine","exercises":["# + entryJSON + #"],"created_at":"2026-11-20T18:00:00.000Z","updated_at":"2026-11-20T18:00:00.000Z"}"#
private let cardioSetJSON = #"{"id":"set9","set_number":1,"reps":1,"weight_kg":0,"duration_s":300,"distance_m":null,"level":3}"#
private let cardioWorkoutJSON = #"{"id":"w1","client_request_id":null,"performed_on":"2026-11-20","type":"strength","notes":null,"exercises":[{"id":"e9","exercise_id":"rowing-machine","exercise_name":"Rowing Machine","exercise_name_de":"Rudergerät","position":1,"notes":null,"sets":["# + cardioSetJSON + #"]}],"created_at":"2026-11-20T18:00:00.000Z","updated_at":"2026-11-20T18:00:00.000Z"}"#
private let deletedJSON = #"{"deleted":true,"id":"x"}"#
private let planJSON = #"{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Oberkörper A","notes":null,"status":"planned","session_id":null,"exercises":[],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    func load() -> WorkoutDraft? { nil }
    func save(_ draft: WorkoutDraft?) {}
}

private final class SilentNotifier: RestNotifier, @unchecked Sendable {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

@MainActor
private final class SilentActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

/// Answers by method and path, and records every request.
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

    /// Every request except the reloads, as "METHOD /path body".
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
private func makeEditor(_ routes: [String: (Int, String)], workoutJSON: String = workoutJSON) throws -> (WorkoutEditor, RouteTransport) {
    var all = routes
    all["GET /api/sessions/w1"] = (200, workoutJSON)
    let transport = RouteTransport(all)
    let workout = try MakarraJSON.decode(Workout.self, from: Data(workoutJSON.utf8))
    return (WorkoutEditor(workout: workout, app: login(transport), now: { now }), transport)
}

@MainActor
private func firstEntry(_ editor: WorkoutEditor) throws -> WorkoutExercise {
    guard case .strength(let session) = editor.workout else { throw URLError(.badServerResponse) }
    return try #require(session.exercises.first)
}

@MainActor
struct WorkoutEditorTests {
    @Test func effortUpdatesOnlyTheChosenFieldAndCanClearRatings() async throws {
        let (editor, transport) = try makeEditor(["PATCH /api/sets/set1": (200, setJSON)])
        let set = try #require(firstEntry(editor).sets.first)
        await editor.setEffort(.rpe(8.5), of: set)
        await editor.setEffort(.rir(0), of: set)
        await editor.setEffort(.type(.restPause), of: set)
        await editor.setEffort(.rpe(nil), of: set)
        await editor.setEffort(.rir(nil), of: set)
        await editor.setEffort(.type(.normal), of: set)
        #expect(transport.writes == [
            #"PATCH /api/sets/set1 {"rpe":8.5}"#,
            #"PATCH /api/sets/set1 {"rir":0}"#,
            #"PATCH /api/sets/set1 {"set_type":"rest_pause"}"#,
            #"PATCH /api/sets/set1 {"rpe":null}"#,
            #"PATCH /api/sets/set1 {"rir":null}"#,
            #"PATCH /api/sets/set1 {"set_type":"normal"}"#,
        ])
        #expect(editor.changed && !editor.saving && editor.error == nil)
    }

    @Test func failedEffortEditKeepsTheLoggedSet() async throws {
        let (editor, _) = try makeEditor(["PATCH /api/sets/set1": (422, "{}")])
        let set = try #require(firstEntry(editor).sets.first)
        await editor.setEffort(.rpe(7), of: set)
        #expect(editor.error != nil)
        #expect(!editor.changed && !editor.saving)
        #expect(try firstEntry(editor).sets.first == set)
    }

    @Test func patchesRepsAndWeightOfOneSetAndReloads() async throws {
        let (editor, transport) = try makeEditor(["PATCH /api/sets/set1": (200, setJSON)])
        let set = try #require(try firstEntry(editor).sets.first)
        await editor.setReps(10, of: set)
        await editor.setWeight(62.5, of: set)
        await editor.setWeight(60, of: set)
        #expect(transport.writes == [
            #"PATCH /api/sets/set1 {"reps":10,"warmup":false,"weight_kg":60}"#,
            #"PATCH /api/sets/set1 {"reps":8,"warmup":false,"weight_kg":62.5}"#,
        ])
        #expect(transport.requests.last?.httpMethod == "GET")
        #expect(editor.changed)
        #expect(editor.error == nil)
    }

    @Test func appendsACopyOfTheLastSet() async throws {
        let (editor, transport) = try makeEditor(["POST /api/session-exercises/e1/sets": (201, lastSetJSON)])
        await editor.appendSet(to: try firstEntry(editor))
        #expect(transport.writes == [#"POST /api/session-exercises/e1/sets {"reps":6,"warmup":false,"weight_kg":72.5}"#])
    }

    @Test func deletesASetAndAnExercise() async throws {
        let (editor, transport) = try makeEditor([
            "DELETE /api/sets/set2": (200, deletedJSON),
            "DELETE /api/session-exercises/e1": (200, deletedJSON),
        ])
        let entry = try firstEntry(editor)
        await editor.deleteSet(try #require(entry.sets.last))
        await editor.deleteExercise(entry)
        #expect(transport.writes == ["DELETE /api/sets/set2", "DELETE /api/session-exercises/e1"])
    }

    @Test func addsAnExerciseWithOneSet() async throws {
        let (editor, transport) = try makeEditor(["POST /api/sessions/w1/exercises": (201, entryJSON)])
        let catalog = #"{"exercises":[{"id":"plank","user_id":null,"name":"Plank","muscle_group":"core","kind":"strength","video_url":null,"name_de":"Unterarmstütz","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z"}]}"#
        let exercise = try #require(try MakarraJSON.decode(ExerciseList.self, from: Data(catalog.utf8)).exercises.first)
        await editor.addExercise(exercise)
        #expect(transport.writes == [#"POST /api/sessions/w1/exercises {"exercise_id":"plank","sets":[{"reps":8,"weight_kg":0}],"superset":null,"warmup_sets":[]}"#])
    }

    @Test func sendsTheDurationAndLevelOfACardioSet() async throws {
        let (editor, transport) = try makeEditor(
            [
                "PATCH /api/sets/set9": (200, cardioSetJSON),
                "POST /api/session-exercises/e9/sets": (201, cardioSetJSON),
            ],
            workoutJSON: cardioWorkoutJSON
        )
        let entry = try firstEntry(editor)
        let set = try #require(entry.sets.first)
        await editor.setInterval(CardioInterval(durationS: 330, level: 3, distanceM: nil), of: set)
        await editor.setReps(5, of: set)
        await editor.appendSet(to: entry)
        #expect(transport.writes == [
            #"PATCH /api/sets/set9 {"distance_m":null,"duration_s":330,"level":3,"warmup":false}"#,
            #"POST /api/session-exercises/e9/sets {"distance_m":null,"duration_s":300,"level":3,"warmup":false}"#,
        ])
    }

    @Test func addsACardioExerciseWithFiveMinutes() async throws {
        let (editor, transport) = try makeEditor(["POST /api/sessions/w1/exercises": (201, entryJSON)])
        let catalog = #"{"exercises":[{"id":"treadmill","user_id":null,"name":"Treadmill","muscle_group":"cardio","kind":"cardio","video_url":null,"name_de":"Laufband","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-01-01T00:00:00.000Z"}]}"#
        let exercise = try #require(try MakarraJSON.decode(ExerciseList.self, from: Data(catalog.utf8)).exercises.first)
        await editor.addExercise(exercise)
        #expect(transport.writes == [#"POST /api/sessions/w1/exercises {"exercise_id":"treadmill","sets":[{"distance_m":null,"duration_s":300,"level":null}],"superset":null,"warmup_sets":[]}"#])
    }

    @Test func changesTheDateButNeverToTheFuture() async throws {
        let (editor, transport) = try makeEditor(["PATCH /api/sessions/w1": (200, workoutJSON)])
        let today = try #require(CalendarDate.today(now: now))
        await editor.setDate(try #require(today.adding(days: 1)))
        await editor.setDate(editor.workout.performedOn)
        await editor.setDate(try #require(CalendarDate("2026-11-19")))
        #expect(transport.writes == [#"PATCH /api/sessions/w1 {"performed_on":"2026-11-19"}"#])
    }

    @Test func clearsBlankNotesToNull() async throws {
        let (editor, transport) = try makeEditor(["PATCH /api/sessions/w1": (200, workoutJSON)])
        await editor.setNotes(" Beine ")
        await editor.setNotes("  ")
        #expect(transport.writes == [#"PATCH /api/sessions/w1 {"notes":null}"#])
    }

    @Test func savesChangedNotes() async throws {
        let (editor, transport) = try makeEditor(["PATCH /api/sessions/w1": (200, workoutJSON)])
        await editor.setNotes(" Push ")
        #expect(transport.writes == [#"PATCH /api/sessions/w1 {"notes":"Push"}"#])
        #expect(editor.changed && editor.error == nil)
    }

    @Test func reportsAFailedWriteAndStillReloads() async throws {
        let notFound = #"{"error":{"code":"not_found","message":"No such set."}}"#
        let (editor, transport) = try makeEditor(["PATCH /api/sets/set1": (404, notFound)])
        await editor.setReps(9, of: try #require(try firstEntry(editor).sets.first))
        #expect(editor.error == .notFound(message: "No such set.", id: nil))
        #expect(!editor.changed)
        #expect(transport.requests.last?.httpMethod == "GET")
    }

    // #228: the plan whose session_id is this workout adds its undone exercises.
    private static let linkedPlanJSON = #"{"plans":[{"id":"p1","client_request_id":null,"planned_on":"2026-11-20","title":"Beine","notes":null,"status":"done","session_id":"w1","exercises":[{"id":"pe1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge","position":1,"notes":null,"sets":[{"id":"ps1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}]},{"id":"pe2","exercise_id":"leg-press","exercise_name":"Leg Press","exercise_name_de":"Beinpresse","position":2,"notes":null,"sets":[{"id":"ps2","set_number":1,"reps":12,"weight_kg":100,"rest_seconds":90,"duration_s":null,"distance_m":null,"level":null},{"id":"ps3","set_number":2,"reps":10,"weight_kg":110,"rest_seconds":90,"duration_s":null,"distance_m":null,"level":null}]}],"created_at":"2026-11-19T20:00:00.000Z","updated_at":"2026-11-20T18:00:00.000Z"}]}"#

    @Test func showsTheUndonePlanExercisesOfAPlanWorkout() async throws {
        let (editor, transport) = try makeEditor(["GET /api/plans": (200, Self.linkedPlanJSON)])
        await editor.loadPlan()
        #expect(editor.detailEntries.map(\.id) == ["done:e1", "planned:pe2"])
        let query = try #require(transport.requests.last?.url?.query)
        #expect(query == "from=2026-11-06&to=2026-12-04")
        #expect(editor.error == nil)
    }

    @Test func offlineShowsTheLoggedEntriesWithoutAnError() async throws {
        let (editor, _) = try makeEditor([:])
        await editor.loadPlan()
        #expect(editor.detailEntries.map(\.id) == ["done:e1"])
        #expect(editor.error == nil)
    }

    @Test func aPlanOfAnotherSessionAddsNothing() async throws {
        let other = Self.linkedPlanJSON.replacingOccurrences(of: #""session_id":"w1""#, with: #""session_id":"w9""#)
        let (editor, _) = try makeEditor(["GET /api/plans": (200, other)])
        await editor.loadPlan()
        #expect(editor.detailEntries.map(\.id) == ["done:e1"])
    }

    @Test func addsAnUndoneExerciseWithItsPlannedSets() async throws {
        let (editor, transport) = try makeEditor([
            "GET /api/plans": (200, Self.linkedPlanJSON), "POST /api/sessions/w1/exercises": (201, entryJSON),
        ])
        await editor.loadPlan()
        guard case .notDone(let planned) = editor.detailEntries.last else {
            Issue.record("no undone row")
            return
        }
        await editor.addPlanned(planned)
        #expect(transport.writes == [#"POST /api/sessions/w1/exercises {"exercise_id":"leg-press","sets":[{"reps":12,"weight_kg":100},{"reps":10,"weight_kg":110}],"superset":null,"warmup_sets":[]}"#])
        #expect(editor.changed)
    }
}

struct WorkoutEditsTests {
    @Test func countsAsEditedOnlyAfterAMinute() {
        let created = Date(timeIntervalSince1970: 1_000_000)
        #expect(WorkoutEdits.editedAt(createdAt: created, updatedAt: created) == nil)
        #expect(WorkoutEdits.editedAt(createdAt: created, updatedAt: created.addingTimeInterval(60)) == nil)
        let later = created.addingTimeInterval(61)
        #expect(WorkoutEdits.editedAt(createdAt: created, updatedAt: later) == later)
    }
}

@MainActor
struct PlanActionTests {
    private func makeModel(_ transport: RouteTransport) -> TrainingModel {
        TrainingModel(
            app: login(transport), store: MemoryDraftStore(), notifier: SilentNotifier(), activity: SilentActivity(), now: { now }, defaultRest: { 90 },
            session: FakeWorkoutSession(), feedback: RecordingRestFeedback()
        )
    }

    @Test func skipsAPlanAndReloadsTheWeek() async throws {
        let transport = RouteTransport(["PATCH /api/plans/p1": (200, planJSON), "GET /api/plans": (200, #"{"plans":[]}"#)])
        let model = makeModel(transport)
        await model.skip(plan: try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8)))
        #expect(transport.writes == [#"PATCH /api/plans/p1 {"status":"skipped"}"#])
        #expect(transport.requests.last?.url?.path == "/api/plans")
        #expect(model.planError == nil)
    }

    @Test func deletesAPlan() async throws {
        let transport = RouteTransport(["DELETE /api/plans/p1": (200, deletedJSON), "GET /api/plans": (200, #"{"plans":[]}"#)])
        let model = makeModel(transport)
        await model.delete(plan: try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8)))
        #expect(transport.writes == ["DELETE /api/plans/p1"])
        #expect(model.planError == nil)
    }
}

private let pairJSON = #"{"id":"w1","client_request_id":null,"performed_on":"2026-11-20","type":"strength","notes":null,"exercises":["# + entryJSON + ","
    + entryJSON.replacingOccurrences(of: #""id":"e1""#, with: #""id":"e2""#).replacingOccurrences(of: "set1", with: "set3").replacingOccurrences(of: "set2", with: "set4")
    + #"],"created_at":"2026-11-20T18:00:00.000Z","updated_at":"2026-11-20T18:00:00.000Z"}"#

@MainActor
struct WorkoutEditorSupersetTests {
    @Test func supersetHeadingDescribesOnlyTheOtherMembers() throws {
        let grouped = pairJSON.replacingOccurrences(of: #""notes":null,"sets""#, with: #""notes":null,"superset":2,"sets""#)
        let named = grouped.replacingOccurrences(of: #""id":"e2""#, with: #""id":"e2","exercise_display_name":"Rudern""#)
        let (editor, _) = try makeEditor([:], workoutJSON: named)
        guard case .strength(let workout) = editor.workout else { throw URLError(.badServerResponse) }
        let first = try #require(workout.exercises.first)
        let second = try #require(workout.exercises.last)
        #expect(editor.letter(of: second) == "B")
        #expect(editor.partners(of: first) == ["Rudern"])
        #expect(editor.partners(of: second) == [first.displayName])
        let (plain, _) = try makeEditor([:], workoutJSON: pairJSON)
        #expect(plain.partners(of: first).isEmpty)
    }

    @Test func linkingSendsOnePatchPerEntryWithTheSameNumber() async throws {
        let (editor, transport) = try makeEditor([
            "PATCH /api/session-exercises/e1": (200, entryJSON),
            "PATCH /api/session-exercises/e2": (200, entryJSON),
        ], workoutJSON: pairJSON)
        await editor.link(try firstEntry(editor))
        #expect(transport.writes == [
            #"PATCH /api/session-exercises/e1 {"superset":1}"#,
            #"PATCH /api/session-exercises/e2 {"superset":1}"#,
        ])
    }

    @Test func unlinkingWritesNull() async throws {
        let grouped = pairJSON.replacingOccurrences(of: #""notes":null,"sets""#, with: #""notes":null,"superset":2,"sets""#)
        let (editor, transport) = try makeEditor([
            "PATCH /api/session-exercises/e1": (200, entryJSON),
            "PATCH /api/session-exercises/e2": (200, entryJSON),
        ], workoutJSON: grouped)
        #expect(editor.letter(of: try firstEntry(editor)) == "A")
        await editor.unlink(try firstEntry(editor))
        #expect(transport.writes.count == 2)
        #expect(transport.writes.first == #"PATCH /api/session-exercises/e1 {"superset":null}"#)
    }
}

@MainActor
struct WorkoutEditorOrderTests {
    @Test func movingSendsTheWholeOrderInOnePatch() async throws {
        let (editor, transport) = try makeEditor(["PATCH /api/sessions/w1": (200, pairJSON)], workoutJSON: pairJSON)
        let first = try firstEntry(editor)
        #expect(!editor.canMove(first, .up))
        #expect(editor.canMove(first, .down))
        await editor.move(first, .down)
        #expect(transport.writes == [
            #"PATCH /api/sessions/w1 {"exercise_order":[{"id":"e2","superset":null},{"id":"e1","superset":null}]}"#,
        ])
    }

    @Test func aGroupHasNothingToMoveAgainst() throws {
        let grouped = pairJSON.replacingOccurrences(of: #""notes":null,"sets""#, with: #""notes":null,"superset":2,"sets""#)
        let (editor, _) = try makeEditor([:], workoutJSON: grouped)
        let first = try firstEntry(editor)
        #expect(ExerciseOrder.Move.allCases.allSatisfy { !editor.canMove(first, $0) })
    }
}
