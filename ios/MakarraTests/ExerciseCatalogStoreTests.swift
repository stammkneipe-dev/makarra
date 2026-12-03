import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "a", count: 43)

func ownExerciseJSON(
    id: String, name: String, userID: String? = "u-1", kind: String = "strength",
    extra: String = #","muscles":[{"muscle":"chest","role":"primary"}],"equipment":"machine","notes":"Sitz 4","archived_at":null"#
) -> String {
    let user = userID.map { "\"\($0)\"" } ?? "null"
    return #"{"id":""# + id + #"","user_id":"# + user + #","name":""# + name + #"","muscle_group":"chest","kind":""# + kind
        + #"","video_url":null,"name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z""#
        + extra + "}"
}

struct OwnExerciseDecodingTests {
    @Test func decodesAllNewFields() throws {
        let exercise = try MakarraJSON.decode(Exercise.self, from: Data(ownExerciseJSON(id: "o-1", name: "Brustpresse").utf8))
        #expect(exercise.isOwn)
        #expect(exercise.primaryMuscle == .chest)
        #expect(exercise.equipment == .machine)
        #expect(exercise.notes == "Sitz 4")
        #expect(!exercise.isArchived)
    }

    @Test func readsAWorkerFromBeforeTheFields() throws {
        let exercise = try MakarraJSON.decode(Exercise.self, from: Data(ownExerciseJSON(id: "o-1", name: "Alt", extra: "").utf8))
        #expect(exercise.muscles.elements.isEmpty)
        #expect(exercise.equipment == nil)
        #expect(exercise.notes == nil)
        #expect(exercise.archivedAt == nil)
    }

    @Test func skipsUnknownEquipmentAndMuscles() throws {
        let extra = #","muscles":[{"muscle":"neck","role":"primary"},{"muscle":"biceps","role":"secondary"}],"equipment":"trap-bar","notes":null,"archived_at":"2026-12-02T10:00:00.000Z""#
        let exercise = try MakarraJSON.decode(Exercise.self, from: Data(ownExerciseJSON(id: "o-1", name: "Neu", extra: extra).utf8))
        #expect(exercise.equipment == nil)
        #expect(exercise.muscles.elements == [ExerciseMuscle(muscle: .biceps, role: .secondary)])
        #expect(exercise.isArchived)
    }
}

/// Answers by method: GET with the list, everything else with one canned reply. Records each request.
private final class RoutedTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var recorded: [URLRequest] = []
    private let list: (status: Int, body: String)
    private let write: (status: Int, body: String)

    init(list: (Int, String), write: (Int, String) = (200, "{}")) {
        self.list = list
        self.write = write
    }

    var requests: [URLRequest] { lock.withLock { recorded } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        lock.withLock { recorded.append(request) }
        let reply = request.httpMethod == "GET" ? list : write
        let url = request.url ?? URL(filePath: "/")
        let response = HTTPURLResponse(url: url, statusCode: reply.status, httpVersion: nil, headerFields: nil)
        return (Data(reply.body.utf8), response ?? URLResponse())
    }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = validToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

@MainActor
private func app(_ transport: RoutedTransport) -> LoginState {
    LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}

private let listJSON = #"{"exercises":["# + ownExerciseJSON(id: "leg-press", name: "Leg Press", userID: nil, extra: "")
    + "," + ownExerciseJSON(id: "o-1", name: "Brustpresse") + "]}"

@MainActor
struct ExerciseCatalogStoreTests {
    @Test func loadsArchivedTooAndOnlyOnce() async {
        let transport = RoutedTransport(list: (200, listJSON))
        let login = app(transport)
        await login.exerciseCatalog.load(using: login)
        await login.exerciseCatalog.load(using: login)
        #expect(transport.requests.count == 1)
        #expect(transport.requests.first?.url?.query == "include_archived=true")
        #expect(login.exerciseCatalog.own.map(\.id) == ["o-1"])
    }

    @Test func createAppendsAndArchiveMovesTheRow() async throws {
        let created = ownExerciseJSON(id: "o-2", name: "Rudern")
        let transport = RoutedTransport(list: (200, listJSON), write: (201, created))
        let login = app(transport)
        let store = login.exerciseCatalog
        await store.load(using: login)
        #expect(await store.create(OwnExerciseDraft(name: "Rudern"), using: login) == .created(try #require(store.exercise(id: "o-2"))))
        #expect(store.attachable.contains { $0.id == "o-2" })

        let archived = ownExerciseJSON(id: "o-1", name: "Brustpresse", extra: #","archived_at":"2026-12-02T10:00:00.000Z""#)
        let archiving = RoutedTransport(list: (200, listJSON), write: (200, archived))
        let second = app(archiving)
        await second.exerciseCatalog.load(using: second)
        _ = try await second.exerciseCatalog.update(id: "o-1", .archived(true), using: second)
        #expect(second.exerciseCatalog.archived.map(\.id) == ["o-1"])
        #expect(!second.exerciseCatalog.attachable.contains { $0.id == "o-1" })
    }

    @Test func aCatalogConflictNamesTheCatalogExercise() async throws {
        let conflict = #"{"error":{"code":"conflict","message":"x","details":{"id":"leg-press","reason":"catalog_name"}}}"#
        let login = app(RoutedTransport(list: (200, listJSON), write: (409, conflict)))
        let store = login.exerciseCatalog
        await store.load(using: login)
        let outcome = await store.create(OwnExerciseDraft(name: "Beinpresse"), using: login)
        #expect(outcome == .catalog(try #require(store.exercise(id: "leg-press"))))
    }

    @Test func aFailedLoadIsFailedAndSignOutEmptiesTheStore() async {
        let failing = app(RoutedTransport(list: (500, #"{"error":{"code":"internal","message":"x"}}"#)))
        await failing.exerciseCatalog.load(using: failing)
        #expect(failing.exerciseCatalog.phase.value == nil)
        if case .failed = failing.exerciseCatalog.phase {} else { Issue.record("expected failed") }

        let login = app(RoutedTransport(list: (200, listJSON)))
        await login.exerciseCatalog.load(using: login)
        login.signOut()
        #expect(login.exerciseCatalog.phase == .loading)
    }
}
