import Foundation
import Testing
@testable import Makarra

// Issue #223: "Training beenden" on the watch finishes the workout through the phone's finish path.

private let validToken = "ft_" + String(repeating: "z", count: 43)
private let start = Date(timeIntervalSince1970: 1_796_000_000)

private let planJSON = #"""
{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Oberkörper","notes":null,"status":"planned","session_id":null,
 "exercises":[{"id":"pe1","exercise_id":"bench","exercise_name":"bench","exercise_name_de":"Bankdrücken","position":1,"notes":null,"superset":null,
   "warmup_sets":[{"id":"w1","set_number":1,"reps":8,"weight_kg":40,"rest_seconds":60,"duration_s":null,"distance_m":null,"level":null,"warmup":true}],
   "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"warmup":false},
           {"id":"s2","set_number":2,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null,"warmup":false}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}
"""#

private let workoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":"Oberkörper","exercises":[],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

private let planDoneJSON = #"""
{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Oberkörper","notes":null,"status":"done","session_id":"w1","exercises":[],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

/// Saves every workout, marks every plan done, lists no plans; records each request.
private final class RecordingTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var log: [String] = []

    var requests: [String] { lock.withLock { log } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let key = (request.httpMethod ?? "GET") + " " + (request.url?.path ?? "")
        lock.withLock { log.append(key) }
        let body = switch request.httpMethod {
        case "POST": workoutJSON
        case "PATCH": planDoneJSON
        default: #"{"plans":[]}"#
        }
        guard let url = request.url, let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)
        else { throw URLError(.badURL) }
        return (Data(body.utf8), response)
    }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { validToken }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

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

/// Health workouts connected, so a watch that can record records (ADR-014).
private struct ConnectedHealth: HealthStore {
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .allowed }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}
    func saveWeight(kg: Double, at date: Date) async throws {}
}

