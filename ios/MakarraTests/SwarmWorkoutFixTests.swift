import Foundation
import Testing
@testable import Makarra

// Worker W2: draft lifecycle, finish robustness, editor bounds, machine settings, Live Activity
// guard and plan/warm-up round trips.

private let w2Start = Date(timeIntervalSince1970: 1_796_000_000)
private let w2TokenA = "ft_" + String(repeating: "a", count: 43)
private let w2TokenB = "ft_" + String(repeating: "b", count: 43)

private let w2ExerciseJSON = #"{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#
private let w2OtherExerciseJSON = #"{"id":"other","user_id":null,"name":"Other","muscle_group":"chest","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#

private let w2PlanJSON = #"""
{"id":"p1","client_request_id":"coach-1","planned_on":"2026-12-02","title":"Oberkörper A","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press - Medium Grip","exercise_name_de": null,"position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private let w2WorkoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":"Oberkörper A",
 "exercises":[{"id":"se-1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press - Medium Grip","exercise_name_de":null,"position":1,"notes":null,"superset":null,"warmup_sets":[],"sets":[{"id":"set-1","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null,"warmup":false}]}],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private let w2SetJSON = #"{"id":"set-2","set_number":2,"reps":8,"weight_kg":60,"duration_s":null,"distance_m":null,"level":null,"warmup":false}"#

private let w2PlanDoneJSON = #"""
{"id":"p1","client_request_id":"coach-1","planned_on":"2026-12-02","title":"Oberkörper A","notes":null,"status":"done","session_id":"w1",
 "exercises":[],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private func w2Profile(_ name: String, id: String? = nil) -> String {
    let idPart = id.map { #""id":"\#($0)","# } ?? ""
    return #"{\#(idPart)"display_name":"\#(name)","height_cm":null,"weekly_strength_target":3,"bar_weight_kg":20,"enabled_plates_kg":[],"plate_colors":{},"latest_bodyweight":null}"#
}

private actor W2Gate {
    private var opened = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        if opened { return }
        await withCheckedContinuation { waiters.append($0) }
    }

    func open() {
        opened = true
        for waiter in waiters { waiter.resume() }
        waiters = []
    }
}

private final class W2Transport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var routes: [String: (Int, String)]
    private var gates: [String: W2Gate] = [:]
    private var failOnce: Set<String> = []
    private var recorded: [URLRequest] = []

    init(_ routes: [String: (Int, String)] = [:], gates: [String: W2Gate] = [:], failOnce: Set<String> = []) {
        self.routes = routes
        self.gates = gates
        self.failOnce = failOnce
    }

    func set(_ key: String, _ reply: (Int, String)) {
        lock.withLock { routes[key] = reply }
    }

    func requests(_ key: String) -> [URLRequest] {
        lock.withLock {
            recorded.filter { request in
                let method = request.httpMethod ?? "GET"
                let path = request.url?.path ?? ""
                return method + " " + path == key
            }
        }
    }

    var allRequests: [URLRequest] { lock.withLock { recorded } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let key = (request.httpMethod ?? "GET") + " " + (request.url?.path ?? "")
        let result = lock.withLock { () -> (gate: W2Gate?, fails: Bool) in
            recorded.append(request)
            let fails = failOnce.remove(key) != nil
            return (fails ? nil : gates.removeValue(forKey: key), fails)
        }
        if result.fails { throw URLError(.timedOut) }
        if let gate = result.gate { await gate.wait() }
        let reply = lock.withLock { routes[key] }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

private final class W2Vault: TokenVault, @unchecked Sendable {
    var stored: String?
    init(_ stored: String?) { self.stored = stored }
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private final class W2Store: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    var failNextDelete = false
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) throws(DraftSaveError) {
        if draft == nil, failNextDelete {
            failNextDelete = false
            throw DraftSaveError(detail: "disk full")
        }
        stored = draft
    }
}

private struct W2SilentNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

private final class W2RecordingNotifier: RestNotifier, @unchecked Sendable {
    var scheduled: [Date] = []
    var cancels = 0
    func schedule(at date: Date, title: String, body: String) async { scheduled.append(date) }
    func cancel() async { cancels += 1 }
}

@MainActor
private final class W2Activity: RestActivityController {
    var synced: [WorkoutDraft?] = []
    func sync(_ draft: WorkoutDraft?) async { synced.append(draft) }
}

private final class W2Health: HealthStore, @unchecked Sendable {
    var strength: [(Date, Date)] = []
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .notAsked }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws { strength.append((start, end)) }
    func saveWeight(kg: Double, at date: Date) async throws {}
}

private final class W2Clock: @unchecked Sendable {
    var now = w2Start
}

private func w2Defaults() -> UserDefaults {
    let name = "swarm-w2-\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: name) ?? .standard
    defaults.removePersistentDomain(forName: name)
    return defaults
}

@MainActor
private func w2Model(
    _ transport: HTTPTransport,
    store: any DraftStore = W2Store(),
    notifier: any RestNotifier = W2SilentNotifier(),
    activity: any RestActivityController = W2Activity(),
    clock: W2Clock = W2Clock(),
    session: FakeWorkoutSession = FakeWorkoutSession(),
    cues: RestCues = RestCues(gong: false, haptic: false),
    defaults: UserDefaults = w2Defaults(),
    health: HealthSync? = nil,
    healthStore: W2Health? = nil,
    token: String = w2TokenA,
    restore: Bool = false
) async -> (TrainingModel, LoginState) {
    let login = LoginState(vault: W2Vault(token), defaults: defaults) { tokens in APIClient(transport: transport, tokens: tokens) }
    if restore { await login.restore() }
    var sync = health
    if let healthStore, sync == nil {
        let created = HealthSync(app: login, store: healthStore, defaults: defaults, now: { clock.now })
        _ = await created.connect(.workouts)
        sync = created
    }
    let model = TrainingModel(
        app: login, store: store, notifier: notifier, activity: activity, now: { clock.now }, defaultRest: { 90 },
        health: sync, session: session, feedback: RecordingRestFeedback(), cues: { cues },
        sleep: { _ in try await Task.sleep(for: .seconds(3600)) },
        watch: RecordingMirror(), watchStarter: FakeWatchStarter(), defaults: defaults
    )
    return (model, login)
}

@MainActor
private func w2Wait(_ condition: @MainActor () -> Bool) async throws {
    for _ in 0..<400 {
        if condition() { return }
        try await Task.sleep(for: .milliseconds(5))
    }
}

@MainActor
struct SwarmDraftOwnershipTests {
    @Test func anotherAccountCannotSeeOrOverwriteTheDraftAndTheOwnerGetsItBack() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "swarm-w2-\(UUID().uuidString)", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = FileDraftStore(url: directory.appending(path: "workout-draft.json"))
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna", id: "u-anna")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (modelA, loginA) = await w2Model(transport, store: store, token: w2TokenA, restore: true)
        await modelA.load()
        modelA.startFree()
        modelA.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        #expect(modelA.draft != nil)
        #expect(store.load()?.owner == "u-anna")
        modelA.signedOut()
        #expect(modelA.draft == nil)
        // The file stays quarantined for anna, not deleted.
        #expect(store.load()?.owner == "u-anna")

        // B signs in on the same device: the draft is not loaded, not shown, and gets quarantined.
        transport.set("GET /api/profile", (200, w2Profile("berta", id: "u-berta")))
        let (modelB, _) = await w2Model(transport, store: store, token: w2TokenB, restore: true)
        #expect(modelB.draft == nil)
        await modelB.load()
        #expect(modelB.draft == nil)
        #expect(store.load() == nil)

        // A signs back in, possibly with a rotated token: the quarantine restores the draft.
        let freshToken = "ft_" + String(repeating: "c", count: 43)
        transport.set("GET /api/profile", (200, w2Profile("anna", id: "u-anna")))
        let (modelA2, _) = await w2Model(transport, store: store, token: freshToken, restore: true)
        await modelA2.load()
        #expect(modelA2.draft != nil)
        #expect(modelA2.draft?.owner == "u-anna")
        _ = loginA
    }

    @Test func aRenameKeepsTheDraftOfTheSameAccount() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "swarm-w2-\(UUID().uuidString)", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = FileDraftStore(url: directory.appending(path: "workout-draft.json"))
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna", id: "u-anna")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (model, _) = await w2Model(transport, store: store, restore: true)
        await model.load()
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        #expect(model.draft?.owner == "u-anna")

        // The same account under a new display name: the id keeps the draft.
        transport.set("GET /api/profile", (200, w2Profile("anna-neu", id: "u-anna")))
        await model.load()
        #expect(model.draft != nil)
        #expect(model.draft?.owner == "u-anna")
        #expect(store.load()?.owner == "u-anna")
    }

    @Test func aDisplayNameStampedDraftIsMigratedOnceToTheStableID() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "swarm-w2-\(UUID().uuidString)", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = FileDraftStore(url: directory.appending(path: "workout-draft.json"))
        let day = try #require(CalendarDate("2026-12-02"))
        var legacy = WorkoutDraft.free(performedOn: day, clientRequestID: "app-legacy")
        legacy.owner = "anna"
        try store.save(legacy)
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna", id: "u-anna")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (model, _) = await w2Model(transport, store: store, restore: true)
        await model.load()
        #expect(model.draft?.clientRequestID == "app-legacy")
        #expect(model.draft?.owner == "u-anna")
        #expect(store.load()?.owner == "u-anna")
    }

    @Test func anotherAccountWithTheSameDisplayNameDoesNotGetTheDraft() async throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: "swarm-w2-\(UUID().uuidString)", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = FileDraftStore(url: directory.appending(path: "workout-draft.json"))
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna", id: "u-a")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (modelA, _) = await w2Model(transport, store: store, restore: true)
        await modelA.load()
        modelA.startFree()
        modelA.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        modelA.signedOut()

        // Same display name, different account id: not this account's draft.
        transport.set("GET /api/profile", (200, w2Profile("anna", id: "u-b")))
        let (modelB, _) = await w2Model(transport, store: store, token: w2TokenB, restore: true)
        await modelB.load()
        #expect(modelB.draft == nil)
        #expect(store.load() == nil)
    }

    @Test func signOutDetachesTimersWatchAndLiveActivity() async throws {
        let activity = W2Activity()
        let notifier = W2RecordingNotifier()
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (model, _) = await w2Model(transport, notifier: notifier, activity: activity, token: w2TokenA, restore: true)
        await model.load()
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        model.signedOut()
        await model.settleActivity()
        try? await Task.sleep(for: .milliseconds(50))
        #expect(model.draft == nil)
        #expect(activity.synced.last == .some(nil))
        #expect(notifier.cancels >= 1)
    }
}

@MainActor
struct SwarmFinishTests {
    @Test func editsDuringSubmitAreRejectedInsteadOfSilentlyLost() async throws {
        let gate = W2Gate()
        let transport = W2Transport([
            "POST /api/sessions": (201, w2WorkoutJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ], gates: ["POST /api/sessions": gate])
        let store = W2Store()
        let (model, _) = await w2Model(transport, store: store)
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        let finish = Task { await model.finish() }
        try await w2Wait { model.finishing }
        let before = model.draft
        model.addWorkSet(exerciseID: exercise.id)
        model.setReps(12, exerciseID: exercise.id, setID: exercise.sets[1].id)
        #expect(model.draft == before)
        await gate.open()
        await finish.value
        #expect(model.draft == nil)
    }

    @Test func failedFinishKeepsTheFirstEndTimeForHealthOnRetry() async throws {
        let clock = W2Clock()
        let transport = W2Transport([
            "POST /api/sessions": (201, w2WorkoutJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ], failOnce: ["POST /api/sessions"])
        let session = FakeWorkoutSession()
        let (model, _) = await w2Model(transport, clock: clock, session: session, healthStore: W2Health())
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        let exercise = try #require(model.draft?.exercises.first)
        await model.settleSession()
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        clock.now = w2Start.addingTimeInterval(3600)
        await model.finish()
        #expect(model.finishError != nil)
        let frozenEnd = w2Start.addingTimeInterval(3600)
        #expect(model.draft?.endedAt == frozenEnd)
        // Collection was frozen at the first finish, not at the retry hours later.
        #expect(session.finished == [frozenEnd])
        clock.now = w2Start.addingTimeInterval(10_000)
        await model.finish()
        #expect(model.draft == nil)
        #expect(session.finished == [frozenEnd])
        #expect(model.finishedDurationSeconds == 3600)
    }

    @Test func lostResponseRetryReplaysFrozenPayloadAndAppliesNewerSet() async throws {
        let transport = W2Transport([
            "POST /api/sessions": (201, w2WorkoutJSON),
            "POST /api/session-exercises/se-1/sets": (201, w2SetJSON),
            "PATCH /api/plans/p1": (200, w2PlanDoneJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ], failOnce: ["POST /api/sessions"])
        let (model, _) = await w2Model(transport)
        model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(w2PlanJSON.utf8)))
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await model.finish()
        #expect(model.finishError != nil)
        // The user adds another completed set before retrying the upload.
        model.addWorkSet(exerciseID: exercise.id)
        let second = try #require(model.draft?.exercises.first?.sets.last)
        await model.toggleSet(exerciseID: exercise.id, setID: second.id)
        await model.finish()
        #expect(model.finishError == nil)
        #expect(model.draft == nil)
        let posts = transport.requests("POST /api/sessions")
        #expect(posts.count == 2)
        let firstBody = try #require(posts.first?.httpBody)
        let retryBody = try #require(posts.last?.httpBody)
        #expect(firstBody == retryBody)
        let appended = transport.requests("POST /api/session-exercises/se-1/sets")
        #expect(appended.count == 1)
        let appendBody = try #require(appended.first.flatMap { $0.httpBody.flatMap { String(data: $0, encoding: .utf8) } })
        #expect(appendBody.contains("\"reps\":8"))
    }

    @Test func invalidDoneSetBlocksFinishAndNamesTheRow() async throws {
        let (model, _) = await w2Model(W2Transport())
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        let exercise = try #require(model.draft?.exercises.first)
        model.setReps(102, exerciseID: exercise.id, setID: exercise.sets[0].id)
        #expect(model.draft?.exercises.first?.sets[0].reps == 8)
        var draft = try #require(model.draft)
        draft.exercises[0].sets[0].done = true
        draft.exercises[0].sets[0].reps = 102
        let problem = try #require(draft.validationProblem)
        #expect(problem.message.contains("Row"))
        #expect(problem.message.contains("Satz 1"))
        let ok = WorkoutDraft.free(performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        #expect(ok.validationProblem == nil)
    }
}

@MainActor
struct SwarmEditorTests {
    @Test func capsStopExtraWarmupsSetsAndSwaps() throws {
        var draft = WorkoutDraft.free(performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        let id = UUID()
        draft.exercises = [WorkoutDraft.DraftExercise(
            id: id, exerciseID: "row", name: "Row", notes: nil,
            sets: (0..<10).map { _ in WorkoutDraft.DraftSet(id: UUID(), reps: 5, weightKg: 20, restSeconds: 60, done: false, warmup: true) }
                + (0..<100).map { _ in WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: 60, restSeconds: 90, done: false) },
            equipmentRaw: nil
        )]
        #expect(!draft.canAddWarmupSet(exerciseID: id))
        #expect(!draft.canAddWorkSet(exerciseID: id))
        draft.addWarmupSet(exerciseID: id)
        draft.addWorkSet(exerciseID: id)
        #expect(draft.exercises[0].sets.count == 110)
        draft.toggleWarmup(exerciseID: id, setID: draft.exercises[0].sets[0].id)
        #expect(draft.exercises[0].sets.filter(\.isWarmup).count == 10)
    }

    @Test func progressionHintForSwappedExerciseIsIgnored() async throws {
        let gate = W2Gate()
        let transport = W2Transport([
            "GET /api/exercises/row/progression": (200, Fixture.progressionAddWeight),
            "GET /api/exercises/other/progression": (200, Fixture.progressionNoHistory),
        ], gates: ["GET /api/exercises/row/progression": gate])
        let (model, _) = await w2Model(transport)
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8)))
        let row = try #require(model.draft?.exercises.first)
        model.swapExercise(exerciseID: row.id, to: try MakarraJSON.decode(Exercise.self, from: Data(w2OtherExerciseJSON.utf8)))
        await gate.open()
        await model.settlePrefill()
        #expect(model.draft?.exercises.first?.exerciseID == "other")
        #expect(model.draft?.exercises.first?.sets.allSatisfy { $0.weightKg == nil } == true)
    }

    @Test func failedDraftRemovalShowsWarningAndDoesNotResurrectOnRelaunch() async throws {
        let store = W2Store()
        let defaults = w2Defaults()
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (model, _) = await w2Model(transport, store: store, defaults: defaults, restore: true)
        await model.load()
        model.startFree()
        store.failNextDelete = true
        await model.discard()
        #expect(model.draft == nil)
        #expect(model.draftSaveFailed)
        #expect(store.stored != nil)

        // Relaunch before retrying: the stale file is hidden by the terminal tombstone.
        let (relaunched, _) = await w2Model(transport, store: store, defaults: defaults, restore: true)
        #expect(relaunched.draft == nil)
        relaunched.retryDraftSave()
        #expect(!relaunched.draftSaveFailed)
        #expect(store.stored == nil)
    }

    @Test func weightParsingAcceptsLocalizedDigitsAndRoundTrips() {
        let arabic = Locale(identifier: "ar_EG")
        let text = WeightInput.text(for: 61.25, locale: arabic)
        #expect(WeightInput.parse(text, locale: arabic) == .value(61.25))
        #expect(WeightInput.parse("٦١٫٢٥", locale: arabic) == .value(61.25))
        #expect(WeightInput.parse("62,5", locale: Locale(identifier: "en_US")) == .value(62.5))
        #expect(WeightInput.parse("1 500", locale: Locale(identifier: "de_DE")) == .invalid)
        #expect(WeightInput.parse("abc", locale: arabic) == .invalid)
    }

    @Test func skippedLiveActivitySkipWithWrongWorkoutOrDeadlineDoesNothing() async throws {
        let notifier = W2RecordingNotifier()
        let transport = W2Transport()
        let (model, _) = await w2Model(transport, notifier: notifier)
        model.startFree()
        let exercise = try MakarraJSON.decode(Exercise.self, from: Data(w2ExerciseJSON.utf8))
        model.addExercise(exercise)
        let draftExercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: draftExercise.id, setID: draftExercise.sets[0].id)
        let end = try #require(model.draft?.rest.endsAt)
        let workoutID = try #require(model.draft?.clientRequestID)
        await model.skipRest(workoutID: "other", expectedEndsAt: end)
        #expect(model.draft?.rest.endsAt == end)
        await model.skipRest(workoutID: workoutID, expectedEndsAt: end.addingTimeInterval(1))
        #expect(model.draft?.rest.endsAt == end)
        await model.skipRest(workoutID: workoutID, expectedEndsAt: end)
        #expect(model.draft?.rest.endsAt == nil)
    }

    @Test func timedWarmupsSurvivePlanBodyAndRepeat() throws {
        var item = PlanItem(
            exerciseID: "plank", name: "Plank",
            targets: .hold([.init(seconds: 30, weightKg: 10, restSeconds: 60)]),
            warmups: [.init(reps: 1, weightKg: 5, restSeconds: 30, holdSeconds: 15)]
        )
        #expect(item.warmups.count == 1)
        #expect(item.body.warmupSets == [.hold(seconds: 15, weightKg: 5, restSeconds: 30)])
        item.warmups[0].holdSeconds = 20
        #expect(item.body.warmupSets == [.hold(seconds: 20, weightKg: 5, restSeconds: 30)])

        let dated = try #require(CalendarDate("2026-12-02"))
        let warmup = SetEntry(id: "w1", setNumber: 1, reps: 1, weightKg: 5, durationS: 15, warmup: true)
        let work = SetEntry(id: "s1", setNumber: 2, reps: 1, weightKg: 10, durationS: 30)
        let workout = StrengthWorkout(
            id: "w1", clientRequestID: nil, performedOn: dated, notes: nil,
            exercises: [WorkoutExercise(id: "pe1", exerciseID: "plank", exerciseName: "Plank", position: 1, warmupSets: [warmup], sets: [work], exerciseMeasureRaw: "time", exerciseEquipmentRaw: nil)],
            createdAt: w2Start, updatedAt: w2Start
        )
        let repeated = PlanDraft.repeating(workout)
        #expect(repeated.items.first?.warmups.first?.holdSeconds == 15)
        #expect(repeated.items.first?.warmups.first?.weightKg == 5)
    }

    @Test func swimOnlyWeekIsAnnouncedAndMarked() throws {
        let day = try #require(CalendarDate("2026-12-02"))
        let swim = SwimWorkout(id: "sw1", clientRequestID: nil, performedOn: day, notes: nil, durationMin: 30, distanceM: 1000, poolLengthM: 25, kcal: nil, createdAt: w2Start, updatedAt: w2Start)
        let days = KraftStats.weekDays([.swim(swim)], today: try #require(CalendarDate("2026-12-03")))
        let wednesday = try #require(days.first { $0.date == day })
        #expect(wednesday.swim)
        let label = KraftStats.weekAccessibilityLabel(days)
        #expect(label.contains("Mittwoch"))
        #expect(label.contains("Schwimmen"))
        #expect(!label.contains("noch kein Training"))
    }

    @Test func liveActivitySkipIntentCarriesTheWorkoutAndDeadline() async throws {
        let deadline = w2Start.addingTimeInterval(90)
        let previous = RestSkip.handler
        var seen: RestSkip.Request?
        RestSkip.handler = { seen = RestSkip.pendingRequest }
        defer { RestSkip.handler = previous }
        _ = try await SkipRestIntent(workoutID: "app-7", expectedRestEndsAt: deadline).perform()
        #expect(seen == RestSkip.Request(workoutID: "app-7", expectedRestEndsAt: deadline))
        #expect(RestSkip.pendingRequest == nil)
    }

    @Test func historyKeepsQuarterKiloLoads() throws {
        let set = SetEntry(id: "s1", setNumber: 1, reps: 5, weightKg: 61.25)
        #expect(LogFormat.set(set, locale: Locale(identifier: "de_DE")) == "5 × 61,25 kg")
        #expect(LogFormat.kg(84.2, locale: Locale(identifier: "de_DE")) == "84,2 kg")
        #expect(HoldFormat.hold(seconds: 30, weightKg: 61.25, locale: Locale(identifier: "de_DE")) == "30 s · 61,25 kg")
    }
}

