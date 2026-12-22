import Foundation
import Testing
@testable import MakarraWatch

private let start = Date(timeIntervalSince1970: 1_796_000_000)

@MainActor
private final class FakeRecorder: WatchWorkoutRecorder {
    var onHeartRate: (@MainActor (Double) -> Void)?
    var onEnded: (@MainActor () -> Void)?
    var authorized = true
    var starts = 0
    var recovered: RecoveredWorkout?
    var bound: [String] = []
    var saved: [Date] = []
    var discards = 0
    private var running = false

    func start() async -> Bool {
        starts += 1
        running = authorized
        return authorized
    }

    func recover() async -> RecoveredWorkout? {
        running = recovered != nil
        return recovered
    }

    func bind(to clientRequestID: String) async { bound.append(clientRequestID) }

    func save(endingAt date: Date) async -> Bool {
        guard running else { return false }
        running = false
        saved.append(date)
        return true
    }

    func discard() async {
        guard running else { return }
        running = false
        discards += 1
    }

    /// HealthKit ended the session on its own.
    func fail() {
        running = false
        onEnded?()
    }
}

private final class Clock: @unchecked Sendable {
    var now = start
}

private func workout(_ id: String, recorder: HealthRecorder?, ended: WatchEnding? = nil) -> WatchContext {
    .workout(WatchSnapshot(title: "T", next: nil, restEndsAt: nil, setsDone: 0, setsTotal: 1, clientRequestID: id, recorder: recorder, ended: ended))
}

@MainActor
private final class Rig {
    let recorder = FakeRecorder()
    let clock = Clock()
    lazy var health = WatchHealth(recorder: recorder) { [clock] in clock.now }

    func send(_ context: WatchContext) async {
        health.apply(context)
        await health.settle()
    }

    func started(_ id: String = "app-a") async {
        health.startRequested()
        await send(workout(id, recorder: .watch))
    }
}

@MainActor
@Suite("Watch Health workout: save once, after the phone")
struct WatchHealthTests {
    @Test func bindsTheSessionToThePhonesDraft() async {
        let rig = Rig()
        await rig.started()
        #expect(rig.health.state == .bound("app-a"))
        #expect(rig.recorder.bound == ["app-a"])
    }

    @Test func savesOnlyAfterThePhoneSaysSaved() async {
        let rig = Rig()
        await rig.started()
        await rig.send(workout("app-a", recorder: .watch))
        #expect(rig.recorder.saved.isEmpty)
        let end = start.addingTimeInterval(3600)
        await rig.send(.ended(WatchEnding(clientRequestID: "app-a", outcome: .saved, at: end)))
        #expect(rig.recorder.saved == [end])
        #expect(rig.health.state == .none)
    }

