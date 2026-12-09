import Foundation
import Testing
@testable import Makarra

// Issue #221: one TrainingModel per process, so watch sets reach the model on screen; #226: every
// draft change, also one from the watch, reaches the Live Activity.

private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let validToken = "ft_" + String(repeating: "l", count: 43)
private let exerciseJSON = #"{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#

private final class MemoryDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) { stored = draft }
}

private struct SilentNotifier: RestNotifier {
    func schedule(at date: Date, title: String, body: String) async {}
    func cancel() async {}
}

/// Every draft the Live Activity was asked to show, in order.
@MainActor
private final class RecordingActivity: RestActivityController {
    var synced: [WorkoutDraft?] = []
    func sync(_ draft: WorkoutDraft?) async { synced.append(draft) }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { validToken }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

private struct NoTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

/// The link needs the model, the model needs the link.
@MainActor
private final class ModelHolder {
    weak var model: TrainingModel?
}

@MainActor
private func login() -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: NoTransport(), tokens: tokens) }
}

@MainActor
private func makeModel(_ store: MemoryDraftStore, activity: RecordingActivity, watch: any WatchMirror) -> TrainingModel {
    TrainingModel(
        app: login(), store: store, notifier: SilentNotifier(), activity: activity, now: { start }, defaultRest: { 90 },
        session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), cues: { RestCues(gong: false, haptic: false) },
        warmups: { false }, announce: { _ in }, sleep: { _ in }, watch: watch, watchStarter: FakeWatchStarter()
    )
}

/// A free workout with one Row exercise of three open sets.
@MainActor
private func started(_ model: TrainingModel) async throws -> SetTarget {
    model.startFree()
    model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(exerciseJSON.utf8)))
    await model.settleActivity()
    let exercise = try #require(model.draft?.exercises.first)
    let set = try #require(exercise.sets.first)
    return SetTarget(exercise: exercise.id, set: set.id)
}

@MainActor
private func complete(_ target: SetTarget) throws -> Data {
    try #require(WatchWire.encode([WatchCommand(id: UUID(), action: .complete(target, reps: 10, weightKg: 50), sentAt: start)]))
}

@MainActor
@Suite("Watch sync: one live model", .serialized)
struct WatchSyncLifetimeTests {
    @Test func buildingModelsAndTabsLeavesTheLiveModelAlone() throws {
        let previous = LiveTraining.model
        defer { LiveTraining.model = previous }
        let live = makeModel(MemoryDraftStore(), activity: RecordingActivity(), watch: RecordingMirror())
        LiveTraining.model = live
        // What a RootView refresh did before #221: build the tabs, and with them a model, again.
        for _ in 0..<2 {
            _ = MainTabs(session: live.app, training: live)
            _ = makeModel(MemoryDraftStore(), activity: RecordingActivity(), watch: RecordingMirror())
        }
        #expect(LiveTraining.model === live)
    }

    @Test func theTestHostAppHasItsLiveModel() {
        // The host app's MakarraApp.init built the process's one model.
        #expect(LiveTraining.model != nil)
    }

    @Test func aWatchSetThroughTheLiveModelReachesTheActivity() async throws {
        let store = MemoryDraftStore()
        let activity = RecordingActivity()
        let channel = FakeWatchChannel()
        let holder = ModelHolder()
        let link = PhoneWatchLink(channel: channel, model: { holder.model }, store: store, activity: activity, notifier: SilentNotifier(), now: { start })
        let live = makeModel(store, activity: activity, watch: link)
        holder.model = live
        let target = try await started(live)
        let before = activity.synced.count
        await link.receive(try complete(target))
        await live.settleActivity()
        #expect(live.draft?.doneSetCount == 1)
        #expect(activity.synced.count > before)
        #expect(activity.synced.last??.doneSetCount == 1)
        // The no-op sleep ends the rest at once, so the rest shows in an earlier sync.
        #expect(activity.synced.dropFirst(before).contains { $0?.rest.endsAt == start.addingTimeInterval(90) })
    }

    @Test func everyDraftChangeReachesTheActivityInOrder() async throws {
        let activity = RecordingActivity()
        let model = makeModel(MemoryDraftStore(), activity: activity, watch: RecordingMirror())
        let target = try await started(model)
        await model.toggleSet(exerciseID: target.exercise, setID: target.set)
        await model.skipRest()
        await model.settleActivity()
        let done = activity.synced.map { $0?.doneSetCount }
        // Start, add, check off; then the skip, and the rest watch's end if it ran first.
        #expect(done.prefix(3) == [0, 0, 1])
        #expect(done.count >= 4 && done.dropFirst(3).allSatisfy { $0 == 1 })
        #expect(activity.synced.last??.rest.endsAt == nil)
    }

    @Test func aWatchSetSavedWithoutTheModelSurvivesTheNextPhoneEdit() async throws {
        let store = MemoryDraftStore()
        let activity = RecordingActivity()
        let live = makeModel(store, activity: activity, watch: RecordingMirror())
        let target = try await started(live)
        // The watch path without a model, as with the phone locked: only the file gets the set.
        let link = PhoneWatchLink(channel: FakeWatchChannel(), model: { nil }, store: store, activity: activity, notifier: SilentNotifier(), now: { start })
        await link.receive(try complete(target))
        #expect(store.stored?.doneSetCount == 1)
        #expect(live.draft?.doneSetCount == 0)

        live.becameActive()
        #expect(live.draft?.doneSetCount == 1)
        live.setReps(12, exerciseID: target.exercise, setID: try #require(live.draft?.exercises.first?.sets.last?.id))
        #expect(store.stored?.doneSetCount == 1)
        #expect(store.stored?.exercises.first?.sets.first?.reps == 10)
        #expect(store.stored?.exercises.first?.sets.last?.reps == 12)
        await live.settleActivity()
        #expect(activity.synced.last??.doneSetCount == 1)
    }

    @Test func becomingActiveAsksForTheActivityAgain() async throws {
        let activity = RecordingActivity()
        let model = makeModel(MemoryDraftStore(), activity: activity, watch: RecordingMirror())
        _ = try await started(model)
        let before = activity.synced.count
        model.becameActive()
        await model.settleActivity()
        #expect(activity.synced.count == before + 1)
        #expect(activity.synced.last == model.draft)
    }

    @Test func anotherWorkoutInTheFileDoesNotReplaceTheOneOnScreen() async throws {
        let store = MemoryDraftStore()
        let model = makeModel(store, activity: RecordingActivity(), watch: RecordingMirror())
        _ = try await started(model)
        let onScreen = model.draft
        let today = try #require(CalendarDate.today(now: start))
        store.stored = .free(performedOn: today, clientRequestID: "app-other")
        model.becameActive()
        #expect(model.draft == onScreen)
    }
}
