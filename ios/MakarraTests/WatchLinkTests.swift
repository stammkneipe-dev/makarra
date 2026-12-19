import Foundation
import Testing
@testable import Makarra

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let validToken = "ft_" + String(repeating: "w", count: 43)

private func planSet(_ id: String, rest: Int, warmup: Bool = false) -> String {
    #"{"id":"\#(id)","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":\#(rest),"duration_s":null,"distance_m":null,"level":null,"warmup":\#(warmup)}"#
}

private func entry(_ id: String, _ exercise: String, _ german: String, superset: String, warmups: [String] = [], sets: [String]) -> String {
    #"{"id":"\#(id)","exercise_id":"\#(exercise)","exercise_name":"\#(exercise)","exercise_name_de":"\#(german)","position":1,"notes":null,"superset":\#(superset),"warmup_sets":[\#(warmups.joined(separator: ","))],"sets":[\#(sets.joined(separator: ","))]}"#
}

/// Bankdrücken with one warm-up and Rudern as superset 1, one round each.
private let planJSON = #"{"id":"p1","client_request_id":null,"planned_on":"2026-12-02","title":"Oberkörper","notes":null,"status":"planned","session_id":null,"exercises":["#
    + entry("pe1", "bench", "Bankdrücken", superset: "1", warmups: [planSet("w1", rest: 60, warmup: true)], sets: [planSet("a1", rest: 120)]) + ","
    + entry("pe2", "row", "Rudern", superset: "1", sets: [planSet("b1", rest: 150)])
    + #"],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#

@MainActor
final class FakeWatchChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    var delivered: [WatchContext] = []
    func deliver(_ data: Data) {
        if let context = WatchWire.decode(WatchContext.self, from: data) { delivered.append(context) }
    }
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

private final class MemoryVault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { validToken }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

private struct NoTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

@MainActor
private final class Rig {
    let channel = FakeWatchChannel()
    let store = MemoryDraftStore()
    var model: TrainingModel?
    lazy var link = PhoneWatchLink(channel: channel, model: { [unowned self] in self.model }, store: store)

