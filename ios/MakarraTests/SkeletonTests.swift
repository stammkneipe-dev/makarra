import Foundation
import Testing
@testable import Makarra

/// The 250 ms skeleton rule, and the cold-load flag that keeps loaded content on screen.
@Suite("Skeleton loading")
struct SkeletonTests {
    @Test @MainActor func waitsTwoHundredFiftyMillisecondsThenShows() async {
        let delay = SkeletonDelay()
        await delay.wait(isLoading: true, sleep: { duration in
            #expect(duration == .milliseconds(250))
        })
        #expect(delay.shown)
    }

    @Test @MainActor func aLoadThatFinishesFirstNeverFlashes() async {
        let delay = SkeletonDelay()
        await delay.wait(isLoading: false, sleep: { _ in })
        #expect(!delay.shown)
    }

    @Test @MainActor func aCancelledWaitStaysHidden() async {
        let delay = SkeletonDelay()
        await delay.wait(isLoading: true, sleep: { _ in throw CancellationError() })
        #expect(!delay.shown)
    }

    /// A cold load shows the skeleton; a refresh keeps the loaded week and does not.
    @Test @MainActor func refreshKeepsTheLoadedWeek() async throws {
        let gate = Gate()
        let transport = GatedTransport(gate: gate, body: Fixture.weeks)
        let vault = MemoryVault()
        let app = LoginState(vault: vault) { tokens in APIClient(transport: transport, tokens: tokens) }
        let model = KraftStatsModel(app: app)

        let cold = Task { await model.load() }
        await gate.waitForRequests(1)
        #expect(model.isLoading)
        await gate.open()
        await cold.value
        #expect(!model.isLoading)
        #expect(model.weeks != nil)

        let before = await gate.requests
        await gate.close()
        let refresh = Task { await model.load() }
        await gate.waitForRequests(before + 1)
        #expect(!model.isLoading)
        #expect(model.weeks != nil)
        await gate.open()
        await refresh.value
    }

    /// A loaded empty answer is real content, never a skeleton.
    @Test @MainActor func anEmptyLoadedAnswerIsNotASkeleton() async {
        let transport = StaticTransport(body: #"{"target":3,"weeks":[]}"#)
        let app = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        let model = KraftStatsModel(app: app)
        await model.load()
        #expect(!model.isLoading)
        #expect(model.weeks != nil)
    }

    /// A failed first load ends the skeleton and leaves the error to the screen.
    @Test @MainActor func aFailedLoadIsNotASkeleton() async {
        let app = LoginState(vault: MemoryVault()) { tokens in APIClient(transport: FailingTransport(), tokens: tokens) }
        let model = KraftStatsModel(app: app)
        await model.load()
        #expect(!model.isLoading)
        #expect(model.weeks == nil)
    }

    /// Paging a week or refreshing keeps the plans on screen: the phase stays loaded, so no
    /// skeleton replaces the cache answer.
    @Test @MainActor func aRefreshKeepsTheWeekPlans() async throws {
        let gate = Gate()
        let plans = try MakarraJSON.decode(PlanList.self, from: Data(skeletonPlansJSON.utf8)).plans
        let model = PlanWeekModel(week: PlanWeek(start: try #require(CalendarDate("2026-12-14")))) { _, _ in
            await gate.wait()
            return plans
        }
        let first = Task { await model.load() }
        await gate.waitForRequests(1)
        await gate.open()
        await first.value
        #expect(model.phase == .loaded)
        #expect(model.plans.count == 1)

        await gate.close()
        let refresh = Task { await model.load() }
        await gate.waitForRequests(2)
        #expect(model.phase == .loaded)
        #expect(model.plans.count == 1)
        await gate.open()
        await refresh.value
    }
}

private let skeletonPlansJSON = #"""
{"plans":[{"id":"p1","client_request_id":null,"planned_on":"2026-12-14","title":"Ganzkörper A","notes":null,
 "status":"planned","session_id":null,
 "exercises":[{"id":"e1","exercise_id":"bench","exercise_name":"Bench Press","exercise_name_de":null,"position":1,"notes":null,
  "sets":[{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"rest_seconds":120,"duration_s":null,"distance_m":null,"level":null}]}],
 "created_at":"2026-12-01T20:00:00.000Z","updated_at":"2026-12-01T20:00:00.000Z"}]}
"""#

private struct StaticTransport: HTTPTransport {
    let body: String

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let response = HTTPURLResponse(url: request.url ?? URL(fileURLWithPath: "/"), statusCode: 200, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

private struct FailingTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        throw URLError(.notConnectedToInternet)
    }
}

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String? = "ft_" + String(repeating: "a", count: 43)
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// Holds every request until the test opens it, so a load can be observed mid-flight.
private actor Gate {
    private var isOpen = false
    private(set) var requests = 0
    private var waiters: [CheckedContinuation<Void, Never>] = []
    private var requestWaiters: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        requests += 1
        for waiter in requestWaiters { waiter.resume() }
        requestWaiters = []
        guard !isOpen else { return }
        await withCheckedContinuation { waiters.append($0) }
    }

    func waitForRequests(_ count: Int) async {
        while requests < count {
            await withCheckedContinuation { requestWaiters.append($0) }
        }
    }

    func open() {
        isOpen = true
        for waiter in waiters { waiter.resume() }
        waiters = []
    }

    func close() { isOpen = false }
}

private struct GatedTransport: HTTPTransport {
    let gate: Gate
    let body: String

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        await gate.wait()
        let response = HTTPURLResponse(url: request.url ?? URL(fileURLWithPath: "/"), statusCode: 200, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}
