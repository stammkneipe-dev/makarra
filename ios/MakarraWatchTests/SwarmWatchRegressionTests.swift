import Foundation
import Testing
@testable import MakarraWatch

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let bench = SetTarget(exercise: UUID(), set: UUID())
private let row = SetTarget(exercise: UUID(), set: UUID())
private let curl = SetTarget(exercise: UUID(), set: UUID())

@MainActor
private final class FakeChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    var batches: [[WatchCommand]] = []
    var delivered: [[WatchCommand]] = []
    var reachable = true

    func deliver(_ data: Data) {
        guard let batch = WatchWire.decode([WatchCommand].self, from: data) else { return }
        batches.append(batch)
        if reachable { delivered.append(batch) }
    }

    var sent: [WatchCommand.Action] {
        var seen: Set<UUID> = []
        return batches.joined().filter { seen.insert($0.id).inserted }.map(\.action)
    }
}

private final class Clock: @unchecked Sendable {
    var now = start
}

private func set(_ target: SetTarget, _ heading: String, weight: Double? = 60, timed: Bool = false) -> WatchSnapshot.NextSet {
    .init(target: target, heading: heading, label: "Satz 1", reps: 8, weightKg: weight, warmup: false, cardio: false, timed: timed, targetS: timed ? 30 : nil)
}

private func snapshot(
    _ sets: [(SetTarget, String, Double?)],
    setsDone: Int = 0,
    setsTotal: Int? = nil,
    applied: [UUID] = [],
    revision: Int? = nil,
    finishing: Bool? = nil,
    finishFailed: Bool? = nil,
    workSetsDone: Int = 0
) -> WatchContext {
    let steps = sets.map { WatchSnapshot.Step(set: set($0.0, $0.1, weight: $0.2), after: .rest(seconds: 90)) }
    return .workout(WatchSnapshot(
        title: "Oberkörper",
        next: steps.first?.set,
        restEndsAt: nil,
        setsDone: setsDone,
        setsTotal: setsTotal ?? sets.count,
        clientRequestID: "app-a",
        recorder: .watch,
        steps: steps,
        applied: applied,
        workSetsDone: workSetsDone,
        finishing: finishing,
        revision: revision,
        finishFailed: finishFailed
    ))
}

private func finishable(revision: Int, applied: [UUID] = [], finishing: Bool? = nil, finishFailed: Bool? = nil) -> WatchContext {
    snapshot([], setsDone: 3, setsTotal: 3, applied: applied, revision: revision, finishing: finishing, finishFailed: finishFailed, workSetsDone: 3)
}

@MainActor
@Suite("Watch outbox, projection and revisions")
struct WatchDurabilityTests {
    @Test func theOutboxSurvivesRelaunchAndStillFlushes() async throws {
        let store = MemoryWatchOutboxStore()
        let channelA = FakeChannel()
        channelA.reachable = false
        let modelA = WatchWorkoutModel(channel: channelA, now: { start }, sleep: { _ in }, outboxStore: store)
        modelA.apply(snapshot([(bench, "Bankdrücken", 60), (row, "Rudern", 60)]))
        modelA.complete()
        #expect(modelA.outbox.count == 1)
        let id = try #require(modelA.outbox.first?.id)

        let channelB = FakeChannel()
        let modelB = WatchWorkoutModel(channel: channelB, now: { start }, sleep: { _ in }, outboxStore: store)
        modelB.apply(snapshot([(bench, "Bankdrücken", 60), (row, "Rudern", 60)]))
        #expect(modelB.outbox.map(\.id) == [id])
        modelB.flush()
        #expect(channelB.delivered.last?.map(\.id) == [id])
        // Confirmed by the phone, the restored outbox is gone for the next relaunch.
        modelB.apply(snapshot([(bench, "Bankdrücken", 60), (row, "Rudern", 60)], applied: [id]))
        #expect(modelB.outbox.isEmpty)
        #expect(store.load() == nil)
    }

    @Test func anOlderRevisionDoesNotRewriteTheConfirmedState() {
        let model = WatchWorkoutModel(channel: FakeChannel(), now: { start }, sleep: { _ in }, outboxStore: MemoryWatchOutboxStore())
        model.apply(snapshot([(row, "Rudern", 60)], setsDone: 1, revision: 5))
        model.apply(snapshot([(bench, "Bankdrücken", 60)], setsDone: 0, revision: 4))
        guard case .workout(let current) = model.context, case .set(_, let shown) = model.screen else {
            Issue.record("expected the newer workout")
            return
        }
        #expect(current.setsDone == 1)
        #expect(shown.target == row)
    }

