import Foundation
import Testing
@testable import Makarra

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let authToken = "ft_" + String(repeating: "w", count: 43)

private final class MemoryVault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { authToken }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private final class LinkChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    var delivered: [WatchContext] = []
    func deliver(_ data: Data) {
        if let context = WatchWire.decode(WatchContext.self, from: data) { delivered.append(context) }
    }
}

private struct SilentNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

@MainActor
private struct NoActivity: RestActivityController {
    func sync(_ draft: WorkoutDraft?) async {}
}

private struct OfflineTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

private final class Clock: @unchecked Sendable {
    var now = start.addingTimeInterval(100)
}

private func draft(id: String, timed: Bool = false, done: Bool = false, count: Int = 1, recorder: HealthRecorder = .off) -> WorkoutDraft {
    let today = CalendarDate(year: 2026, month: 12, day: 2)!
    let exerciseID = UUID()
    let sets = (0..<count).map { _ in
        timed
            ? WorkoutDraft.DraftSet(id: UUID(), reps: 1, weightKg: nil, restSeconds: 60, done: done, hold: 30)
            : WorkoutDraft.DraftSet(id: UUID(), reps: 8, weightKg: nil, restSeconds: 90, done: done)
    }
    var draft = WorkoutDraft(
        clientRequestID: id, planID: nil, title: "Core", performedOn: today,
        exercises: [WorkoutDraft.DraftExercise(id: exerciseID, exerciseID: "plank", name: "Plank", notes: nil, sets: sets)]
    )
    draft.startedAt = start
    draft.recorder = recorder
    return draft
}

private func target(_ draft: WorkoutDraft) -> SetTarget {
    let exercise = draft.exercises[0]
    return SetTarget(exercise: exercise.id, set: exercise.sets[0].id)
}

private func encode(_ command: WatchCommand) throws -> Data {
    try #require(WatchWire.encode([command]))
}

@MainActor
@Suite("Phone watch link: durability and ordering")
struct PhoneWatchDurabilityTests {
    @Test func aReplayedStopwatchStartAfterRelaunchDoesNotStopTheWorkout() async throws {
        let store = MemoryDraftStore()
        let initial = draft(id: "app-stopwatch", timed: true)
        store.stored = initial
        let clock = Clock()
        let startTarget = target(initial)
        let channelA = LinkChannel()
        let linkA = PhoneWatchLink(channel: channelA, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { clock.now })
        let startCommand = WatchCommand(id: UUID(), action: .complete(startTarget, reps: 1, weightKg: nil), sentAt: start)
        await linkA.receive(try encode(startCommand))
        #expect(store.stored?.stopwatch?.setID == startTarget.set)
        #expect(store.stored?.appliedWatchCommands?.contains(startCommand.id) == true)

        // Phone relaunched: new link, new empty in-memory ledger, same persisted draft.
        let channelB = LinkChannel()
        let linkB = PhoneWatchLink(channel: channelB, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { clock.now })
        await linkB.receive(try encode(startCommand))
        #expect(store.stored?.stopwatch?.setID == startTarget.set)
        #expect(store.stored?.doneSetCount == 0)

        let stopCommand = WatchCommand(id: UUID(), action: .complete(startTarget, reps: 1, weightKg: nil), sentAt: start.addingTimeInterval(45))
        await linkB.receive(try encode(stopCommand))
        let set = try #require(store.stored?.exercises.first?.sets.first)
        #expect(set.done && set.hold == 45)
        #expect(store.stored?.stopwatch == nil)
        #expect(store.stored?.rest.endsAt == start.addingTimeInterval(105))
    }

