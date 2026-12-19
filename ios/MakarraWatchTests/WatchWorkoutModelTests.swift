import Foundation
import Testing
@testable import MakarraWatch

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let bench = SetTarget(exercise: UUID(), set: UUID())
private let row = SetTarget(exercise: UUID(), set: UUID())

@MainActor
private final class FakeChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    /// Every payload as it went out: the whole outbox each time.
    var batches: [[WatchCommand]] = []
    /// While false the phone is out of reach: payloads go nowhere.
    var reachable = true
    var delivered: [[WatchCommand]] = []
    func deliver(_ data: Data) {
        guard let batch = WatchWire.decode([WatchCommand].self, from: data) else { return }
        batches.append(batch)
        if reachable { delivered.append(batch) }
    }

    /// Each command once, in the order it was first sent.
    var sent: [WatchCommand.Action] {
        var seen: Set<UUID> = []
        return batches.joined().filter { seen.insert($0.id).inserted }.map(\.action)
    }
}

private func snapshot(next: SetTarget?, reps: Int = 8, weight: Double? = 60, rest: Date? = nil, done: Int = 0) -> WatchContext {
    .workout(WatchSnapshot(
        title: "Oberkörper",
        next: next.map { .init(target: $0, heading: "A1 Bankdrücken", label: "Satz 1", reps: reps, weightKg: weight, warmup: false, cardio: false) },
        restEndsAt: rest, setsDone: done, setsTotal: 2
    ))
}

private func set(_ target: SetTarget, _ heading: String, reps: Int = 8, weight: Double? = 60) -> WatchSnapshot.NextSet {
    .init(target: target, heading: heading, label: "Satz 1", reps: reps, weightKg: weight, warmup: false, cardio: false)
}

private let curl = SetTarget(exercise: UUID(), set: UUID())

/// What a phone with steps sends: bench rests 90 s, row rests 60 s, curl ends the workout.
private func phone(at index: Int, applied: [UUID] = [], rest: Date? = nil) -> WatchContext {
    let steps: [WatchSnapshot.Step] = [
        .init(set: set(bench, "Bankdrücken"), after: .rest(seconds: 90)),
        .init(set: set(row, "Rudern"), after: .rest(seconds: 60)),
        .init(set: set(curl, "Curls"), after: .rest(seconds: 0)),
    ]
    let open = Array(steps.dropFirst(index))
    return .workout(WatchSnapshot(
        title: "Oberkörper", next: open.first?.set, restEndsAt: rest, setsDone: index, setsTotal: 3,
        clientRequestID: "app-a", recorder: .watch, steps: open, applied: applied
    ))
}

private final class Clock: @unchecked Sendable {
    var now = start
}

@MainActor
private final class Rig {
    let channel = FakeChannel()
    let clock = Clock()
    var haptics = 0
    lazy var model = WatchWorkoutModel(channel: channel, now: { [clock] in clock.now }, sleep: { _ in }, haptic: { [unowned self] in haptics += 1 }, outboxStore: MemoryWatchOutboxStore())

    var heading: String? {
        if case .set(_, let set) = model.screen { set.heading } else { nil }
    }

    /// Lets the rest run out, as the TimelineView does.
    func wait(_ seconds: TimeInterval) {
        clock.now = clock.now.addingTimeInterval(seconds)
    }
}

@MainActor
@Suite("Watch workout model")
struct WatchWorkoutModelTests {
    @Test func noWorkoutAsksToStartOnThePhone() {
        #expect(Rig().model.screen == .startOnPhone)
    }