@MainActor
struct SwarmPlanAndSettingsTests {
    @Test func plateHintsUseInjectedPreferences() async {
        let defaults = w2Defaults()
        let cached = PlateSettings(barKg: 15, enabledPlatesKg: [10])
        PlateSettingsStore.save(cached, defaults: defaults)
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna", id: "u-anna")),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (model, _) = await w2Model(transport, defaults: defaults, restore: true)
        #expect(model.plateSettings == cached)

        await model.load()
        #expect(model.plateSettings.enabledPlatesKg.isEmpty)
        #expect(PlateSettingsStore.load(defaults: defaults) == model.plateSettings)
    }

    @Test func planCompletionRetrySurvivesLaterAndRelaunch() async throws {
        let defaults = w2Defaults()
        let transport = W2Transport([
            "GET /api/profile": (200, w2Profile("anna")),
            "POST /api/sessions": (201, w2WorkoutJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let (model, _) = await w2Model(transport, defaults: defaults, restore: true)
        await model.load()
        model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(w2PlanJSON.utf8)))
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await model.finish()
        let pending = try #require(model.unmarkedPlan)
        #expect(model.unmarkedPlanPromptVisible)
        model.dismissUnmarkedPlan()
        #expect(!model.unmarkedPlanPromptVisible)
        #expect(model.unmarkedPlan == pending)

        // Relaunch with the same account restores the pending completion.
        let (relaunched, _) = await w2Model(transport, defaults: defaults, restore: true)
        await relaunched.load()
        #expect(relaunched.unmarkedPlan == pending)

        transport.set("PATCH /api/plans/p1", (200, w2PlanDoneJSON))
        await relaunched.retryPlanCompletion(pending)
        #expect(relaunched.unmarkedPlan == nil)
    }

    @Test func machineSettingsFailedLoadIsNotEmptyAndStaleLoadCannotOverwriteSave() async throws {
        let path = "/api/exercises/leg-press/settings"
        let seatJSON = #"{"exercise_id":"leg-press","settings":[{"label":"Sitz","value":"4"}],"updated_at":"2026-12-04T08:00:00.000Z"}"#
        let gate = W2Gate()
        let transport = W2Transport([
            "GET " + path: (200, seatJSON),
            "PUT " + path: (200, #"{"exercise_id":"leg-press","settings":[{"label":"Griff","value":"eng"}],"updated_at":"2026-12-04T08:00:00.000Z"}"#),
        ], gates: ["GET " + path: gate])
        let login = LoginState(vault: W2Vault(w2TokenA)) { tokens in APIClient(transport: transport, tokens: tokens) }
        let loadTask = Task { await login.machineSettings.load(exerciseID: "leg-press", using: login) }
        try await w2Wait { login.machineSettings.state(for: "leg-press") == .loading }
        try await login.machineSettings.save([MachineSetting(label: "Griff", value: "eng")], exerciseID: "leg-press", using: login)
        #expect(login.machineSettings.settings(for: "leg-press") == [MachineSetting(label: "Griff", value: "eng")])
        await gate.open()
        await loadTask.value
        #expect(login.machineSettings.settings(for: "leg-press") == [MachineSetting(label: "Griff", value: "eng")])

        let failing = LoginState(vault: W2Vault(w2TokenA)) { tokens in APIClient(transport: W2Transport(["GET " + path: (500, #"{"error":{"code":"internal","message":"down"}}"#)]), tokens: tokens) }
        await failing.machineSettings.load(exerciseID: "leg-press", using: failing)
        #expect(!failing.machineSettings.isLoaded("leg-press"))
        if case .failed = failing.machineSettings.state(for: "leg-press") {} else { Issue.record("expected failed state") }
    }
}
