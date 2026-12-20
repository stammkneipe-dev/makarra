import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "b", count: 43)
private let start = Date(timeIntervalSince1970: 1_796_000_000)

private let planJSON = #"""
{"id":"p1","client_request_id":"coach-1","planned_on":"2026-12-02","title":"Oberkörper A","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"barbell-bench-press-medium-grip","exercise_name":"Barbell Bench Press - Medium Grip","exercise_name_de": null,"position":1,"notes":null,
   "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null},{"id":"s2","set_number":2,"reps":8,"weight_kg":60,"rest_seconds":150,"duration_s":null,"distance_m":null,"level":null}]},
  {"id":"pe2","exercise_id":"plank","exercise_name":"Plank","exercise_name_de": null,"position":2,"notes":"45 Sekunden","sets":[{"id":"s3","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private let workoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":"Oberkörper A","exercises":[],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private func decodePlan() throws -> Plan {
    try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8))
}

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private final class RecordingNotifier: RestNotifier, @unchecked Sendable {
    var scheduled: [Date] = []
    var cancels = 0
    func schedule(at date: Date, title: String, body: String) async { scheduled.append(date) }
    func cancel() async { cancels += 1 }
}

@MainActor
private final class RecordingActivity: RestActivityController {
    var synced: [WorkoutDraft?] = []
    func sync(_ draft: WorkoutDraft?) async { synced.append(draft) }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Answers by method and last path segment, and records every request.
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
private func makeModel(
    _ transport: RouteTransport,
    store: MemoryDraftStore = MemoryDraftStore(),
    notifier: RecordingNotifier = RecordingNotifier(),
    activity: RecordingActivity = RecordingActivity(),
    defaults: UserDefaults = .standard
) -> TrainingModel {
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
    return TrainingModel(
        app: login, store: store, notifier: notifier, activity: activity, now: { start }, defaultRest: { 90 },
        session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), sleep: { try await Task.sleep(for: $0) },
        defaults: defaults
    )
}

/// A fresh suite per test, so the persisted plan-cancel outbox never leaks between tests.
private func scratchDefaults() -> UserDefaults {
    let suite = "dev.stammkneipe.makarra.tests." + UUID().uuidString
    let defaults = UserDefaults(suiteName: suite) ?? .standard
    defaults.removePersistentDomain(forName: suite)
    return defaults
}

struct RestTimerTests {
    @Test func countsDownFromTheEndDate() {
        var timer = RestTimer()
        timer.start(seconds: 120, now: start)
        #expect(timer.remaining(at: start.addingTimeInterval(90)) == 30)
        #expect(timer.remaining(at: start.addingTimeInterval(121)) == nil)
    }

    @Test func aNewStartReplacesTheRunningRest() {
        var timer = RestTimer()
        timer.start(seconds: 120, now: start)
        timer.start(seconds: 60, now: start.addingTimeInterval(30))
        #expect(timer.endsAt == start.addingTimeInterval(90))
    }

    @Test func skipAndZeroRestLeaveNoTimer() {
        var timer = RestTimer()
        timer.start(seconds: 120, now: start)
        timer.skip()
        #expect(timer.endsAt == nil)
        timer.start(seconds: 0, now: start)
        #expect(timer.endsAt == nil)
    }
}

struct WorkoutDraftTests {
    @Test func takesTheTargetSetsFromThePlan() throws {
        let draft = WorkoutDraft.from(plan: try decodePlan(), performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        #expect(draft.exercises.map(\.sets.count) == [2, 1])
        #expect(draft.exercises[0].sets[0].restSeconds == 150)
        #expect(draft.exercises[1].sets[0].weightKg == nil)
        #expect(draft.doneSetCount == 0)
        #expect(draft.newWorkout() == nil)
    }

    @Test func finishButtonCountsWorkSetsOnly() throws {
        var draft = WorkoutDraft.from(plan: try decodePlan(), performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        draft.exercises[0].sets[0].warmup = true
        draft.exercises[0].sets[0].done = true
        draft.exercises[0].sets[1].done = true
        #expect(draft.doneSetCount == 2)
        #expect(draft.doneWorkSetCount == 1)
    }

    @Test func logsOnlyCompletedSetsAndBodyweightAsZero() throws {
        var draft = WorkoutDraft.from(plan: try decodePlan(), performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        draft.exercises[0].sets[0].done = true
        draft.exercises[1].sets[0].done = true
        guard case .strength(let requestID, _, _, let exercises) = try #require(draft.newWorkout()) else {
            Issue.record("expected a strength workout")
            return
        }
        #expect(requestID == "app-1")
        #expect(exercises.map(\.sets.count) == [1, 1])
        #expect(exercises[1].sets[0] == RatedSet(.strength(reps: 1, weightKg: 0)))
    }

    @Test func survivesASaveAndLoad() throws {
        let draft = WorkoutDraft.from(plan: try decodePlan(), performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        let data = try MakarraJSON.encode(draft)
        #expect(try MakarraJSON.decode(WorkoutDraft.self, from: data) == draft)
    }
}

@MainActor
struct TrainingModelTests {
    @Test func completingASetStartsItsRestAndSchedulesTheBell() async throws {
        let notifier = RecordingNotifier()
        let model = makeModel(RouteTransport([:]), notifier: notifier)
        model.start(plan: try decodePlan())
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        #expect(model.draft?.rest.endsAt == start.addingTimeInterval(150))
        #expect(notifier.scheduled == [start.addingTimeInterval(150)])
        await model.skipRest()
        #expect(model.draft?.rest.endsAt == nil)
        #expect(notifier.cancels == 1)
    }

    @Test func addedExercisesUseTheConfiguredRestAndPlanSetsKeepTheirs() async throws {
        let exerciseJSON = #"{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#
        let exercise = try MakarraJSON.decode(Exercise.self, from: Data(exerciseJSON.utf8))
        let model = makeModel(RouteTransport([:]))
        model.start(plan: try decodePlan())
        model.addExercise(exercise)
        let draft = try #require(model.draft)
        #expect(draft.exercises[0].sets.map(\.restSeconds) == [150, 150])
        #expect(draft.exercises.last?.sets.map(\.restSeconds) == [90, 90, 90])
    }

    @Test func keepsTheDraftWhenTheSessionPostFails() async throws {
        let store = MemoryDraftStore()
        let model = makeModel(RouteTransport([:]), store: store)
        model.start(plan: try decodePlan())
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await model.finish()
        #expect(model.finishError != nil)
        #expect(store.stored != nil)
    }

    @Test func postsOnceThenMarksThePlanDoneAndClearsTheDraft() async throws {
        let transport = RouteTransport([
            "POST /api/sessions": (201, workoutJSON),
            "PATCH /api/plans/p1": (200, planJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let store = MemoryDraftStore()
        let model = makeModel(transport, store: store)
        model.start(plan: try decodePlan())
        let requestID = try #require(model.draft?.clientRequestID)
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await model.finish()
        #expect(model.finishError == nil)
        #expect(model.draft == nil)
        #expect(store.stored == nil)
        // The Kraft tab offers "Als Vorlage speichern" for the saved workout.
        #expect(model.finished?.id == "w1")

        let post = try #require(transport.requests.first { $0.httpMethod == "POST" && $0.url?.path == "/api/sessions" })
        let body = try #require(post.httpBody).utf8String
        #expect(body.contains("\"client_request_id\":\"\(requestID)\""))
        let patch = try #require(transport.requests.first { $0.httpMethod == "PATCH" })
        #expect(try #require(patch.httpBody).utf8String.contains("\"session_id\":\"w1\""))
    }

    @Test func discardingAPlanWorkoutCancelsWithTheStartedAtItRead() async throws {
        let started = planJSON.replacingOccurrences(
            of: "\"session_id\":null,",
            with: "\"session_id\":null,\"started_at\":\"2026-12-02T17:00:00.000Z\",")
        let transport = RouteTransport([
            "POST /api/plans/p1/start": (200, started),
            "POST /api/plans/p1/cancel": (200, started),
        ])
        let model = makeModel(transport, defaults: scratchDefaults())
        model.start(plan: try decodePlan())
        await model.discard()
        let cancel = try #require(transport.requests.first { $0.url?.path == "/api/plans/p1/cancel" })
        let body = try #require(cancel.httpBody).utf8String
        #expect(body.contains("\"expected_started_at\":\"2026-12-02T17:00:00.000Z\""))
    }

    @Test func discardingWithoutAStartAnswerSendsNoCancel() async throws {
        let transport = RouteTransport([:])
        let model = makeModel(transport, defaults: scratchDefaults())
        model.start(plan: try decodePlan())
        await model.discard()
        #expect(!transport.requests.contains { $0.url?.path.hasSuffix("/cancel") == true })
    }

    /// The started_at is bound to the draft, so a relaunch retries the same cancel offline.
    @Test func anOfflineCancelRetriesAfterRelaunchWithTheSameStartedAt() async throws {
        let defaults = scratchDefaults()
        let started = startedPlanJSON()
        let first = RouteTransport(["POST /api/plans/p1/start": (200, started)])
        let model = makeModel(first, defaults: defaults)
        model.start(plan: try decodePlan())
        await model.discard()
        #expect(first.requests.contains { $0.url?.path == "/api/plans/p1/cancel" })

        let second = RouteTransport(["POST /api/plans/p1/cancel": (200, started)])
        let relaunched = makeModel(second, defaults: defaults)
        await relaunched.load()
        let cancel = try #require(second.requests.first { $0.url?.path == "/api/plans/p1/cancel" })
        let body = try #require(cancel.httpBody).utf8String
        #expect(body.contains("\"expected_started_at\":\"2026-12-02T17:00:00.000Z\""))
    }

    @Test func aStaleCancelIsDroppedWithoutRetry() async throws {
        let defaults = scratchDefaults()
        let started = startedPlanJSON()
        let first = RouteTransport(["POST /api/plans/p1/start": (200, started)])
        let model = makeModel(first, defaults: defaults)
        model.start(plan: try decodePlan())
        await model.discard()

        let stale = #"{"error":{"code":"conflict","message":"The start lock changed.","details":{"id":"p1","reason":"stale"}}}"#
        let second = RouteTransport(["POST /api/plans/p1/cancel": (409, stale)])
        let relaunched = makeModel(second, defaults: defaults)
        await relaunched.load()
        #expect(second.requests.filter { $0.url?.path == "/api/plans/p1/cancel" }.count == 1)

        let third = RouteTransport(["POST /api/plans/p1/cancel": (200, started)])
        let again = makeModel(third, defaults: defaults)
        await again.load()
        #expect(!third.requests.contains { $0.url?.path == "/api/plans/p1/cancel" })
    }

    @Test func aRestoredDraftKeepsItsStartedAt() throws {
        let store = MemoryDraftStore()
        var draft = WorkoutDraft.from(
            plan: try decodePlan(),
            performedOn: try #require(CalendarDate.today(now: start)),
            clientRequestID: "d1")
        draft.planStartedAt = Timestamp.parse("2026-12-02T17:00:00.000Z")
        store.save(draft)

        let restored = makeModel(RouteTransport([:]), store: store, defaults: scratchDefaults())
        #expect(restored.draft?.planStartedAt == draft.planStartedAt)
    }

    /// The cancel of a discarded draft is chained before the restart of the same plan, so the
    /// restart can never replay the old start and lose its lock to the old cancel.
    @Test func aRestartOfTheSamePlanRunsAfterItsCancel() async throws {
        let started = startedPlanJSON()
        let transport = RouteTransport([
            "POST /api/plans/p1/start": (200, started),
            "POST /api/plans/p1/cancel": (200, started),
        ])
        let model = makeModel(transport, defaults: scratchDefaults())
        let plan = try decodePlan()
        model.start(plan: plan)
        await model.discard()
        model.start(plan: plan)
        try await Task.sleep(for: .milliseconds(200))

        let paths = transport.requests.map { $0.url?.path ?? "" }.filter { $0.hasPrefix("/api/plans/p1") }
        #expect(paths == ["/api/plans/p1/start", "/api/plans/p1/cancel", "/api/plans/p1/start"])
    }

    private func startedPlanJSON(millis: String = "000") -> String {
        planJSON.replacingOccurrences(
            of: "\"session_id\":null,",
            with: "\"session_id\":null,\"started_at\":\"2026-12-02T17:00:00.\(millis)Z\",")
    }

    /// An offline cancel stays queued; restarting the same plan must drop it, because the server
    /// replays the same started_at and a later retry would unlock the running workout.
    @Test func restartingTheSamePlanSupersedesAQueuedOfflineCancel() async throws {
        let defaults = scratchDefaults()
        let started = startedPlanJSON()
        let offline = RouteTransport(["POST /api/plans/p1/start": (200, started)])
        let model = makeModel(offline, defaults: defaults)
        let plan = try decodePlan()
        model.start(plan: plan)
        await model.discard()
        #expect(offline.requests.contains { $0.url?.path == "/api/plans/p1/cancel" })

        let second = RouteTransport(["POST /api/plans/p1/start": (200, started)])
        let restarted = makeModel(second, defaults: defaults)
        restarted.start(plan: plan)
        await restarted.retryPendingPlanCancels()
        #expect(!second.requests.contains { $0.url?.path == "/api/plans/p1/cancel" })
    }

    /// The Worker writes millisecond timestamps; the cancel must echo them unchanged.
    @Test func theCancelEchoesStartedAtToTheMillisecond() throws {
        let plan = try MakarraJSON.decode(Plan.self, from: Data(startedPlanJSON(millis: "123").utf8))
        let startedAt = try #require(plan.startedAt)
        let endpoint = try Endpoint<Plan>.cancelPlan(id: "p1", expectedStartedAt: startedAt)
        let body = try #require(endpoint.body).utf8String
        #expect(body.contains("\"expected_started_at\":\"2026-12-02T17:00:00.123Z\""))
    }

    @Test func retriesWithTheSameRequestIDAfterAFailedPost() async throws {
        let transport = RouteTransport([:])
        let model = makeModel(transport)
        model.start(plan: try decodePlan())
        let requestID = try #require(model.draft?.clientRequestID)
        let exercise = try #require(model.draft?.exercises.first)
        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await model.finish()
        transport.routes = ["POST /api/sessions": (200, workoutJSON), "PATCH /api/plans/p1": (200, planJSON), "GET /api/plans": (200, #"{"plans":[]}"#)]
        await model.finish()
        let posts = transport.requests.filter { $0.httpMethod == "POST" && $0.url?.path == "/api/sessions" }.compactMap { $0.httpBody?.utf8String }
        #expect(posts.count == 2)
        #expect(posts.allSatisfy { $0.contains(requestID) })
        #expect(model.draft == nil)
    }

    @Test func splitsTodayFromTheComingDays() async throws {
        let later = planJSON.replacingOccurrences(of: "\"p1\"", with: "\"p2\"").replacingOccurrences(of: "2026-12-02", with: "2026-12-05")
        let today = planJSON.replacingOccurrences(of: "2026-12-02", with: try #require(CalendarDate.today(now: start)).description)
        let transport = RouteTransport(["GET /api/plans": (200, #"{"plans":["# + today + "," + later + "]}")])
        let model = makeModel(transport)
        await model.load()
        guard case .loaded(let todays, let upcoming) = model.phase else {
            Issue.record("not loaded: \(model.phase)")
            return
        }
        #expect(todays.map(\.id) == ["p1"])
        #expect(upcoming.map(\.id) == ["p2"])
    }

    /// The app stayed open over midnight: tomorrow's plan was under "Demnächst" and must move to
    /// "Heute" once the Kraft tab sees the new day.
    @Test func movesTomorrowsPlanToTodayAfterADayChange() async throws {
        let clock = MovableClock()
        let tomorrow = try #require(CalendarDate.today(now: start)?.adding(days: 1))
        let plan = planJSON.replacingOccurrences(of: "2026-12-02", with: tomorrow.description)
        let transport = RouteTransport(["GET /api/plans": (200, #"{"plans":["# + plan + "]}")])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let model = TrainingModel(
            app: login, store: MemoryDraftStore(), notifier: RecordingNotifier(), activity: RecordingActivity(),
            now: { clock.now }, defaultRest: { 90 }, session: FakeWorkoutSession(), feedback: RecordingRestFeedback(),
            sleep: { try await Task.sleep(for: $0) }
        )
        await model.load()
        #expect(model.phase == .loaded(today: [], upcoming: [try decodePlan(on: tomorrow)]))
        #expect(!model.plansStale)

        clock.now = start.addingTimeInterval(24 * 60 * 60)
        #expect(model.plansStale)
        await model.load()
        #expect(model.phase == .loaded(today: [try decodePlan(on: tomorrow)], upcoming: []))
        #expect(!model.plansStale)
    }

    /// Plans the coach or MCP added elsewhere show after a foreground once the last load is over an
    /// hour old; a short trip away does not reload. `start` is 01:53 in Berlin, so +61 min is the same day.
    @Test func plansGoStaleAfterAnHourOnTheSameDay() async throws {
        let clock = MovableClock()
        let transport = RouteTransport(["GET /api/plans": (200, #"{"plans":[]}"#)])
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let model = TrainingModel(
            app: login, store: MemoryDraftStore(), notifier: RecordingNotifier(), activity: RecordingActivity(),
            now: { clock.now }, defaultRest: { 90 }, session: FakeWorkoutSession(), feedback: RecordingRestFeedback(),
            sleep: { try await Task.sleep(for: $0) }
        )
        #expect(!model.plansStale)
        await model.load()

        clock.now = start.addingTimeInterval(10 * 60)
        #expect(!model.plansStale)

        clock.now = start.addingTimeInterval(61 * 60)
        #expect(CalendarDate.today(now: clock.now) == CalendarDate.today(now: start))
        #expect(model.plansStale)
        await model.load()
        #expect(!model.plansStale)
    }
}

/// A clock tests can move.
private final class MovableClock: @unchecked Sendable {
    var now = start
}

private func decodePlan(on day: CalendarDate) throws -> Plan {
    try MakarraJSON.decode(Plan.self, from: Data(planJSON.replacingOccurrences(of: "2026-12-02", with: day.description).utf8))
}

@MainActor
struct RestActivityTests {
    @Test func describesTheNextOpenSetAndTheRunningRest() throws {
        var draft = WorkoutDraft.from(plan: try decodePlan(), performedOn: try #require(CalendarDate("2026-12-02")), clientRequestID: "app-1")
        draft.exercises[0].sets[0].done = true
        draft.exercises[0].sets[1].done = true
        draft.rest.start(seconds: 150, now: start)
        let state = draft.activityState
        #expect(state.exerciseName == "Plank")
        #expect(state.setsDone == 2)
        #expect(state.setsTotal == 3)
        #expect(state.restEndsAt == start.addingTimeInterval(150))
        #expect(state.restStartsAt == start)
    }

    @Test func followsTheRestFromStartToSkipToFinish() async throws {
        let activity = RecordingActivity()
        let transport = RouteTransport([
            "POST /api/sessions": (201, workoutJSON),
            "PATCH /api/plans/p1": (200, planJSON),
            "GET /api/plans": (200, #"{"plans":[]}"#),
        ])
        let model = makeModel(transport, activity: activity)
        model.start(plan: try decodePlan())
        let exercise = try #require(model.draft?.exercises.first)

        await model.toggleSet(exerciseID: exercise.id, setID: exercise.sets[0].id)
        await model.settleActivity()
        #expect(activity.synced.last??.rest.endsAt == start.addingTimeInterval(150))

        await model.skipRest()
        await model.settleActivity()
        #expect(activity.synced.last??.rest.endsAt == nil)
        #expect(activity.synced.last??.activityState.setsDone == 1)

        await model.finish()
        await model.settleActivity()
        #expect(activity.synced.last == .some(nil))
    }

    @Test func endsTheActivityWhenTheWorkoutIsDiscarded() async throws {
        let activity = RecordingActivity()
        let model = makeModel(RouteTransport([:]), activity: activity)
        model.start(plan: try decodePlan())
        await model.discard()
        await model.settleActivity()
        #expect(activity.synced.last == .some(nil))
    }
}

private extension Data {
    var utf8String: String { String(decoding: self, as: UTF8.self) }
}
