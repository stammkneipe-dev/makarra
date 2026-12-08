import Foundation
import Testing
@testable import Makarra

// Issue #134: a draft the disk refused must show a warning until a later save succeeds.

private let validToken = "ft_" + String(repeating: "d", count: 43)
private let start = Date(timeIntervalSince1970: 1_796_000_000)
private let exerciseJSON = #"{"id":"row","user_id":null,"name":"Row","muscle_group":"back","kind":"strength","video_url":null,"name_de": null, "instructions": [], "instructions_de": [], "image_count": 0,"created_at":"2026-12-01T00:00:00.000Z"}"#

/// Refuses every save while `failing` is set, like a full disk.
private final class FlakyDraftStore: DraftStore, @unchecked Sendable {
    var stored: WorkoutDraft?
    var failing = false
    func load() -> WorkoutDraft? { stored }
    func save(_ draft: WorkoutDraft?) throws(DraftSaveError) {
        guard !failing else { throw DraftSaveError(detail: "disk full") }
        stored = draft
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

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private struct OfflineTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.notConnectedToInternet) }
}

@MainActor
private func makeModel(_ store: FlakyDraftStore) -> TrainingModel {
    let login = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: OfflineTransport(), tokens: tokens) }
    return TrainingModel(
        app: login, store: store, notifier: SilentNotifier(), activity: NoActivity(), now: { start }, defaultRest: { 90 },
        session: FakeWorkoutSession(), feedback: RecordingRestFeedback(), sleep: { _ in }, watch: RecordingMirror(),
        watchStarter: FakeWatchStarter()
    )
}

@MainActor
struct DraftSaveFailureTests {
    @Test func aFailedSaveWarnsAndKeepsTheDraftOnScreen() throws {
        let store = FlakyDraftStore()
        store.failing = true
        let model = makeModel(store)
        model.startFree()
        #expect(model.draftSaveFailed)
        #expect(model.draft != nil)
        #expect(store.stored == nil)
    }

    @Test func theNextSuccessfulEditClearsTheWarning() throws {
        let store = FlakyDraftStore()
        store.failing = true
        let model = makeModel(store)
        model.startFree()
        store.failing = false
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(exerciseJSON.utf8)))
        #expect(!model.draftSaveFailed)
        #expect(store.stored?.exercises.count == 1)
    }

    @Test func retryWritesTheDraftOnScreen() throws {
        let store = FlakyDraftStore()
        store.failing = true
        let model = makeModel(store)
        model.startFree()
        model.addExercise(try MakarraJSON.decode(Exercise.self, from: Data(exerciseJSON.utf8)))
        model.retryDraftSave()
        #expect(model.draftSaveFailed)
        store.failing = false
        model.retryDraftSave()
        #expect(!model.draftSaveFailed)
        #expect(store.stored == model.draft)
    }

    @Test func aFailedDeleteAfterDiscardWarnsToo() async throws {
        let store = FlakyDraftStore()
        let model = makeModel(store)
        model.startFree()
        store.failing = true
        await model.discard()
        #expect(model.draft == nil)
        #expect(model.draftSaveFailed)
    }

    @Test func theFileStoreReportsAWriteItCannotMake() throws {
        let blocked = FileManager.default.temporaryDirectory.appending(path: "makarra-blocked-\(UUID().uuidString)")
        // A plain file where the store expects a directory makes every write fail.
        try Data().write(to: blocked)
        defer { try? FileManager.default.removeItem(at: blocked) }
        let store = FileDraftStore(url: blocked.appending(path: "draft.json"))
        let today = try #require(CalendarDate.today(now: start))
        #expect(throws: DraftSaveError.self) { try store.save(.free(performedOn: today, clientRequestID: "app-1")) }
    }
}