    @Test func aProjectedSetExhaustionShowsReconnectNeededWithRemainingCount() {
        let clock = Clock()
        let model = WatchWorkoutModel(channel: FakeChannel(), now: { clock.now }, sleep: { _ in }, outboxStore: MemoryWatchOutboxStore())
        model.apply(snapshot([(bench, "Bankdrücken", 60), (row, "Rudern", 60)], setsTotal: 5))
        model.complete()
        clock.now = start.addingTimeInterval(91)
        model.complete()
        clock.now = start.addingTimeInterval(200)
        guard case .waiting(_, let remaining) = model.screen else {
            Issue.record("expected waiting, got \(model.screen)")
            return
        }
        #expect(remaining == 3)
    }

    @Test func aTerminalFinishFailureLeavesSavingAndAllowsRetry() {
        let channel = FakeChannel()
        let model = WatchWorkoutModel(channel: channel, now: { start }, sleep: { _ in }, outboxStore: MemoryWatchOutboxStore())
        model.apply(finishable(revision: 1))
        model.finish()
        let finishID = model.outbox.first?.id
        #expect(model.saving)
        model.apply(finishable(revision: 2, applied: finishID.map { [$0] } ?? [], finishFailed: true))
        #expect(model.finishFailed)
        #expect(!model.saving)
        #expect(model.canFinish)
        model.finish()
        #expect(model.outbox.contains { if case .finish = $0.action { true } else { false } })
        #expect(channel.sent.filter { if case .finish = $0 { true } else { false } }.count == 2)
    }

    @Test func aFinishOlderThanTheRecoveryTimeoutStopsHoldingTheScreen() {
        let clock = Clock()
        let model = WatchWorkoutModel(channel: FakeChannel(), now: { clock.now }, sleep: { _ in }, outboxStore: MemoryWatchOutboxStore())
        model.apply(finishable(revision: 1))
        model.finish()
        #expect(model.saving)
        clock.now = start.addingTimeInterval(WatchWorkoutModel.finishTimeout + 1)
        #expect(!model.saving)
        guard case .done = model.screen else {
            Issue.record("expected done after finish timeout, got \(model.screen)")
            return
        }
    }

    @Test func theWatchProjectionSeedsTheNextSetFromTheCompletedWeight() async throws {
        let channel = FakeChannel()
        channel.reachable = false
        let model = WatchWorkoutModel(channel: channel, now: { start }, sleep: { _ in }, outboxStore: MemoryWatchOutboxStore())
        model.apply(snapshot([(bench, "Bankdrücken", nil), (row, "Rudern", nil)]))
        model.setWeight(60)
        await model.settleEdit()
        model.complete()
        guard case .rest(_, let end) = model.screen else {
            Issue.record("expected rest")
            return
        }
        #expect(end == start.addingTimeInterval(90))
        // The phone will seed Rudern's weight from Bankdrücken's completed set (#14).
        model.apply(phoneNext: row, weight: 60)
        model.complete()
        let completes = channel.sent.compactMap { action -> (SetTarget, Double?)? in
            if case .complete(let target, _, let weight) = action { return (target, weight) } else { return nil }
        }
        #expect(completes.count == 2)
        #expect(completes[0].1 == 60)
        #expect(completes[1].0 == row)
        #expect(completes[1].1 == 60)
    }

    @Test func watchValuesAreClampedToTheWorkerBounds() {
        let model = WatchWorkoutModel(channel: FakeChannel(), now: { start }, sleep: { _ in }, outboxStore: MemoryWatchOutboxStore())
        model.apply(snapshot([(bench, "Bankdrücken", 60)]))
        model.setReps(999)
        model.setWeight(1000)
        #expect(model.reps == 100)
        #expect(model.weightKg == 500)
        model.apply(snapshot([(row, "Rudern", 900)]))
        #expect(model.reps == 8)
        #expect(model.weightKg == 500)
    }
}

private extension WatchWorkoutModel {
    /// Mirrors the next snapshot the phone would send after a completion.
    func apply(phoneNext target: SetTarget, weight: Double?) {
        let next = snapshot([(target, "Rudern", weight)], setsDone: 1, setsTotal: 2, revision: 2)
        apply(next)
    }
}

