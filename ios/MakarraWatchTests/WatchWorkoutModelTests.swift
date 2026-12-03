import Foundation
import Testing
@testable import MakarraWatch

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let bench = SetTarget(exercise: UUID(), set: UUID())
private let row = SetTarget(exercise: UUID(), set: UUID())

@MainActor
private final class FakeChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onActivate: (@MainActor () -> Void)?
    var sent: [WatchCommand.Action] = []
    func deliver(_ data: Data) {
        if let command = WatchWire.decode(WatchCommand.self, from: data) { sent.append(command.action) }
    }
}

private func snapshot(next: SetTarget?, reps: Int = 8, rest: Date? = nil, done: Int = 0) -> WatchContext {
    .workout(WatchSnapshot(
        title: "Oberkörper",
        next: next.map { .init(target: $0, heading: "A1 Bankdrücken", label: "Satz 1", reps: reps, weightKg: 60, warmup: false, cardio: false) },
        restEndsAt: rest, setsDone: done, setsTotal: 2
    ))
}

@MainActor
private final class Rig {
    let channel = FakeChannel()
    var haptics = 0
    lazy var model = WatchWorkoutModel(channel: channel, now: { start }, sleep: { _ in }, haptic: { [unowned self] in haptics += 1 })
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
        rig.model.setWeight(62.5)
        await rig.model.settleEdit()
        #expect(rig.channel.sent == [.edit(bench, reps: 10, weightKg: 62.5)])
        rig.model.complete()
        #expect(rig.channel.sent.last == .complete(bench, reps: 10, weightKg: 62.5))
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

    @Test func decodesWhatThePhoneSends() throws {
        let rig = Rig()
        rig.model.receive(try #require(WatchWire.encode(snapshot(next: bench))))
        #expect(rig.model.context == snapshot(next: bench))
        rig.model.receive(Data("nope".utf8))
        #expect(rig.model.context == snapshot(next: bench))
    }
}

private extension WatchContext {
    var snapshot: WatchSnapshot? {
        if case .workout(let snapshot) = self { snapshot } else { nil }
    }
}