    @Test func goesFromSetToRestToDone() async throws {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench))
        guard case .set(_, let set) = rig.model.screen else { Issue.record("no set"); return }
        #expect(set.heading == "A1 Bankdrücken")
        #expect(rig.model.reps == 8 && rig.model.weightKg == 60)

        rig.model.complete()
        #expect(rig.channel.sent == [.complete(bench, reps: 8, weightKg: 60)])

        let end = start.addingTimeInterval(90)
        rig.model.apply(snapshot(next: row, rest: end, done: 1))
        #expect(rig.model.screen == .rest(try #require(rig.model.context.snapshot), endsAt: end))
        #expect(rig.model.screen(at: end.addingTimeInterval(1)) != rig.model.screen)
        await rig.model.settleAlarm()
        #expect(rig.haptics == 1)

        rig.model.skipRest()
        #expect(rig.channel.sent.last == .skipRest)

        rig.model.apply(snapshot(next: nil, done: 2))
        #expect(rig.model.screen == .done(try #require(rig.model.context.snapshot)))
        rig.model.apply(.idle)
        #expect(rig.model.screen == .startOnPhone)
    }

    @Test func crownEditsAreSentAndCompleteCarriesThem() async {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench))
        rig.model.setReps(10)
        rig.model.setWeight(62.25)
        await rig.model.settleEdit()
        #expect(rig.channel.sent == [.edit(bench, reps: 10, weightKg: 62.25)])
        rig.model.complete()
        #expect(rig.channel.sent.last == .complete(bench, reps: 10, weightKg: 62.25))
    }

    /// Issue #312: 61.25 kg shows and sends as 61.25, never as the rounded 61.3.
    @Test func aHundredthWeightIsShownAndSentAsIs() async {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench, weight: 61.25))
        #expect(WatchWeight.text(rig.model.weightKg, locale: Locale(identifier: "de_DE")) == "61,25 kg")
        rig.model.complete()
        #expect(rig.channel.sent == [.complete(bench, reps: 8, weightKg: 61.25)])
    }

    /// One VoiceOver adjust step from 61.25 kg is 62.25 kg, and the shown text follows it.
    @Test func aVoiceOverStepKeepsTheFraction() {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench, weight: 61.25))
        rig.model.stepWeight(by: 1)
        #expect(rig.model.weightKg == 62.25)
        #expect(WatchWeight.text(rig.model.weightKg, locale: Locale(identifier: "de_DE")) == "62,25 kg")
        rig.model.stepWeight(by: -1)
        #expect(rig.model.weightKg == 61.25)
    }

    @Test func aNewSetTakesThePhonesValues() {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench))
        rig.model.setReps(12)
        rig.model.apply(snapshot(next: row, reps: 5))
        #expect(rig.model.reps == 5)
    }

    @Test func noHapticForARestThatAlreadyEnded() async {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench, rest: start.addingTimeInterval(-5)))
        await rig.model.settleAlarm()
        #expect(rig.haptics == 0)
    }

    @Test func completeDuringRestDoesNothing() {
        let rig = Rig()
        rig.model.apply(snapshot(next: bench, rest: start.addingTimeInterval(60)))
        rig.model.complete()
        #expect(rig.channel.sent.isEmpty)
    }

    @Test func staysUsableWhileThePhoneIsOutOfReach() async {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        guard case .rest(_, let end) = rig.model.screen else { Issue.record("no rest"); return }
        #expect(end == start.addingTimeInterval(90))
        await rig.model.settleAlarm()
        #expect(rig.haptics == 1)
        rig.wait(91)
        #expect(rig.heading == "Rudern")
        rig.model.setReps(10)
        rig.model.complete()
        rig.wait(61)
        #expect(rig.heading == "Curls")
        #expect(rig.model.disconnected(at: rig.clock.now))
        rig.model.complete()
        guard case .done(let snapshot) = rig.model.screen else { Issue.record("not done"); return }
        #expect(snapshot.setsDone == 3)
        #expect(rig.model.outbox.count == 3)
    }

    @Test func replaysEveryTapOnceInOrderWhenThePhoneIsBack() async throws {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        rig.wait(91)
        rig.model.complete()
        rig.wait(61)
        #expect(rig.channel.delivered.isEmpty)

        rig.channel.reachable = true
        rig.model.flush()
        let batch = try #require(rig.channel.delivered.last)
        #expect(batch.map(\.action) == [.complete(bench, reps: 8, weightKg: 60), .complete(row, reps: 8, weightKg: 60)])
        #expect(Set(batch.map(\.id)).count == 2)

        // The phone confirms both; nothing is left to send.
        rig.model.apply(phone(at: 2, applied: batch.map(\.id)))
        #expect(rig.model.outbox.isEmpty)
        #expect(!rig.model.disconnected(at: rig.clock.now))
        #expect(rig.heading == "Curls")
        let count = rig.channel.delivered.count
        rig.model.flush()
        #expect(rig.channel.delivered.count == count)
    }

    @Test func anOldSnapshotDoesNotUndoUnconfirmedTaps() {
        let rig = Rig()
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        rig.wait(91)
        // The phone's answer to something older, before it saw the complete.
        rig.model.apply(phone(at: 0))
        #expect(rig.heading == "Rudern")
        #expect(rig.model.outbox.count == 1)
    }

    @Test func aNewerSnapshotAfterReconnectLeavesTheStuckExercise() {
        let rig = Rig()
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        let tap = rig.model.outbox.map(\.id)
        rig.wait(91)
        // Meanwhile Henry ticked Rudern off on the phone, too.
        rig.model.apply(phone(at: 2, applied: tap))
        #expect(rig.heading == "Curls")
        #expect(rig.model.outbox.isEmpty)
    }

    @Test func erledigtDuringAnUnansweredTapStillCounts() {
        let rig = Rig()
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        rig.model.skipRest()
        #expect(rig.heading == "Rudern")
        rig.model.complete()
        #expect(rig.channel.sent == [.complete(bench, reps: 8, weightKg: 60), .skipRest, .complete(row, reps: 8, weightKg: 60)])
        #expect(rig.channel.batches.last?.count == 3)
    }

    @Test func aReconnectResendsTheOutbox() {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        rig.channel.reachable = true
        rig.channel.onConnect?()
        #expect(rig.channel.delivered.last?.map(\.action) == [.complete(bench, reps: 8, weightKg: 60)])
    }

    @Test func aNewerEditOfTheSameSetReplacesTheOlderOne() async {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(phone(at: 0))
        rig.model.setReps(9)
        await rig.model.settleEdit()
        rig.model.setReps(11)
        await rig.model.settleEdit()
        #expect(rig.model.outbox.map(\.action) == [.edit(bench, reps: 11, weightKg: 60)])
    }

    @Test func theWorkoutEndingClearsTheOutbox() {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(phone(at: 0))
        rig.model.complete()
        rig.model.apply(.ended(WatchEnding(clientRequestID: "app-a", outcome: .discarded, at: start)))
        #expect(rig.model.outbox.isEmpty)
        #expect(rig.model.screen == .startOnPhone)
    }

    @Test func decodesWhatThePhoneSends() throws {
        let rig = Rig()
        rig.model.receive(try #require(WatchWire.encode(snapshot(next: bench))))
        #expect(rig.model.context == snapshot(next: bench))
        rig.model.receive(Data("nope".utf8))
        #expect(rig.model.context == snapshot(next: bench))
    }
}

