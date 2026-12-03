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
    var onActivate: (@MainActor () -> Void)?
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
    var model: TrainingModel?
    lazy var link = PhoneWatchLink(channel: channel) { [unowned self] in self.model }

    init() {
        let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: NoTransport(), tokens: tokens) }
        model = TrainingModel(
            app: login, store: MemoryDraftStore(), notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
            session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
            warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: link, watchStarter: FakeWatchStarter()
        )
    }

    var trainingModel: TrainingModel {
        get throws { try #require(model) }
    }

    func started() throws -> TrainingModel {
        let model = try trainingModel
        model.start(plan: try MakarraJSON.decode(Plan.self, from: Data(planJSON.utf8)))
        return model
    }

    var snapshot: WatchSnapshot? {
        if case .workout(let snapshot) = channel.delivered.last { snapshot } else { nil }
    }

    func send(_ action: WatchCommand.Action, id: UUID = UUID()) async throws {
        await link.receive(try #require(WatchWire.encode(WatchCommand(id: id, action: action))))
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
