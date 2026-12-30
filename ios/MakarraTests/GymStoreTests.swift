import Foundation
import Synchronization
import Testing
@testable import Makarra

private let gymToken = "ft_" + String(repeating: "b", count: 43)

private struct Reply: Sendable {
    let status: Int
    let body: String
    let delayMs: Int

    init(_ status: Int, _ body: String, delayMs: Int = 0) {
        self.status = status
        self.body = body
        self.delayMs = delayMs
    }
}

private final class GymTransport: HTTPTransport, @unchecked Sendable {
    private let route: @Sendable (URLRequest) async -> Reply
    private let recorded = Mutex<[URLRequest]>([])

    init(_ route: @escaping @Sendable (URLRequest) async -> Reply) {
        self.route = route
    }

    var requests: [URLRequest] { recorded.withLock { $0 } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        recorded.withLock { $0.append(request) }
        let reply = await route(request)
        if reply.delayMs > 0 { try await Task.sleep(for: .milliseconds(reply.delayMs)) }
        let url = request.url ?? URL(fileURLWithPath: "/")
        let response = HTTPURLResponse(url: url, statusCode: reply.status, httpVersion: nil, headerFields: nil)
        return (Data(reply.body.utf8), response ?? URLResponse())
    }
}

private final class GymVault: TokenVault, @unchecked Sendable {
    var stored: String? = gymToken
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

@MainActor
private func login(_ transport: GymTransport) -> LoginState {
    LoginState(vault: GymVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
}

private let twoGyms = #"{"gyms":[{"id":"g-nord","name":"Studio Nord","equipment":["barbell"],"equipment_detail":["barbell"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":true,"created_at":"2026-01-01T00:00:00.000Z"},{"id":"g-keller","name":"Keller","equipment":["dumbbell"],"equipment_detail":["dumbbells"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":false,"created_at":"2026-01-01T00:00:00.000Z"}]}"#

private let gymAfterKeller = #"{"gyms":[{"id":"g-keller","name":"Keller","equipment":["dumbbell"],"equipment_detail":["dumbbells"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":true,"created_at":"2026-01-01T00:00:00.000Z"},{"id":"g-nord","name":"Studio Nord","equipment":["barbell"],"equipment_detail":["barbell"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":false,"created_at":"2026-01-01T00:00:00.000Z"}]}"#

private let noActiveGyms = #"{"gyms":[{"id":"g-keller","name":"Keller","equipment":["dumbbell"],"equipment_detail":["dumbbells"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":false,"created_at":"2026-01-01T00:00:00.000Z"},{"id":"g-nord","name":"Studio Nord","equipment":["barbell"],"equipment_detail":["barbell"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":false,"created_at":"2026-01-01T00:00:00.000Z"}]}"#

private let gymKeller = #"{"id":"g-keller","name":"Keller","equipment":["dumbbell"],"equipment_detail":["dumbbells"],"weights":[],"exercise_allow":[],"exercise_deny":[],"active":true,"created_at":"2026-01-01T00:00:00.000Z"}"#

private func summaryJSON(_ id: String, equipment: String, free: Bool, group: String = "chest") -> String {
    #"{"id":"\#(id)","user_id":null,"name":"\#(id)","muscle_group":"\#(group)","kind":"strength","video_url":null,"name_de":null,"image_count":0,"created_at":"2026-12-01T00:00:00.000Z","muscles":[{"muscle":"chest","role":"primary"}],"equipment":"\#(equipment)","equipment_free":\#(free ? "true" : "false"),"notes":null,"archived_at":null,"measure":"reps","display_name":"\#(id)"}"#
}

private func summary(_ id: String, equipment: String, free: Bool = false, group: String = "chest") throws -> ExerciseSummary {
    try MakarraJSON.decode(ExerciseSummary.self, from: Data(summaryJSON(id, equipment: equipment, free: free, group: group).utf8))
}

@MainActor
struct GymStoreTests {
    @Test func confirmedEditSurvivesFailedRefreshAndFailedSaveKeepsLastGym() async throws {
        let saving = Mutex(false)
        let saved = gymKeller.replacingOccurrences(of: "Keller", with: "Zuhause")
        let transport = GymTransport { request in
            if request.httpMethod == "GET", !saving.withLock({ $0 }) {
                return Reply(200, gymAfterKeller)
            }
            if request.httpMethod == "PATCH", !saving.withLock({ $0 }) {
                saving.withLock { $0 = true }
                return Reply(200, saved)
            }
            return Reply(500, #"{"error":{"code":"internal","message":"Offline"}}"#)
        }
        let app = login(transport)
        let store = app.gymStore
        await store.load(using: app)
        let gym = try #require(store.active)
        var draft = GymDraft(gym: gym)
        draft.name = "Zuhause"
        let success = await store.update(id: gym.id, draft, using: app)
        #expect(success == nil)
        #expect(store.active?.name == "Zuhause")
        #expect(store.gyms.count == 2)

        var next = GymDraft(gym: store.active)
        next.name = "Garage"
        let failure = await store.update(id: gym.id, next, using: app)
        #expect(failure != nil)
        #expect(store.active?.name == "Zuhause")
        #expect(next.name == "Garage")
    }

    @Test func resetWhileSavingDoesNotReloadTheOldAccount() async throws {
        let store = GymStore()
        let transport = GymTransport { request in
            if request.httpMethod == "PATCH" {
                await store.reset()
                return Reply(200, gymKeller)
            }
            return Reply(200, gymAfterKeller)
        }
        let app = login(transport)
        await store.load(using: app)
        let gym = try #require(store.active)
        var draft = GymDraft(gym: gym)
        draft.name = "Zuhause"
        _ = await store.update(id: gym.id, draft, using: app)
        #expect(store.phase == .loading)
        #expect(transport.requests.count == 2)
    }

    @Test func gymStoreDecodesTwoGymsAndSwitchesActive() async {
    let switched = Mutex(false)
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            return Reply(200, switched.withLock { $0 } ? gymAfterKeller : twoGyms)
        case ("PUT", "/api/gyms/g-keller/active"):
            switched.withLock { $0 = true }
            return Reply(200, gymKeller)
        default:
            return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    #expect(app.gymStore.active?.id == "g-nord")
    #expect(app.gymStore.filtersExercises)

    let result = await app.gymStore.activate(id: "g-keller", using: app)
    #expect(result == .success)
    #expect(app.gymStore.active?.id == "g-keller")
    #expect(app.gymStore.activeEquipment == [.dumbbell])
    #expect(transport.requests.contains { $0.httpMethod == "PUT" && $0.url?.path == "/api/gyms/g-keller/active" })
}

@Test func switchingToNoPreferenceUsesDeleteAndKeepsGyms() async {
    let cleared = Mutex(false)
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            return Reply(200, cleared.withLock { $0 } ? noActiveGyms : twoGyms)
        case ("DELETE", "/api/gyms/active"):
            cleared.withLock { $0 = true }
            return Reply(204, "")
        default:
            return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    let result = await app.gymStore.clearActive(using: app)
    #expect(result == .success)
    #expect(transport.requests.contains { $0.httpMethod == "DELETE" && $0.url?.path == "/api/gyms/active" })
    #expect(app.gymStore.gyms.count == 2)
    #expect(app.gymStore.active == nil)
    #expect(!app.gymStore.filtersExercises)
}

@Test func successThenReloadFailureReflectsConfirmedSelectionAndSignalsIt() async {
    let gets = Mutex(0)
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            let count = gets.withLock { value -> Int in
                value += 1
                return value
            }
            return count == 1 ? Reply(200, twoGyms) : Reply(500, #"{"error":{"code":"internal","message":"reload broke"}}"#)
        case ("PUT", "/api/gyms/g-keller/active"):
            return Reply(200, gymKeller)
        case ("DELETE", "/api/gyms/active"):
            return Reply(204, "")
        default:
            return Reply(500, #"{"error":{"code":"internal","message":"reload broke"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    #expect(app.gymStore.active?.id == "g-nord")

    // Only the first GET succeeds; the reload after PUT gets a 500 from the default branch.
    let switched = await app.gymStore.activate(id: "g-keller", using: app)
    if case .reloadFailed(let error) = switched {
        #expect(error == .server(message: "reload broke"))
    } else {
        Issue.record("expected reloadFailed, got \(switched)")
    }
    #expect(app.gymStore.active?.id == "g-keller")
    #expect(app.gymStore.gyms.first(where: \.active)?.id == "g-keller")

    let cleared = await app.gymStore.clearActive(using: app)
    if case .reloadFailed = cleared {} else { Issue.record("expected reloadFailed, got \(cleared)") }
    #expect(app.gymStore.active == nil)
    #expect(app.gymStore.gyms.count == 2)
}

@Test func failedSwitchKeepsPreviousGymAndSelection() async {
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            return Reply(200, twoGyms)
        case ("PUT", "/api/gyms/g-keller/active"):
            return Reply(500, #"{"error":{"code":"internal","message":"switch failed"}}"#)
        case ("DELETE", "/api/gyms/active"):
            return Reply(500, #"{"error":{"code":"internal","message":"clear failed"}}"#)
        default:
            return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)

    let put = await app.gymStore.activate(id: "g-keller", using: app)
    #expect(put == .failed(.server(message: "switch failed")))
    #expect(app.gymStore.active?.id == "g-nord")
    #expect(app.gymStore.gyms.first(where: { $0.id == "g-keller" })?.active == false)

    let delete = await app.gymStore.clearActive(using: app)
    #expect(delete == .failed(.server(message: "clear failed")))
    #expect(app.gymStore.active?.id == "g-nord")
    #expect(app.gymStore.gyms.count == 2)
}

@Test func staleGymReloadCannotOverwriteANewerSelection() async {
    let count = Mutex(0)
    let transport = GymTransport { request in
        guard request.url?.path == "/api/gyms" else { return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#) }
        let index = count.withLock { value -> Int in
            value += 1
            return value
        }
        if index == 1 { return Reply(200, noActiveGyms, delayMs: 250) }
        return Reply(200, twoGyms)
    }
    let app = login(transport)
    let store = app.gymStore
    let first = Task { await store.reload(using: app) }
    try? await Task.sleep(for: .milliseconds(30))
    let second = Task { await store.reload(using: app) }
    _ = await second.value
    _ = await first.value
    #expect(store.active?.id == "g-nord")
}

@Test func activeMembershipRanksButNeverHidesAndFallsBackOnFailure() async throws {
    let rows = [
        try summary("bench", equipment: "barbell"),
        try summary("bell", equipment: "dumbbell"),
        try summary("push-up", equipment: "bodyweight", free: true),
    ]
    let membership = #"{"exercises":[\#(summaryJSON("bench", equipment: "barbell", free: false)),\#(summaryJSON("push-up", equipment: "bodyweight", free: true))]}"#
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            return Reply(200, twoGyms)
        case ("GET", "/api/exercises"):
            if request.url?.query?.contains("gym=active") == true { return Reply(200, membership) }
            return Reply(500, #"{"error":{"code":"internal","message":"no membership"}}"#)
        default:
            return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    await app.gymStore.refreshActiveExercises(using: app)

    #expect(transport.requests.contains { $0.url?.path == "/api/exercises" && $0.url?.query?.contains("gym=active") == true })
    #expect(app.gymStore.activeExerciseIDs == ["bench", "push-up"])
    // Every row stays visible; unavailable ones move behind the available ones.
    #expect(app.gymStore.ranked(rows).map(\.id) == ["bench", "push-up", "bell"])
    #expect(app.gymStore.isAvailable(rows[0]))
    #expect(!app.gymStore.isAvailable(rows[1]))
    #expect(app.gymStore.isAvailable(rows[2]))

    // A failed membership request leaves all rows visible and falls back to the coarse equipment rank.
    let failing = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"): return Reply(200, twoGyms)
        default: return Reply(500, #"{"error":{"code":"internal","message":"no membership"}}"#)
        }
    }
    let offline = login(failing)
    await offline.gymStore.load(using: offline)
    await offline.gymStore.refreshActiveExercises(using: offline)
    #expect(offline.gymStore.rankingFailed)
    #expect(offline.gymStore.ranked(rows).map(\.id) == ["bench", "push-up", "bell"])
    #expect(offline.gymStore.ranked(rows).count == 3)
}

@Test func noGymLeavesEverythingUnrankedAndSearchUsable() async throws {
    let transport = GymTransport { request in
        if request.url?.path == "/api/gyms" { return Reply(200, #"{"gyms":[]}"#) }
        return Reply(500, #"{"error":{"code":"internal","message":"no"}}"#)
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    await app.gymStore.refreshActiveExercises(using: app)
    #expect(app.gymStore.active == nil)
    #expect(!app.gymStore.filtersExercises)
    #expect(!app.gymStore.rankingFailed)
    let rows = [try summary("bench", equipment: "barbell"), try summary("bell", equipment: "dumbbell")]
    #expect(app.gymStore.ranked(rows).map(\.id) == ["bench", "bell"])
    #expect(app.gymStore.isAvailable(rows[0]))
}

@Test func clearingPreferenceInStoreDropsRankingWithoutHidingRows() async throws {
    let cleared = Mutex(false)
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            return Reply(200, cleared.withLock { $0 } ? noActiveGyms : twoGyms)
        case ("DELETE", "/api/gyms/active"):
            cleared.withLock { $0 = true }
            return Reply(204, "")
        case ("GET", "/api/exercises"):
            return Reply(200, #"{"exercises":[]}"#)
        default:
            return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    await app.gymStore.refreshActiveExercises(using: app)
    let rows = [try summary("bench", equipment: "barbell"), try summary("bell", equipment: "dumbbell")]
    #expect(app.gymStore.ranked(rows).map(\.id) == ["bench", "bell"])

    // Reload after DELETE returns the list without an active row; no gym means no gym ranking.
    _ = await app.gymStore.clearActive(using: app)
    #expect(app.gymStore.active == nil)
    #expect(app.gymStore.ranked(rows).map(\.id) == ["bench", "bell"])
    #expect(app.gymStore.activeExerciseIDs == nil)
}
@Test func catalogEquipmentFreeSupportOnlyWhenSummariesCarryTheField() async {
    let newList = #"{"exercises":[\#(summaryJSON("push-up", equipment: "bodyweight", free: true))]}"#
    let oldList = #"{"exercises":[\#(ownExerciseJSON(id: "o-1", name: "Alt", extra: ""))]}"#
    let newTransport = GymTransport { _ in Reply(200, newList) }
    let newApp = login(newTransport)
    await newApp.exerciseCatalog.load(using: newApp)
    #expect(newApp.exerciseCatalog.supportsEquipmentFree)
    #expect(newApp.exerciseCatalog.exercise(id: "push-up")?.equipmentFree == true)

    let oldTransport = GymTransport { _ in Reply(200, oldList) }
    let oldApp = login(oldTransport)
    #expect(!oldApp.exerciseCatalog.isLoaded)
    #expect(!oldApp.exerciseCatalog.supportsEquipmentFree)
    await oldApp.exerciseCatalog.load(using: oldApp)
    #expect(oldApp.exerciseCatalog.isLoaded)
    #expect(!oldApp.exerciseCatalog.supportsEquipmentFree)
    #expect(oldApp.exerciseCatalog.exercise(id: "o-1")?.equipmentFree == nil)
}

@Test func staleMembershipResponseDoesNotReplaceANewerGymRanking() async {
    let count = Mutex(0)
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            return Reply(200, twoGyms)
        case ("GET", "/api/exercises"):
            let index = count.withLock { value -> Int in
                value += 1
                return value
            }
            if index == 1 {
                return Reply(200, #"{"exercises":[\#(summaryJSON("bench", equipment: "barbell", free: false))]}"#, delayMs: 250)
            }
            return Reply(200, #"{"exercises":[\#(summaryJSON("bell", equipment: "dumbbell", free: false))]}"#)
        default:
            return Reply(404, #"{"error":{"code":"not_found","message":"x"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    let store = app.gymStore
    let first = Task { await store.refreshActiveExercises(using: app) }
    try? await Task.sleep(for: .milliseconds(30))
    let second = Task { await store.refreshActiveExercises(using: app) }
    _ = await second.value
    _ = await first.value
    #expect(store.activeExerciseIDs == ["bell"])
}

@Test func clearingPreferenceAfterReloadFailureStillEndsUnranked() async throws {
    let gets = Mutex(0)
    let transport = GymTransport { request in
        switch (request.httpMethod, request.url?.path) {
        case ("GET", "/api/gyms"):
            let count = gets.withLock { value -> Int in
                value += 1
                return value
            }
            return count == 1 ? Reply(200, twoGyms) : Reply(500, #"{"error":{"code":"internal","message":"reload failed"}}"#)
        case ("DELETE", "/api/gyms/active"):
            return Reply(204, "")
        default:
            return Reply(500, #"{"error":{"code":"internal","message":"reload failed"}}"#)
        }
    }
    let app = login(transport)
    await app.gymStore.load(using: app)
    #expect(app.gymStore.active?.id == "g-nord")
    let result = await app.gymStore.clearActive(using: app)
    if case .reloadFailed(let error) = result {
        #expect(error == .server(message: "reload failed"))
    } else {
        Issue.record("expected reloadFailed, got \(result)")
    }
    #expect(app.gymStore.active == nil)
    #expect(app.gymStore.gyms.count == 2)
    #expect(!app.gymStore.filtersExercises)
    let rows = [try summary("bench", equipment: "barbell"), try summary("bell", equipment: "dumbbell")]
    #expect(app.gymStore.ranked(rows).map(\.id) == ["bench", "bell"])
}
}