@MainActor
private final class FakeRecorder: WatchWorkoutRecorder {
    var onHeartRate: (@MainActor (Double) -> Void)?
    var onEnded: (@MainActor () -> Void)?
    var authorized = true
    var saveSucceeds = true
    var bound: [String] = []
    var saved: [Date] = []
    var discards = 0
    private var running = false

    func start() async -> Bool {
        running = authorized
        return authorized
    }
    func recover() async -> RecoveredWorkout? { nil }
    func bind(to clientRequestID: String) async { bound.append(clientRequestID) }
    func save(endingAt date: Date) async -> Bool {
        guard running else { return false }
        running = false
        guard saveSucceeds else { return false }
        saved.append(date)
        return true
    }
    func discard() async {
        guard running else { return }
        running = false
        discards += 1
    }
}

private final class SleepGate: @unchecked Sendable {
    private let lock = NSLock()
    private var started = false
    private var startWaiter: CheckedContinuation<Void, Never>?
    private var sleepContinuation: CheckedContinuation<Void, Error>?

    func sleep(_ duration: Duration) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            let waiter: CheckedContinuation<Void, Never>? = lock.withLock {
                started = true
                sleepContinuation = continuation
                let waiter = startWaiter
                startWaiter = nil
                return waiter
            }
            waiter?.resume()
        }
    }

    func waitStarted() async {
        if lock.withLock({ started }) { return }
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            if lock.withLock({ started }) {
                continuation.resume()
            } else {
                startWaiter = continuation
            }
        }
    }

    func fire() {
        let continuation = lock.withLock { () -> CheckedContinuation<Void, Error>? in
            let current = sleepContinuation
            sleepContinuation = nil
            return current
        }
        continuation?.resume()
    }
}

@MainActor
@Suite("Watch Health deadline and acknowledgements")
struct WatchHealthOutcomeTests {
    @Test func anUnboundSessionTimesOutWithoutAnotherContext() async {
        let recorder = FakeRecorder()
        let clock = Clock()
        let gate = SleepGate()
        let health = WatchHealth(recorder: recorder, now: { clock.now }, sleep: { duration in try await gate.sleep(duration) })
        health.startRequested()
        await gate.waitStarted()
        clock.now = start.addingTimeInterval(WatchHealth.bindTimeout + 1)
        gate.fire()
        for _ in 0..<100 where health.state != .none { await Task.yield() }
        await health.settle()
        #expect(health.state == .none)
        #expect(recorder.discards == 1)
    }

    @Test func theBoundDraftIsAcknowledgedAndTheSaveResultReported() async {
        let recorder = FakeRecorder()
        let clock = Clock()
        let health = WatchHealth(recorder: recorder, now: { clock.now })
        var started: [String] = []
        var results: [(String, WatchEndingResult)] = []
        health.onRecordingStarted = { started.append($0) }
        health.onEndingResult = { results.append(($0, $1)) }
        health.startRequested()
        await health.settle()
        health.apply(.workout(WatchSnapshot(title: "T", next: nil, restEndsAt: nil, setsDone: 0, setsTotal: 1, clientRequestID: "app-a", recorder: .watch)))
        await health.settle()
        #expect(started == ["app-a"])
        #expect(health.state == .bound("app-a"))

        let ending = WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)
        health.apply(.ended(ending))
        await health.settle()
        #expect(recorder.saved == [start])
        #expect(results.count == 1)
        #expect(results.first?.0 == "app-a" && results.first?.1 == .saved)
        // A repeated ending only repeats the ack; it never saves twice.
        health.apply(.ended(ending))
        await health.settle()
        #expect(recorder.saved.count == 1)
        #expect(results.count == 2)
    }

    @Test func aFailedWatchSaveIsReportedSoThePhoneCanFallBack() async {
        let recorder = FakeRecorder()
        recorder.saveSucceeds = false
        let health = WatchHealth(recorder: recorder, now: { start })
        var results: [(String, WatchEndingResult)] = []
        health.onEndingResult = { results.append(($0, $1)) }
        health.startRequested()
        await health.settle()
        health.apply(.workout(WatchSnapshot(title: "T", next: nil, restEndsAt: nil, setsDone: 0, setsTotal: 1, clientRequestID: "app-a", recorder: .watch)))
        await health.settle()
        health.apply(.ended(WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)))
        await health.settle()
        #expect(results.count == 1)
        #expect(results.first?.1 == .saveFailed)
        #expect(recorder.saved.isEmpty)
    }
}