    @Test func aRepeatedSavedEndingSavesOnce() async {
        let rig = Rig()
        await rig.started()
        let ending = WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)
        await rig.send(.ended(ending))
        await rig.send(.ended(ending))
        await rig.send(workout("app-b", recorder: .phone, ended: ending))
        #expect(rig.recorder.saved.count == 1)
    }

    @Test func verwerfenDiscards() async {
        let rig = Rig()
        await rig.started()
        await rig.send(.ended(WatchEnding(clientRequestID: "app-a", outcome: .discarded, at: start)))
        #expect(rig.recorder.discards == 1)
        #expect(rig.recorder.saved.isEmpty)
    }

    @Test func anEndingForAnotherDraftIsIgnored() async {
        let rig = Rig()
        await rig.started()
        await rig.send(workout("app-a", recorder: .watch, ended: WatchEnding(clientRequestID: "app-old", outcome: .saved, at: start)))
        #expect(rig.recorder.saved.isEmpty)
        #expect(rig.health.state == .bound("app-a"))
    }

    @Test func anEndingMissedOutOfReachArrivesWithTheNextWorkout() async {
        let rig = Rig()
        await rig.started()
        let ending = WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)
        await rig.send(workout("app-b", recorder: .phone, ended: ending))
        #expect(rig.recorder.saved == [start])
        #expect(rig.recorder.discards == 0)
    }

    @Test func aLateSessionAfterThePhoneFellBackIsDiscarded() async {
        let rig = Rig()
        rig.health.startRequested()
        await rig.send(workout("app-a", recorder: .phone))
        #expect(rig.recorder.discards == 1)
        #expect(rig.recorder.bound.isEmpty)
    }

    @Test func withoutHealthAccessNothingStarts() async {
        let rig = Rig()
        rig.recorder.authorized = false
        await rig.started()
        #expect(rig.health.state == .none)
        #expect(rig.recorder.bound.isEmpty)
    }

    @Test func anUnboundSessionWaitsForTheSnapshotThenGivesUp() async {
        let rig = Rig()
        rig.health.startRequested()
        await rig.send(.idle)
        #expect(rig.recorder.discards == 0)
        rig.clock.now = start.addingTimeInterval(WatchHealth.bindTimeout + 1)
        await rig.send(.idle)
        #expect(rig.recorder.discards == 1)
    }

    @Test func aRecoveredSessionKeepsItsDraft() async {
        let rig = Rig()
        rig.recorder.recovered = RecoveredWorkout(clientRequestID: "app-a")
        rig.health.recover()
        await rig.health.settle()
        #expect(rig.health.state == .bound("app-a"))
        await rig.send(.ended(WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)))
        #expect(rig.recorder.saved == [start])
    }

    @Test func heartRateShowsOnlyWhileRecording() async {
        let rig = Rig()
        rig.recorder.onHeartRate?(120)
        #expect(rig.health.heartRate == nil)
        await rig.started()
        rig.recorder.onHeartRate?(128.4)
        #expect(rig.health.heartRate == 128.4)
        await rig.send(.ended(WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)))
        #expect(rig.health.heartRate == nil)
    }

    @Test func aSessionTheSystemEndedStartsAgainForTheSameDraft() async {
        let rig = Rig()
        await rig.started()
        rig.recorder.fail()
        await rig.health.settle()
        #expect(rig.recorder.starts == 2)
        #expect(rig.recorder.bound == ["app-a", "app-a"])
        #expect(rig.health.state == .bound("app-a"))
        await rig.send(.ended(WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)))
        #expect(rig.recorder.saved == [start])
    }

    @Test func aFailedRestartLeavesNoSession() async {
        let rig = Rig()
        await rig.started()
        rig.recorder.authorized = false
        rig.recorder.fail()
        await rig.health.settle()
        #expect(rig.health.state == .none)
    }

    @Test func aBoundSessionIsDiscardedWhenThePhoneReportsIdle() async {
        let rig = Rig()
        await rig.started()
        await rig.send(.idle)
        #expect(rig.recorder.discards == 1)
        #expect(rig.recorder.saved.isEmpty)
        #expect(rig.health.state == .none)
    }

    @Test func aBoundSessionIsDiscardedWhenThePhoneRecords() async {
        let rig = Rig()
        await rig.started()
        await rig.send(workout("app-a", recorder: .phone))
        #expect(rig.recorder.discards == 1)
        #expect(rig.recorder.saved.isEmpty)
        #expect(rig.health.state == .none)
    }

    @Test func heartRateText() {
        #expect(HeartRateText.format(128.4) == "128 SPM")
        #expect(HeartRateText.format(127.5) == "128 SPM")
        #expect(HeartRateText.format(nil) == nil)
        #expect(HeartRateText.format(0) == nil)
        #expect(HeartRateText.format(.nan) == nil)
    }

    @Test func theWorkoutModelShowsTheHeartRate() async {
        let rig = Rig()
        let model = WatchWorkoutModel(channel: SilentChannel(), now: { start }, sleep: { _ in }, health: rig.health, outboxStore: MemoryWatchOutboxStore())
        #expect(model.heartRate == nil)
        rig.health.startRequested()
        model.apply(workout("app-a", recorder: .watch))
        await rig.health.settle()
        rig.recorder.onHeartRate?(97)
        #expect(model.heartRate == "97 SPM")
        #expect(rig.recorder.bound == ["app-a"])
    }
}

@MainActor
private final class SilentChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    func deliver(_ data: Data) {}
}
