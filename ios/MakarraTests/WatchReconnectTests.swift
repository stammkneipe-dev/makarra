import Foundation
import Testing
@testable import Makarra

private let reconnectStart = Date(timeIntervalSince1970: 1_796_000_000)
private let reconnectToken = "ft_" + String(repeating: "r", count: 43)
private let reconnectWorkoutJSON = #"""
{"id":"w1","client_request_id":"app-x","performed_on":"2026-12-02","type":"strength","notes":null,"exercises":[],
 "created_at":"2026-12-02T18:00:00.000Z","updated_at":"2026-12-02T18:00:00.000Z"}
"""#

@MainActor
private final class ReconnectSession: WorkoutSessionController {
    var starts = true
    var started: [Date] = []
    var finished: [Date] = []
    var syncIdentifiers: [String] = []
    var discards = 0
    var recovers = false

    func start(at date: Date) async -> Bool {
        started.append(date)
        return starts
    }

    func finish(at date: Date, syncIdentifier: String) async -> Bool {
        finished.append(date)
        syncIdentifiers.append(syncIdentifier)
        return true
    }

    func discard() async { discards += 1 }
    func recover() async -> Bool { recovers }
}

@MainActor
private final class ReconnectWatchStarter: WatchWorkoutStarter {
    var isAvailable: Bool
    var startResult: Bool
    var reconnectResult: Bool
    var starts = 0
    var reconnects = 0
    var acknowledged: [String] = []
    var onReconnect: (@MainActor (String) async -> Bool)?

    init(available: Bool = true, startResult: Bool = false, reconnectResult: Bool = true) {
        isAvailable = available
        self.startResult = startResult
        self.reconnectResult = reconnectResult
    }

    func start() async -> Bool {
        starts += 1
        return startResult
    }

    func start(workout: String) async -> Bool {
        starts += 1
        return startResult
    }

    func acknowledge(workout: String) { acknowledged.append(workout) }

    func reconnect(workout: String) async -> Bool {
        reconnects += 1
        if let onReconnect { return await onReconnect(workout) }
        return reconnectResult
    }
}

@MainActor
private final class ReconnectGate {
    private var continuations: [CheckedContinuation<Bool, Never>] = []

    func wait() async -> Bool {
        await withCheckedContinuation { continuations.append($0) }
    }

    func resume(_ value: Bool) {
        let waiting = continuations
        continuations = []
        for continuation in waiting { continuation.resume(returning: value) }
    }
}

@MainActor
private final class ReconnectMirror: WatchMirror {
    var synced: [WorkoutDraft?] = []
    var endings: [WatchEnding] = []
    func sync(_ draft: WorkoutDraft?) { synced.append(draft) }
    func end(_ ending: WatchEnding) { endings.append(ending) }
}

private final class ReconnectDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    init(_ draft: WorkoutDraft? = nil) { stored = draft }
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private final class ReconnectVault: TokenVault, @unchecked Sendable {
    var stored: String? = reconnectToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private final class ReconnectHealthStore: HealthStore, @unchecked Sendable {
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .allowed }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}
    func saveWeight(kg: Double, at date: Date) async throws {}
}

private final class ReconnectTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var savedPosts = 0
    private let offline: Bool

    init(offline: Bool = false) { self.offline = offline }

    var posts: Int { lock.withLock { savedPosts } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        if offline { throw URLError(.notConnectedToInternet) }
        if request.httpMethod == "POST" { lock.withLock { savedPosts += 1 } }
        let body = request.httpMethod == "POST" ? reconnectWorkoutJSON : #"{"plans":[]}"#
        guard let url = request.url, let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)
        else { throw URLError(.badURL) }
        return (Data(body.utf8), response)
    }
}

private struct ReconnectNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

private struct ReconnectActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private struct ReconnectFeedback: RestFeedback {
    func play(_ cues: RestCues) async {}
}

@MainActor
private final class ReconnectChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    var delivered: [WatchContext] = []

    func deliver(_ data: Data) {
        if let context = WatchWire.decode(WatchContext.self, from: data) { delivered.append(context) }
    }

    var snapshot: WatchSnapshot? {
        if case .workout(let snapshot) = delivered.last { snapshot } else { nil }
    }
}

private final class ReconnectClock: @unchecked Sendable {
    var now = reconnectStart
}

private func reconnectDraft(id: String = "app-reconnect", recorder: HealthRecorder = .phone) throws -> WorkoutDraft {
    var draft = WorkoutDraft(
        clientRequestID: id,
        planID: nil,
        title: "Test",
        performedOn: try #require(CalendarDate("2026-12-02")),
        exercises: [
            .init(id: UUID(), exerciseID: "bench", name: "Bankdrücken", notes: nil, sets: [
                .init(id: UUID(), reps: 8, weightKg: 60, restSeconds: 90, done: true),
                .init(id: UUID(), reps: 8, weightKg: 60, restSeconds: 90, done: false),
            ])
        ]
    )
    draft.startedAt = reconnectStart
    draft.recorder = recorder
    draft.rest.start(seconds: 120, now: reconnectStart)
    return draft
}

@MainActor
private final class ReconnectRig {
    let store: ReconnectDraftStore
    let session: ReconnectSession
    let mirror: ReconnectMirror
    let starter: ReconnectWatchStarter
    let transport: ReconnectTransport
    let clock: ReconnectClock
    let model: TrainingModel

    init(
        suite: String,
        draft: WorkoutDraft?,
        connected: Bool = true,
        starter: ReconnectWatchStarter,
        transport: ReconnectTransport = ReconnectTransport()
    ) async throws {
        let defaults = try #require(UserDefaults(suiteName: suite))
        defaults.removePersistentDomain(forName: suite)
        let app = LoginState(vault: ReconnectVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let healthStore = ReconnectHealthStore()
        let health = HealthSync(app: app, store: healthStore, defaults: defaults, now: { reconnectStart })
        if connected { _ = await health.connect(.workouts) }
        let draftStore = ReconnectDraftStore(draft)
        let workoutSession = ReconnectSession()
        workoutSession.recovers = draft != nil
        let watchMirror = ReconnectMirror()
        let reconnectClock = ReconnectClock()
        store = draftStore
        session = workoutSession
        mirror = watchMirror
        self.starter = starter
        self.transport = transport
        clock = reconnectClock
        model = TrainingModel(
            app: app, store: draftStore, notifier: ReconnectNotifier(), activity: ReconnectActivity(), now: { reconnectStart },
            defaultRest: { 90 }, health: health, session: workoutSession, feedback: ReconnectFeedback(),
            cues: { RestCues(gong: false, haptic: false) }, warmups: { false }, announce: { _ in },
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) },
            watch: watchMirror, watchStarter: starter, defaults: defaults
        )
    }
}

@MainActor
private func waitUntil(_ condition: () -> Bool) async {
    for _ in 0..<200 {
        if condition() { return }
        await Task.yield()
    }
}

private func commandData(_ action: WatchCommand.Action) throws -> Data {
    try #require(WatchWire.encode(WatchCommand(id: UUID(), action: action)))
}

@MainActor
struct WatchReconnectTests {
    @Test func warningRequiresPhoneRecorderHealthAndEligibleWatch() async throws {
        let watch = ReconnectWatchStarter(available: true)
        let rig = try await ReconnectRig(suite: "reconnect-eligible", draft: try reconnectDraft(), starter: watch)
        #expect(rig.model.watchReconnectState == .available)
        #expect(rig.model.draft?.recorder == .phone)

        let noWatch = try await ReconnectRig(suite: "reconnect-no-watch", draft: try reconnectDraft(), starter: ReconnectWatchStarter(available: false))
        #expect(noWatch.model.watchReconnectState == .none)

        let healthOff = try await ReconnectRig(suite: "reconnect-health-off", draft: try reconnectDraft(), connected: false, starter: watch)
        #expect(healthOff.model.watchReconnectState == .none)

        // The watch records (or is temporarily offline while recording): the phone records nothing,
        // so there is no phone-fallback warning even when the watch starter looks unavailable.
        let watchRecords = try await ReconnectRig(
            suite: "reconnect-watch-records",
            draft: try reconnectDraft(recorder: .watch),
            starter: ReconnectWatchStarter(available: false)
        )
        #expect(watchRecords.model.watchReconnectState == .none)

        // Health off means nobody records; never warn then either.
        let recorderOff = try await ReconnectRig(suite: "reconnect-off", draft: try reconnectDraft(recorder: .off), starter: watch)
        #expect(recorderOff.model.watchReconnectState == .none)
    }

    @Test func timeoutFallbackRetrySucceedsAndFailureIsHonestAndRetryable() async throws {
        let watch = ReconnectWatchStarter(available: true, startResult: false, reconnectResult: false)
        let rig = try await ReconnectRig(suite: "reconnect-timeout-retry", draft: nil, starter: watch)
        rig.model.startFree()
        await rig.model.settleSession()
        #expect(rig.model.draft?.recorder == .phone)
        #expect(rig.session.started == [reconnectStart])
        #expect(rig.model.watchReconnectState == .available)
        let before = try #require(rig.model.draft)

        rig.model.reconnectWatch()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 1)
        #expect(rig.model.watchReconnectState == .failed)
        #expect(rig.model.draft == before)
        #expect(rig.session.started == [reconnectStart])
        #expect(rig.session.finished.isEmpty)

        watch.reconnectResult = true
        rig.model.reconnectWatch()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 2)
        #expect(rig.model.watchReconnectState == .opened)
        #expect(rig.model.draft == before)
        #expect(rig.model.draft?.recorder == .phone)
        #expect(rig.session.started == [reconnectStart])
        #expect(rig.session.finished.isEmpty)
        #expect(rig.session.discards == 0)
        #expect(rig.mirror.synced.last??.recorder == .phone)
    }

    @Test func repeatedTapsDuringRetryStartOnlyOneAttemptAndAgreeOnState() async throws {
        let gate = ReconnectGate()
        let watch = ReconnectWatchStarter(available: true)
        watch.onReconnect = { _ in await gate.wait() }
        let rig = try await ReconnectRig(suite: "reconnect-taps", draft: try reconnectDraft(), starter: watch)
        let before = try #require(rig.model.draft)

        rig.model.reconnectWatch()
        rig.model.reconnectWatch()
        rig.model.reconnectWatch()
        #expect(rig.model.watchReconnectState == .retrying)
        await waitUntil { watch.reconnects == 1 }
        #expect(watch.reconnects == 1)
        #expect(rig.model.watchReconnectState == .retrying)

        gate.resume(true)
        await rig.model.settleWatchReconnect()
        #expect(rig.model.watchReconnectState == .opened)
        #expect(rig.model.draft == before)

        // A launch-only result does not prove controls connected, so manual retry stays available.
        watch.onReconnect = nil
        watch.reconnectResult = true
        rig.model.reconnectWatch()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 2)
        #expect(rig.model.watchReconnectState == .opened)
        #expect(rig.model.draft == before)
    }

    @Test func lateRecordingAckDoesNotResolveRetryOrSwitchThePhoneRecorder() async throws {
        let gate = ReconnectGate()
        let watch = ReconnectWatchStarter(available: true, startResult: false)
        watch.onReconnect = { _ in await gate.wait() }
        let channel = ReconnectChannel()
        let store = ReconnectDraftStore()
        let defaults = try #require(UserDefaults(suiteName: "reconnect-late-ack"))
        defaults.removePersistentDomain(forName: "reconnect-late-ack")
        let transport = ReconnectTransport()
        let app = LoginState(vault: ReconnectVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let health = HealthSync(app: app, store: ReconnectHealthStore(), defaults: defaults, now: { reconnectStart })
        _ = await health.connect(.workouts)
        let session = ReconnectSession()
        let box = ModelBox()
        let link = PhoneWatchLink(
            channel: channel, model: { box.model }, store: store, activity: ReconnectActivity(),
            notifier: ReconnectNotifier(), now: { reconnectStart },
            recorded: { workout in watch.acknowledge(workout: workout) }
        )
        let model = TrainingModel(
            app: app, store: store, notifier: ReconnectNotifier(), activity: ReconnectActivity(), now: { reconnectStart },
            defaultRest: { 90 }, health: health, session: session, feedback: ReconnectFeedback(),
            cues: { RestCues(gong: false, haptic: false) }, warmups: { false }, announce: { _ in }, sleep: { _ in },
            watch: link, watchStarter: watch, defaults: defaults
        )
        box.model = model
        model.startFree()
        await model.settleSession()
        let id = try #require(model.draft?.clientRequestID)
        #expect(model.draft?.recorder == .phone)
        #expect(model.watchReconnectState == .available)
        #expect(session.started.count == 1)

        model.reconnectWatch()
        await waitUntil { watch.reconnects == 1 }
        #expect(model.watchReconnectState == .retrying)

        await link.receive(try commandData(.recording(workout: id)))
        #expect(watch.acknowledged == [id])
        #expect(model.watchReconnectState == .retrying)
        #expect(model.draft?.recorder == .phone)
        #expect(session.started.count == 1)
        #expect(session.finished.isEmpty)
        #expect(channel.snapshot?.recorder == .phone)
        #expect(channel.snapshot?.clientRequestID == id)

        gate.resume(false)
        await model.settleWatchReconnect()
        #expect(model.watchReconnectState == .failed)
        #expect(model.draft?.recorder == .phone)
        #expect(session.started.count == 1)
    }

    @Test func finishDuringRetryDoesNotHangSavesOnceAndIgnoresLateRetryResult() async throws {
        let gate = ReconnectGate()
        let watch = ReconnectWatchStarter(available: true)
        watch.onReconnect = { _ in await gate.wait() }
        let transport = ReconnectTransport()
        let rig = try await ReconnectRig(suite: "reconnect-finish", draft: try reconnectDraft(), starter: watch, transport: transport)
        let before = try #require(rig.model.draft)

        rig.model.reconnectWatch()
        await waitUntil { watch.reconnects == 1 }
        #expect(rig.model.watchReconnectState == .retrying)

        await rig.model.finish()
        #expect(rig.model.draft == nil)
        #expect(rig.model.watchReconnectState == .none)
        #expect(rig.session.finished == [reconnectStart])
        #expect(rig.session.syncIdentifiers == [before.clientRequestID])
        #expect(transport.posts == 1)
        #expect(rig.mirror.synced.last == .some(nil))

        gate.resume(true)
        await Task.yield()
        await Task.yield()
        #expect(rig.model.draft == nil)
        #expect(rig.model.watchReconnectState == .none)
        #expect(rig.session.finished.count == 1)
        #expect(transport.posts == 1)
    }

    @Test func failedFinishDuringRetryRestoresTheOfferWithoutStaleMutation() async throws {
        let gate = ReconnectGate()
        let watch = ReconnectWatchStarter(available: true)
        watch.onReconnect = { _ in await gate.wait() }
        let rig = try await ReconnectRig(
            suite: "reconnect-finish-fail", draft: try reconnectDraft(), starter: watch, transport: ReconnectTransport(offline: true)
        )
        let before = try #require(rig.model.draft)

        rig.model.reconnectWatch()
        await waitUntil { watch.reconnects == 1 }
        await rig.model.finish()
        let afterFailure = try #require(rig.model.draft)
        #expect(afterFailure.recorder == .phone)
        #expect(afterFailure.startedAt == before.startedAt)
        #expect(afterFailure.exercises == before.exercises)
        #expect(rig.model.watchReconnectState == .available)
        #expect(rig.model.finishError != nil)
        #expect(rig.session.finished.count == 1)

        gate.resume(true)
        await Task.yield()
        await Task.yield()
        #expect(rig.model.draft == afterFailure)
        #expect(rig.model.watchReconnectState == .available)
        #expect(rig.session.finished.count == 1)
        #expect(rig.model.finishError != nil)
    }

    @Test func discardDuringRetryDoesNotHangAndIgnoresLateRetryResult() async throws {
        let gate = ReconnectGate()
        let watch = ReconnectWatchStarter(available: true)
        watch.onReconnect = { _ in await gate.wait() }
        let rig = try await ReconnectRig(suite: "reconnect-discard", draft: try reconnectDraft(), starter: watch)
        rig.model.reconnectWatch()
        await waitUntil { watch.reconnects == 1 }
        #expect(rig.model.watchReconnectState == .retrying)

        await rig.model.discard()
        #expect(rig.model.draft == nil)
        #expect(rig.model.watchReconnectState == .none)
        #expect(rig.session.discards == 1)
        #expect(rig.session.finished.isEmpty)

        gate.resume(true)
        await Task.yield()
        await Task.yield()
        #expect(rig.model.draft == nil)
        #expect(rig.model.watchReconnectState == .none)
        #expect(rig.session.finished.isEmpty)
        #expect(rig.mirror.endings.isEmpty)
    }

    @Test func automaticReconnectIsBoundedPerWorkout() async throws {
        let watch = ReconnectWatchStarter(available: true, reconnectResult: false)
        let rig = try await ReconnectRig(suite: "reconnect-auto", draft: try reconnectDraft(), starter: watch)
        #expect(rig.model.watchReconnectState == .available)

        rig.model.watchConnectionBecameAvailable()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 1)
        #expect(rig.model.watchReconnectState == .failed)

        rig.model.watchConnectionBecameAvailable()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 2)
        #expect(rig.model.watchReconnectState == .failed)

        rig.model.watchConnectionBecameAvailable()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 2)
        #expect(rig.model.watchReconnectState == .failed)

        // A manual retry still works after the automatic budget is spent; a successful launch
        // only reaches .opened and does not trigger further automatic retries.
        watch.reconnectResult = true
        rig.model.reconnectWatch()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 3)
        #expect(rig.model.watchReconnectState == .opened)
        rig.model.watchConnectionBecameAvailable()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 3)
    }

    @Test func automaticReconnectStopsAfterLaunchResultAndDoesNotLoop() async throws {
        let watch = ReconnectWatchStarter(available: true, reconnectResult: true)
        let rig = try await ReconnectRig(suite: "reconnect-auto-success", draft: try reconnectDraft(), starter: watch)
        rig.model.watchConnectionBecameAvailable()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 1)
        #expect(rig.model.watchReconnectState == .opened)
        rig.model.watchConnectionBecameAvailable()
        await rig.model.settleWatchReconnect()
        #expect(watch.reconnects == 1)
        #expect(rig.model.watchReconnectState == .opened)
    }
}

@MainActor
private final class ModelBox {
    weak var model: TrainingModel?
}