    init() {
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: NoTransport(), tokens: tokens) }
        model = TrainingModel(
            app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
            session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
            warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: link, watchStarter: FakeWatchStarter()
        )
    }

    var trainingModel: TrainingModel {
        get throws { try #require(model) }
    }

    func started(_ json: String = planJSON) throws -> TrainingModel {
        let model = try trainingModel
        model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(json.utf8)))
        return model
    }

    var snapshot: WatchSnapshot? {
        if case .workout(let snapshot) = channel.delivered.last { snapshot } else { nil }
    }

    func send(_ action: WatchCommand.Action, id: UUID = UUID()) async throws {
        await link.receive(try #require(WatchWire.encode(WatchCommand(id: id, action: action))))
    }

    func send(batch: [WatchCommand]) async throws {
        await link.receive(try #require(WatchWire.encode(batch)))
    }
}

@MainActor
@Suite("Watch link: snapshot and commands")
struct WatchLinkTests {
    @Test func snapshotStartsWithTheWarmup() throws {
        let rig = Rig()
        _ = try rig.started()
        let snapshot = try #require(rig.snapshot)
        #expect(snapshot.title == "Oberkörper")
        #expect(snapshot.next?.heading == "Bankdrücken")
        #expect(snapshot.next?.label == "Aufwärmen 1")
        #expect(snapshot.next?.warmup == true)
        #expect(snapshot.setsDone == 0)
        #expect(snapshot.setsTotal == 3)
        #expect(snapshot.restEndsAt == nil)
    }

    @Test func noWorkoutIsIdle() {
        let rig = Rig()
        rig.link.sync(nil)
        #expect(rig.channel.delivered.last == .idle)
    }

    @Test func completeAppliesValuesAndRestsAfterTheWarmup() async throws {
        let rig = Rig()
        _ = try rig.started()
        let target = try #require(rig.snapshot?.next?.target)
        try await rig.send(.complete(target, reps: 10, weightKg: 40))
        let model = try rig.trainingModel
        let set = try #require(model.draft?.exercises.first?.sets.first)
        #expect(set.done && set.reps == 10 && set.weightKg == 40)
        let snapshot = try #require(rig.snapshot)
        #expect(snapshot.restEndsAt == start.addingTimeInterval(60))
        #expect(snapshot.next?.heading == "A1 Bankdrücken")
        #expect(snapshot.next?.label == "Satz 1")
        #expect(snapshot.setsDone == 1)
    }

    @Test func noRestBetweenSupersetMembers() async throws {
        let rig = Rig()
        _ = try rig.started()
        for _ in 0..<2 {
            try await rig.send(.complete(try #require(rig.snapshot?.next?.target), reps: 8, weightKg: 60))
        }
        let snapshot = try #require(rig.snapshot)
        #expect(snapshot.restEndsAt == nil)
        #expect(snapshot.next?.heading == "B1 Rudern")
        try await rig.send(.complete(try #require(snapshot.next?.target), reps: 8, weightKg: 60))
        #expect(rig.snapshot?.restEndsAt == start.addingTimeInterval(150))
        #expect(rig.snapshot?.next == nil)
    }

    @Test func aRepeatedCommandAppliesOnce() async throws {
        let rig = Rig()
        _ = try rig.started()
        let target = try #require(rig.snapshot?.next?.target)
        let id = UUID()
        try await rig.send(.complete(target, reps: 8, weightKg: 20), id: id)
        try await rig.send(.complete(target, reps: 8, weightKg: 20), id: id)
        #expect(try rig.trainingModel.draft?.exercises.first?.sets.first?.done == true)
        #expect(rig.snapshot?.setsDone == 1)
    }

    @Test func completingADoneSetDoesNotUncheckIt() async throws {
        let rig = Rig()
        _ = try rig.started()
        let target = try #require(rig.snapshot?.next?.target)
        try await rig.send(.complete(target, reps: 8, weightKg: 20))
        try await rig.send(.complete(target, reps: 8, weightKg: 20))
        #expect(try rig.trainingModel.draft?.exercises.first?.sets.first?.done == true)
    }

    @Test func editChangesTheOpenSetOnly() async throws {
        let rig = Rig()
        _ = try rig.started()
        let target = try #require(rig.snapshot?.next?.target)
        try await rig.send(.edit(target, reps: 5, weightKg: 22.5))
        #expect(rig.snapshot?.next?.reps == 5)
        #expect(rig.snapshot?.next?.weightKg == 22.5)
        try await rig.send(.edit(target, reps: -1, weightKg: 22.5))
        #expect(rig.snapshot?.next?.reps == 5)
    }

    @Test func skipRestEndsTheCountdown() async throws {
        let rig = Rig()
        _ = try rig.started()
        try await rig.send(.complete(try #require(rig.snapshot?.next?.target), reps: 8, weightKg: 20))
        #expect(rig.snapshot?.restEndsAt != nil)
        try await rig.send(.skipRest)
        #expect(rig.snapshot?.restEndsAt == nil)
    }

    @Test func garbageIsIgnored() async throws {
        let rig = Rig()
        _ = try rig.started()
        let count = rig.channel.delivered.count
        await rig.link.receive(Data("{}".utf8))
        #expect(rig.channel.delivered.count == count)
    }

    @Test func snapshotCarriesTheDraftAndItsRecorder() throws {
        let rig = Rig()
        let model = try rig.started()
        let snapshot = try #require(rig.snapshot)
        #expect(snapshot.clientRequestID == model.draft?.clientRequestID)
        #expect(snapshot.recorder == .off)
    }

    @Test func anEndingIsSentAndRepeatedInLaterContexts() throws {
        let rig = Rig()
        let ending = WatchEnding(clientRequestID: "app-a", outcome: .saved, at: start)
        rig.link.end(ending)
        #expect(rig.channel.delivered.last == .ended(ending))
        rig.link.sync(nil)
        #expect(rig.channel.delivered.last == .ended(ending))
        _ = try rig.started()
        #expect(rig.snapshot?.ended == ending)
    }

    @Test func aSnapshotFromThe2bPhoneStillDecodes() throws {
        let old = #"{"workout":{"_0":{"title":"T","setsDone":0,"setsTotal":1}}}"#
        let context = try #require(WatchWire.decode(WatchContext.self, from: Data(old.utf8)))
        guard case .workout(let snapshot) = context else { Issue.record("not a workout"); return }
        #expect(snapshot.recorder == nil && snapshot.clientRequestID == nil && snapshot.ended == nil)
    }

    @Test func syncMetadataUsesHealthKitKeys() {
        let metadata = WorkoutMetadata.sync("app-x", version: WorkoutSyncVersion.phone)
        #expect(metadata["HKMetadataKeySyncIdentifier"] as? String == "app-x")
        #expect(metadata["HKMetadataKeySyncVersion"] as? Int == 1)
        #expect(WorkoutSyncVersion.watch > WorkoutSyncVersion.phone)
    }

    @Test func snapshotListsEveryOpenStepWithWhatItStarts() throws {
        let rig = Rig()
        _ = try rig.started()
        let steps = try #require(rig.snapshot?.steps)
        #expect(steps.map(\.set.heading) == ["Bankdrücken", "A1 Bankdrücken", "B1 Rudern"])
        #expect(steps.map(\.after) == [.rest(seconds: 60), .next, .rest(seconds: 150)])
    }

    @Test func aQueuedBatchAppliesOnceInOrderAndIsConfirmed() async throws {
        let rig = Rig()
        _ = try rig.started()
        let steps = try #require(rig.snapshot?.steps)
        let batch = steps.enumerated().map { index, step in
            WatchCommand(id: UUID(), action: .complete(step.set.target, reps: 5 + index, weightKg: 40), sentAt: start)
        }
        try await rig.send(batch: Array(batch.prefix(2)))
        // The full batch arrives later again, e.g. through transferUserInfo after the message.
        try await rig.send(batch: batch)
        try await rig.send(batch: batch)
        let draft = try #require(try rig.trainingModel.draft)
        #expect(draft.doneSetCount == 3)
        #expect(draft.exercises.flatMap(\.sets).map(\.reps) == [5, 6, 7])
        let snapshot = try #require(rig.snapshot)
        #expect(snapshot.next == nil)
        #expect(Set(batch.map(\.id)).isSubset(of: Set(snapshot.applied ?? [])))
    }

    @Test func aLateTapRestsFromWhenItWasTapped() async throws {
        let rig = Rig()
        _ = try rig.started()
        let target = try #require(rig.snapshot?.next?.target)
        let tapped = start.addingTimeInterval(-20)
        try await rig.send(batch: [WatchCommand(id: UUID(), action: .complete(target, reps: 8, weightKg: 20), sentAt: tapped)])
        #expect(rig.snapshot?.restEndsAt == tapped.addingTimeInterval(60))
    }

    @Test func aReplayedSkipLeavesANewerRestAlone() async throws {
        let rig = Rig()
        _ = try rig.started()
        let steps = try #require(rig.snapshot?.steps)
        let early = start.addingTimeInterval(-30)
        try await rig.send(batch: [
            WatchCommand(id: UUID(), action: .complete(steps[0].set.target, reps: 8, weightKg: 20), sentAt: early),
            WatchCommand(id: UUID(), action: .skipRest, sentAt: early.addingTimeInterval(-1)),
        ])
        #expect(rig.snapshot?.restEndsAt == early.addingTimeInterval(60))
    }

    @Test func withoutAModelTheSavedDraftTakesTheCommands() async throws {
        let rig = Rig()
        _ = try rig.started()
        let draft = try #require(try rig.trainingModel.draft)
        let store = MemoryDraftStore()
        store.stored = draft
        let channel = FakeWatchChannel()
        let link = PhoneWatchLink(channel: channel, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        let target = try #require(rig.snapshot?.next?.target)
        let command = WatchCommand(id: UUID(), action: .complete(target, reps: 9, weightKg: 30), sentAt: start)
        await link.receive(try #require(WatchWire.encode([command])))
        await link.receive(try #require(WatchWire.encode([command])))
        #expect(store.stored?.doneSetCount == 1)
        #expect(store.stored?.exercises.first?.sets.first?.reps == 9)
        guard case .workout(let snapshot) = channel.delivered.last else { Issue.record("no snapshot"); return }
        #expect(snapshot.setsDone == 1)
        #expect(snapshot.applied == [command.id])
    }

    @Test func aFreshLinkSendsNothingBeforeItKnowsTheDraft() {
        let channel = FakeWatchChannel()
        let store = MemoryDraftStore()
        let link = PhoneWatchLink(channel: channel, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start })
        #expect(channel.delivered.isEmpty)
        channel.onConnect?()
        #expect(channel.delivered == [.idle])
        _ = link
    }

    @Test func playingOnTheWatchMatchesThePhone() async throws {
        let rig = Rig()
        _ = try rig.started()
        let before = try #require(rig.snapshot)
        let steps = try #require(before.steps)
        let commands = steps.map { WatchCommand(id: UUID(), action: .complete($0.set.target, reps: 8, weightKg: 60), sentAt: start) }
        for count in 1...commands.count {
            let played = before.playing(Array(commands.prefix(count)))
            let fresh = Rig()
            _ = try fresh.started()
            let ids = try #require(fresh.snapshot?.steps).map(\.set.target)
            let batch = zip(ids, commands.prefix(count)).map { WatchCommand(id: $1.id, action: .complete($0, reps: 8, weightKg: 60), sentAt: start) }
            try await fresh.send(batch: batch)
            let phone = try #require(fresh.snapshot)
            #expect(played.restEndsAt == phone.restEndsAt)
            #expect(played.setsDone == phone.setsDone)
            #expect(played.next?.heading == phone.next?.heading)
        }
    }

    @Test func ledgerForgetsOldIDs() {
        var ledger = CommandLedger()
        let first = UUID()
        let fresh = ledger.admit(first)
        let repeated = ledger.admit(first)
        for _ in 0..<CommandLedger.capacity { _ = ledger.admit(UUID()) }
        let forgotten = ledger.admit(first)
        #expect(fresh && !repeated && forgotten)
    }
}

/// A plank plan of one 30 s hold (ADR-016).
private let plankPlanJSON = #"{"id":"p2","client_request_id":null,"planned_on":"2026-12-02","title":"Core","notes":null,"status":"planned","session_id":null,"exercises":[{"id":"pe1","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz","exercise_measure":"time","position":1,"notes":null,"superset":null,"warmup_sets":[],"sets":[{"id":"h1","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":30,"distance_m":null,"level":null,"warmup":false}]}],"created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}"#

@MainActor
@Suite("Watch link: stopwatch")
struct WatchStopwatchLinkTests {
    @Test func erledigtStartsTheStopwatchAndAgainStopsIt() async throws {
        let rig = Rig()
        _ = try rig.started(plankPlanJSON)
        let next = try #require(rig.snapshot?.next)
        #expect(next.timed == true && next.targetS == 30 && next.usesStopwatch)

        try await rig.send(.complete(next.target, reps: 1, weightKg: nil))
        let running = try #require(rig.snapshot?.stopwatch)
        #expect(running.target == next.target && running.startedAt == start && running.targetS == 30)
        #expect(running.heading == "Unterarmstütz")
        #expect(running.targetAt == start.addingTimeInterval(30))

        try await rig.send(.complete(next.target, reps: 1, weightKg: nil))
        #expect(rig.snapshot?.stopwatch == nil)
        let set = try #require(try rig.trainingModel.draft?.exercises.first?.sets.first)
        #expect(set.done && set.hold == 1)
        #expect(rig.snapshot?.restEndsAt == start.addingTimeInterval(60))
    }

    /// #95 replay: Start and Stopp tapped offline arrive late in one batch; the hold is what the
    /// watch measured between the taps, and the rest runs from the Stopp tap.
    @Test func aQueuedStoppReplaysWithTheSecondsMeasuredOnTheWatch() async throws {
        let rig = Rig()
        _ = try rig.started(plankPlanJSON)
        let target = try #require(rig.snapshot?.next?.target)
        try await rig.send(batch: [
            WatchCommand(id: UUID(), action: .complete(target, reps: 1, weightKg: nil), sentAt: start),
            WatchCommand(id: UUID(), action: .complete(target, reps: 1, weightKg: nil), sentAt: start.addingTimeInterval(45)),
        ])
        let set = try #require(try rig.trainingModel.draft?.exercises.first?.sets.first)
        #expect(set.done && set.hold == 45)
        #expect(try rig.trainingModel.draft?.stopwatch == nil)
        #expect(rig.snapshot?.restEndsAt == start.addingTimeInterval(105))
        #expect(rig.snapshot?.applied?.count == 2)
    }

    @Test func withoutAModelTheSavedDraftTimesTheHoldToo() async throws {
        let rig = Rig()
        _ = try rig.started(plankPlanJSON)
        let draft = try #require(try rig.trainingModel.draft)
        let store = MemoryDraftStore()
        store.stored = draft
        let channel = FakeWatchChannel()
        let link = PhoneWatchLink(channel: channel, model: { nil }, store: store, activity: NoActivity(), notifier: SilentNotifier(), now: { start.addingTimeInterval(600) })
        let target = try #require(rig.snapshot?.next?.target)
        let batch = [
            WatchCommand(id: UUID(), action: .complete(target, reps: 1, weightKg: nil), sentAt: start.addingTimeInterval(10)),
            WatchCommand(id: UUID(), action: .complete(target, reps: 1, weightKg: nil), sentAt: start.addingTimeInterval(62)),
        ]
        await link.receive(try #require(WatchWire.encode(batch)))
        await link.receive(try #require(WatchWire.encode(batch)))
        let set = try #require(store.stored?.exercises.first?.sets.first)
        #expect(set.done && set.hold == 52)
        #expect(store.stored?.rest.endsAt == start.addingTimeInterval(122))
    }

    @Test func playingAStartAndStoppOnTheWatchMatchesThePhone() async throws {
        let rig = Rig()
        _ = try rig.started(plankPlanJSON)
        let before = try #require(rig.snapshot)
        let target = try #require(before.next?.target)
        let startTap = WatchCommand(id: UUID(), action: .complete(target, reps: 1, weightKg: nil), sentAt: start)
        let stopTap = WatchCommand(id: UUID(), action: .complete(target, reps: 1, weightKg: nil), sentAt: start.addingTimeInterval(40))
        let running = before.playing([startTap])
        #expect(running.stopwatch?.startedAt == start && running.stopwatch?.targetS == 30)
        #expect(running.setsDone == 0)
        let stopped = before.playing([startTap, stopTap])
        #expect(stopped.stopwatch == nil)
        try await rig.send(batch: [startTap, stopTap])
        let phone = try #require(rig.snapshot)
        #expect(stopped.restEndsAt == phone.restEndsAt && stopped.setsDone == phone.setsDone)
    }

    @Test func aSnapshotOfAnOlderPhoneStillDecodes() throws {
        let old = #"{"workout":{"_0":{"title":"T","next":{"target":{"exercise":"3F2504E0-4F89-11D3-9A0C-0305E82C3301","set":"3F2504E0-4F89-11D3-9A0C-0305E82C3302"},"heading":"Rudern","label":"Satz 1","reps":1,"weightKg":null,"warmup":false,"cardio":true},"restEndsAt":null,"setsDone":0,"setsTotal":1}}}"#
        let context = try #require(WatchWire.decode(WatchContext.self, from: Data(old.utf8)))
        guard case .workout(let snapshot) = context else { Issue.record("expected a workout"); return }
        #expect(snapshot.stopwatch == nil)
        #expect(snapshot.next?.usesStopwatch == true)
    }
}