/// A watch-recorded plan workout, wired through the real `PhoneWatchLink`.
@MainActor
private final class Rig {
    let channel = FakeWatchChannel()
    let transport = RecordingTransport()
    let store = MemoryDraftStore()
    /// Nil while the app has no live model, as before `MakarraApp` built one.
    var live: TrainingModel?
    let model: TrainingModel
    lazy var link = PhoneWatchLink(
        channel: channel, model: { [unowned self] in self.live }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start }
    )

    init(suite: String) async throws {
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let login = LoginState(vault: MemoryVault()) { [transport] tokens in APIClient(transport: transport, tokens: tokens) }
        let health = HealthSync(app: login, store: ConnectedHealth(), defaults: defaults, now: { start })
        _ = await health.connect(.workouts)
        let mirror = Mirror()
        model = TrainingModel(
            app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
            health: health, session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
            warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: mirror, watchStarter: FakeWatchStarter(available: true)
        )
        live = model
        mirror.link = link
        model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8)))
        await model.settleSession()
    }

    var workout: String {
        get throws { try #require(model.draft?.clientRequestID) }
    }

    var posts: Int { transport.requests.filter { $0 == "POST /api/sessions" }.count }

    /// Checks off the warm-up, then `work` work sets, as the watch would.
    func complete(work: Int) async throws {
        let sets = try #require(model.draft?.exercises.first?.sets)
        for set in sets.prefix(1 + work) {
            let exercise = try #require(model.draft?.exercises.first?.id)
            await model.toggleSet(exerciseID: exercise, setID: set.id)
        }
    }

    func send(_ commands: [WatchCommand]) async throws {
        await link.receive(try #require(WatchWire.encode(commands)))
    }
}

/// Forwards to the link, which the rig builds after the model.
@MainActor
private final class Mirror: WatchMirror {
    var link: PhoneWatchLink?
    func sync(_ draft: WorkoutDraft?) { link?.sync(draft) }
    func end(_ ending: WatchEnding) { link?.end(ending) }
}

@MainActor
@Suite("Watch finish (#223)")
struct WatchFinishTests {
    @Test func theFinishCommandRoundTrips() throws {
        let command = WatchCommand(id: UUID(), action: .finish(workout: "app-a"), sentAt: start)
        let data = try #require(WatchWire.encode([command]))
        #expect(WatchWire.commands(from: data) == [command])
    }

    @Test func aSnapshotCountsWorkSetsWithoutWarmups() async throws {
        let rig = try await Rig(suite: "watch-finish-count")
        try await rig.complete(work: 0)
        guard case .workout(let warmedUp) = rig.channel.delivered.last else { Issue.record("no snapshot"); return }
        #expect(warmedUp.setsDone == 1)
        #expect(warmedUp.workSetsDone == 0)
        #expect(!warmedUp.canFinish)
        try await rig.complete(work: 1)
        guard case .workout(let worked) = rig.channel.delivered.last else { Issue.record("no snapshot"); return }
        #expect(worked.workSetsDone == 1)
        #expect(worked.canFinish)
    }

    @Test func aFinishFromTheWatchSavesMarksThePlanAndTellsTheWatch() async throws {
        let rig = try await Rig(suite: "watch-finish-saves")
        try await rig.complete(work: 1)
        let workout = try rig.workout
        try await rig.send([WatchCommand(id: UUID(), action: .finish(workout: workout), sentAt: start)])
        #expect(rig.model.draft == nil)
        #expect(rig.posts == 1)
        #expect(rig.transport.requests.contains("PATCH /api/plans/p1"))
        #expect(rig.model.unmarkedPlan == nil)
        #expect(rig.channel.delivered.last == .ended(WatchEnding(clientRequestID: workout, outcome: .saved, at: start)))
    }

    @Test func aFinishForAnotherWorkoutIsIgnored() async throws {
        let rig = try await Rig(suite: "watch-finish-other")
        try await rig.complete(work: 1)
        let command = WatchCommand(id: UUID(), action: .finish(workout: "app-other"), sentAt: start)
        try await rig.send([command])
        #expect(rig.model.draft != nil)
        #expect(rig.posts == 0)
        // Confirmed anyway, so the watch stops resending it.
        guard case .workout(let snapshot) = rig.channel.delivered.last else { Issue.record("no snapshot"); return }
        #expect(snapshot.applied?.contains(command.id) == true)
    }

    @Test func aFinishWithoutADraftIsIgnored() async throws {
        let rig = try await Rig(suite: "watch-finish-none")
        await rig.model.discard()
        try await rig.send([WatchCommand(id: UUID(), action: .finish(workout: "app-gone"), sentAt: start)])
        #expect(rig.posts == 0)
    }

    @Test func aFinishWithoutADoneWorkSetIsIgnored() async throws {
        let rig = try await Rig(suite: "watch-finish-warmup")
        try await rig.complete(work: 0)
        try await rig.send([WatchCommand(id: UUID(), action: .finish(workout: try rig.workout), sentAt: start)])
        #expect(rig.model.draft != nil)
        #expect(rig.posts == 0)
    }

    @Test func aReplayedFinishAppliesOnce() async throws {
        let rig = try await Rig(suite: "watch-finish-replay")
        try await rig.complete(work: 1)
        let finish = WatchCommand(id: UUID(), action: .finish(workout: try rig.workout), sentAt: start)
        // sendMessage and the queued transferUserInfo both arrive, the second while the first saves.
        async let first: Void = rig.send([finish])
        async let second: Void = rig.send([finish])
        _ = try await (first, second)
        try await rig.send([finish])
        #expect(rig.posts == 1)
        #expect(rig.transport.requests.filter { $0 == "PATCH /api/plans/p1" }.count == 1)
    }

    @Test func withoutALiveModelAFinishWaitsUnconfirmedForOne() async throws {
        let rig = try await Rig(suite: "watch-finish-cold")
        try await rig.complete(work: 1)
        let finish = WatchCommand(id: UUID(), action: .finish(workout: try rig.workout), sentAt: start)
        rig.live = nil
        try await rig.send([finish])
        #expect(rig.posts == 0)
        guard case .workout(let snapshot) = rig.channel.delivered.last else { Issue.record("no snapshot"); return }
        #expect(snapshot.applied?.contains(finish.id) != true)
        // The app launched and built its model; the watch's resend now finishes the workout.
        rig.live = rig.model
        try await rig.send([finish])
        #expect(rig.posts == 1)
        #expect(rig.model.draft == nil)
    }
}