/// What a phone with #223 sends: like `phone(at:)`, plus the done work sets.
private func finishable(at index: Int, workSets: Int, applied: [UUID] = [], finishing: Bool? = nil) -> WatchContext {
    guard case .workout(var snapshot) = phone(at: index, applied: applied) else { return .idle }
    snapshot.workSetsDone = workSets
    snapshot.finishing = finishing
    return .workout(snapshot)
}

@MainActor
@Suite("Watch finish (#223)")
struct WatchFinishTests {
    @Test func finishIsOffWithoutADoneWorkSet() {
        let rig = Rig()
        rig.model.apply(finishable(at: 1, workSets: 0))
        #expect(!rig.model.canFinish)
        rig.model.finish()
        #expect(rig.channel.batches.isEmpty)
    }

    @Test func finishIsOffForAPhoneWithoutWatchFinish() {
        let rig = Rig()
        rig.model.apply(phone(at: 2))
        #expect(!rig.model.canFinish)
    }

    @Test func aWorkSetPlayedForwardOfflineTurnsFinishOn() {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(finishable(at: 0, workSets: 0))
        #expect(!rig.model.canFinish)
        rig.model.complete()
        #expect(rig.model.canFinish)
    }

    @Test func finishSendsTheWorkoutAndShowsTheSaveUntilSaved() {
        let rig = Rig()
        rig.channel.reachable = false
        rig.model.apply(finishable(at: 3, workSets: 3))
        #expect(rig.model.canFinish)
        rig.model.finish()
        #expect(rig.channel.sent == [.finish(workout: "app-a")])
        guard case .saving = rig.model.screen else { Issue.record("not saving"); return }
        #expect(!rig.model.canFinish)
        // The phone took it and is still saving.
        guard let id = rig.model.outbox.first?.id else { Issue.record("no finish queued"); return }
        rig.model.apply(finishable(at: 3, workSets: 3, applied: [id], finishing: true))
        guard case .saving = rig.model.screen else { Issue.record("not saving"); return }
        rig.model.apply(.ended(WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)))
        #expect(rig.model.screen == .startOnPhone)
    }

    @Test func aFinishThePhoneConfirmedButDidNotSaveReturnsToTheWorkout() throws {
        let rig = Rig()
        rig.model.apply(finishable(at: 3, workSets: 3))
        rig.model.finish()
        let id = try #require(rig.model.outbox.first?.id)
        rig.model.apply(finishable(at: 3, workSets: 3, applied: [id]))
        #expect(rig.model.screen == .done(try #require(rig.model.context.snapshot)))
        #expect(rig.model.canFinish)
    }
}