    @Test func anEndingSurvivesRelaunchUntilTheWatchAcknowledgesIt() async throws {
        let store = MemoryDraftStore()
        let ending = WatchEnding(clientRequestID: "app-ended", outcome: .saved, at: start)
        let channelA = LinkChannel()
        let linkA = PhoneWatchLink(channel: channelA, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        linkA.end(ending)
        #expect(channelA.delivered.last == .ended(ending))

        let channelB = LinkChannel()
        let linkB = PhoneWatchLink(channel: channelB, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        linkB.sync(nil)
        #expect(channelB.delivered.last == .ended(ending))
        let ack = WatchCommand(id: UUID(), action: .endingResult(workout: "app-ended", result: .saved), sentAt: start)
        await linkB.receive(try encode(ack))
        #expect(channelB.delivered.last == .idle)

        let channelC = LinkChannel()
        let linkC = PhoneWatchLink(channel: channelC, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        linkC.sync(nil)
        #expect(channelC.delivered.last == .idle)
    }

    @Test func aWatchSaveFailureTriggersThePhoneFallbackWithTheSameIdentifier() async throws {
        let store = MemoryDraftStore()
        let channel = LinkChannel()
        let record = WatchFallbackRecord(workout: "app-fallback", start: start, end: start.addingTimeInterval(3600))
        let called = Box<[WatchFallbackRecord]>([])
        let link = PhoneWatchLink(
            channel: channel, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start },
            fallback: { record in
                called.value.append(record)
                return true
            }
        )
        link.end(WatchEnding(clientRequestID: record.workout, outcome: .saved, at: record.end), fallback: record)
        await link.receive(try encode(WatchCommand(id: UUID(), action: .endingResult(workout: record.workout, result: .saveFailed), sentAt: start)))
        #expect(called.value == [record])
        #expect(channel.delivered.last == .idle)
    }

    @Test func aFailedWatchFinishSendsATerminalFailureWithANewerRevision() async throws {
        let store = MemoryDraftStore()
        store.stored = draft(id: "app-finish", done: true, recorder: .watch)
        let channel = LinkChannel()
        let holder = ModelHolder()
        let link = PhoneWatchLink(channel: channel, model: { holder.model }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: OfflineTransport(), tokens: tokens) }
        let health = HealthSync(app: login, store: EmptyHealth(), now: { start })
        let model = TrainingModel(
            app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
            health: health, session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
            warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: link, watchStarter: FakeWatchStarter()
        )
        holder.model = model
        let finish = WatchCommand(id: UUID(), action: .finish(workout: "app-finish"), sentAt: start)
        await link.receive(try encode(finish))
        guard case .workout(let snapshot) = channel.delivered.last else {
            Issue.record("expected a workout snapshot")
            return
        }
        #expect(snapshot.finishFailed == true)
        #expect(snapshot.finishing != true)
        #expect(snapshot.applied?.contains(finish.id) == true)
        #expect(snapshot.revision != nil)
        #expect(model.draft != nil)
        let revisions = channel.delivered.compactMap { context -> Int? in
            if case .workout(let snapshot) = context { return snapshot.revision } else { return nil }
        }
        #expect(revisions == revisions.sorted())
    }

    @Test func completionIsAcknowledgedOnlyTogetherWithTheCheckedSet() async throws {
        let store = MemoryDraftStore()
        store.stored = draft(id: "app-atomic", count: 1)
        let channel = LinkChannel()
        let holder = ModelHolder()
        let link = PhoneWatchLink(channel: channel, model: { holder.model }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: OfflineTransport(), tokens: tokens) }
        let model = TrainingModel(
            app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
            session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
            warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: link, watchStarter: FakeWatchStarter()
        )
        holder.model = model
        let setTarget = try #require(model.draft.map { target($0) })
        let id = UUID()
        await link.receive(try encode(WatchCommand(id: id, action: .complete(setTarget, reps: 9, weightKg: 60), sentAt: start)))
        let delivered = channel.delivered.compactMap { context -> WatchSnapshot? in
            if case .workout(let snapshot) = context { return snapshot } else { return nil }
        }
        for snapshot in delivered where snapshot.applied?.contains(id) == true {
            #expect(snapshot.setsDone == 1)
        }
        let set = try #require(model.draft?.exercises.first?.sets.first)
        #expect(set.done && set.reps == 9 && set.weightKg == 60)
    }

    @Test func aCompletionWithoutWeightKeepsTheWeightSeededByThePhone() async throws {
        let store = MemoryDraftStore()
        store.stored = draft(id: "app-seed", count: 2)
        let channel = LinkChannel()
        let holder = ModelHolder()
        let link = PhoneWatchLink(channel: channel, model: { holder.model }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: OfflineTransport(), tokens: tokens) }
        let model = TrainingModel(
            app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
            session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
            warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: link, watchStarter: FakeWatchStarter()
        )
        holder.model = model
        let draft = try #require(model.draft)
        let exercise = draft.exercises[0]
        let first = SetTarget(exercise: exercise.id, set: exercise.sets[0].id)
        let second = SetTarget(exercise: exercise.id, set: exercise.sets[1].id)
        await link.receive(try encode(WatchCommand(id: UUID(), action: .complete(first, reps: 8, weightKg: 60), sentAt: start)))
        await link.receive(try encode(WatchCommand(id: UUID(), action: .complete(second, reps: 8, weightKg: nil), sentAt: start)))
        let sets = try #require(model.draft?.exercises.first?.sets)
        #expect(sets.map(\.weightKg) == [60, 60])
    }

    @Test func restoredDraftValuesAreRepairedIntoTheSharedBounds() {
        var draft = draft(id: "app-bounds", count: 2)
        draft.exercises[0].sets[0].reps = 102
        draft.exercises[0].sets[0].weightKg = 900
        draft.exercises[0].sets[1].reps = 0
        let repaired = draft.repairWatchValues()
        #expect(repaired)
        #expect(draft.exercises[0].sets[0].reps == 100)
        #expect(draft.exercises[0].sets[0].weightKg == 500)
        #expect(draft.exercises[0].sets[1].reps == 1)
        #expect(WorkoutDraft.validWatchValues(reps: 100, weightKg: 500))
        #expect(!WorkoutDraft.validWatchValues(reps: 0, weightKg: 0))
        #expect(!WorkoutDraft.validWatchValues(reps: 101, weightKg: 0))
        #expect(!WorkoutDraft.validWatchValues(reps: 8, weightKg: 501))
    }
}

private final class ModelHolder {
    weak var model: TrainingModel?
}

private final class Box<Value>: @unchecked Sendable {
    var value: Value
    init(_ value: Value) { self.value = value }
}

private struct EmptyHealth: HealthStore {
    var isAvailable: Bool { true }
    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .allowed }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}
    func saveWeight(kg: Double, at date: Date) async throws {}
}