private extension WatchContext {
    var snapshot: WatchSnapshot? {
        if case .workout(let snapshot) = self { snapshot } else { nil }
    }
}

@MainActor
@Suite("Watch stopwatch")
struct WatchStopwatchTests {
    private func running(_ startedAt: Date) -> WatchContext {
        .workout(WatchSnapshot(
            title: "Core", next: nil, restEndsAt: nil, setsDone: 0, setsTotal: 3,
            stopwatch: WatchStopwatch(target: bench, heading: "Unterarmstütz", startedAt: startedAt, targetS: 30)
        ))
    }

    @Test func showsTheStopwatchBuzzesAtTheTargetAndStoppCompletes() async throws {
        let rig = Rig()
        rig.model.apply(running(start))
        guard case .stopwatch(_, let shown) = rig.model.screen else { Issue.record("no stopwatch"); return }
        #expect(shown.heading == "Unterarmstütz")
        await rig.model.settleAlarm()
        #expect(rig.haptics == 1)
        rig.model.complete()
        #expect(rig.channel.sent == [.complete(bench, reps: 1, weightKg: nil)])
    }

    /// Offline (#95): Start and Stopp play forward on the watch at once and go out as one batch
    /// with their tap times, so the phone counts the hold the watch measured.
    @Test func offlineStartAndStoppPlayForwardAndQueueTheirTapTimes() async throws {
        let rig = Rig()
        rig.channel.reachable = false
        let hold = WatchSnapshot.NextSet(
            target: bench, heading: "Unterarmstütz", label: "Satz 1", reps: 1, weightKg: nil, warmup: false, cardio: false,
            timed: true, targetS: 30
        )
        rig.model.apply(.workout(WatchSnapshot(
            title: "Core", next: hold, restEndsAt: nil, setsDone: 0, setsTotal: 1,
            steps: [.init(set: hold, after: .rest(seconds: 60))], applied: []
        )))
        rig.model.complete()
        guard case .stopwatch(_, let running) = rig.model.screen else { Issue.record("no stopwatch"); return }
        #expect(running.startedAt == start)
        rig.wait(45)
        rig.model.complete()
        #expect(rig.model.screen == .rest(try #require(rig.model.context.snapshot), endsAt: start.addingTimeInterval(105)))
        #expect(rig.model.outbox.map(\.sentAt) == [start, start.addingTimeInterval(45)])
        #expect(rig.channel.delivered.isEmpty)
        rig.wait(20)
        #expect(rig.model.disconnected(at: rig.clock.now))
        rig.channel.reachable = true
        rig.model.flush()
        #expect(rig.channel.delivered.last?.map(\.sentAt) == [start, start.addingTimeInterval(45)])
    }

    @Test func formatsTheTarget() {
        #expect(WatchStopwatch.clock(30) == "0:30")
        #expect(WatchStopwatch.clock(95) == "1:35")
    }
}
