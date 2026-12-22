import Foundation
import Testing
@testable import Makarra

struct FirstRunTests {
    @Test func frequencyMapsToTheWeeklyTarget() {
        #expect(ProgramAnswers.Frequency.allCases.map(\.weeklyTarget) == [1, 2, 3, 4, 5])
        #expect(ProgramAnswers().frequency.weeklyTarget == 2)
    }

    @Test func answersPickTheLiveLowFrequencyPlans() {
        #expect(ProgramSuggestion.bestID(ProgramAnswers(frequency: .one, experience: .new, equipment: .gym)) == "ganzkoerper-einsteiger-1")
        #expect(ProgramSuggestion.bestID(ProgramAnswers()) == "ganzkoerper-einsteiger-2")
        #expect(ProgramSuggestion.bestID(ProgramAnswers(frequency: .one, experience: .overAYear, equipment: .dumbbells)) == "kurzhantel-ganzkoerper-1")
        #expect(ProgramSuggestion.bestID(ProgramAnswers(frequency: .two, experience: .new, equipment: .dumbbells)) == "kurzhantel-ganzkoerper-2")
    }

    @Test func activityIsFreshOnlyWithoutSessionsAndRuns() {
        #expect(AccountActivity(sessions: 0, currentRun: false, pastRuns: 0) == .fresh)
        #expect(AccountActivity(sessions: 1, currentRun: false, pastRuns: 0) == .active)
        #expect(AccountActivity(sessions: 0, currentRun: true, pastRuns: 0) == .active)
        #expect(AccountActivity(sessions: 0, currentRun: false, pastRuns: 2) == .active)
        #expect(AccountActivity(sessions: nil, currentRun: false, pastRuns: 0) == .unknown)
        #expect(AccountActivity(sessions: 0, currentRun: nil, pastRuns: 0) == .unknown)
    }

    @Test func showsOnlyToAnUnseenFreshAccount() {
        #expect(FirstRunRule.shouldShow(seen: false, activity: .fresh))
        #expect(!FirstRunRule.shouldShow(seen: true, activity: .fresh))
        #expect(!FirstRunRule.shouldShow(seen: false, activity: .active))
        #expect(!FirstRunRule.shouldShow(seen: false, activity: .unknown))
    }

    @Test func seenIsPerAccount() throws {
        let suite = "FirstRunTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let store = FirstRunSeenStore(defaults: defaults)
        store.markSeen(userID: "u-1")
        #expect(store.isSeen(userID: "u-1"))
        #expect(!store.isSeen(userID: "u-2"))
    }

    @Test func onlyHealthCannotBeSkipped() {
        #expect(FirstRunStep.allCases.filter { !$0.isSkippable } == [.health])
        #expect(FirstRunStep.allCases.map(\.rawValue) == [1, 2, 3, 4, 5, 6])
    }

    @Test func requestTimeoutReturnsWhenTheOperationCompletes() async {
        #expect(await TaskTimeout.completed(timeout: .seconds(5)) {})
        #expect(!(await TaskTimeout.completed(timeout: .seconds(5)) { throw CancellationError() }))
    }

    @Test func requestTimeoutGivesUpOnAnOperationThatNeverCallsBack() async {
        let clock = ContinuousClock()
        let started = clock.now
        let completed = await TaskTimeout.completed(timeout: .milliseconds(80)) {
            try await Task.sleep(for: .seconds(60))
        }
        #expect(!completed)
        #expect(clock.now - started < .seconds(5))
    }

    @Test func requestTimeoutPassesOnAValueAndThrowsOnTimeout() async throws {
        let value = try await TaskTimeout.value(timeout: .seconds(5)) { "Makarra" }
        #expect(value == "Makarra")
        await #expect(throws: TaskTimeout.TimedOut.self) {
            try await TaskTimeout.value(timeout: .milliseconds(80)) {
                try await Task.sleep(for: .seconds(60))
                return "late"
            }
        }
    }
}

private final class HangVault: TokenVault, @unchecked Sendable {
    func token() throws(TokenStoreError) -> String? { "ft_" + String(repeating: "h", count: 43) }
    func save(_ token: String) throws(TokenStoreError) {}
    func delete() throws(TokenStoreError) {}
}

private struct NoTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) { throw URLError(.cannotConnectToHost) }
}

/// A Health store whose authorization answer the test controls: never, late, or at once.
private final class ControlledHealth: HealthStore, @unchecked Sendable {
    enum Answer { case never, now(Bool), later }
    private let lock = NSLock()
    private var waiter: CheckedContinuation<Bool, Never>?
    private var _requests: [Set<HealthScope>] = []
    private var _status: [HealthScope: HealthWriteStatus] = [:]
    let answer: Answer

    init(_ answer: Answer, allowed: Set<HealthScope> = []) {
        self.answer = answer
        for scope in allowed { _status[scope] = .allowed }
    }

    var requests: [Set<HealthScope>] { lock.withLock { _requests } }
    var isAvailable: Bool { true }

    func requestAccess(_ scope: HealthScope) async -> Bool { await requestAccess([scope]) }

    func requestAccess(_ scopes: Set<HealthScope>) async -> Bool {
        lock.withLock { _requests.append(scopes) }
        switch answer {
        case let .now(value): return value
        case .never, .later:
            return await withCheckedContinuation { continuation in lock.withLock { waiter = continuation } }
        }
    }

    /// Delivers the late answer; `never` stores keep their waiter forever.
    func answerLate(_ value: Bool) {
        lock.withLock {
            defer { waiter = nil }
            return waiter
        }?.resume(returning: value)
    }

    var waiting: Bool { lock.withLock { waiter != nil } }

    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { lock.withLock { _status[scope] ?? .notAsked } }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> { HealthBatch(items: [], anchor: Data()) }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}
    func saveWeight(kg: Double, at date: Date) async throws {}
}

@MainActor
@Suite("Onboarding Health step never hangs")
struct FirstRunHealthHangTests {
    private func make(_ health: ControlledHealth, grace: Duration = .seconds(30)) throws -> (FirstRunModel, HealthSync, () -> Void) {
        let suite = "FirstRunHealthHang.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        let app = LoginState(vault: HangVault()) { tokens in APIClient(transport: NoTransport(), tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults)
        let model = FirstRunModel(app: app, healthSync: sync, defaults: defaults, activeGrace: grace)
        model.step = .health
        return (model, sync, { defaults.removePersistentDomain(forName: suite) })
    }

    private func waitUntil(_ condition: () -> Bool) async {
        for _ in 0..<200 where !condition() { try? await Task.sleep(for: .milliseconds(10)) }
    }

    @Test func bothScopesGoToOneSheet() async throws {
        let health = ControlledHealth(.now(true))
        let (model, sync, cleanup) = try make(health)
        defer { cleanup() }
        await model.requestHealth()
        #expect(health.requests == [Set(HealthScope.allCases)])
        #expect(model.health == .returned)
        #expect(sync.isConnected(.workouts) && sync.isConnected(.bodyMass))
    }

    @Test func aLostCallbackCanBeSkipped() async throws {
        let health = ControlledHealth(.never)
        let (model, sync, cleanup) = try make(health)
        defer { cleanup() }
        let request = Task { await model.requestHealth() }
        await waitUntil { health.waiting }
        #expect(model.health == .running)
        model.declineHealth()
        #expect(model.step == .planChoice)
        #expect(model.health != .running)
        #expect(!sync.isConnected(.workouts) && !sync.isConnected(.bodyMass))
        request.cancel()
    }

    @Test func aLostCallbackEndsAfterTheAppIsActiveAgain() async throws {
        let health = ControlledHealth(.never)
        let (model, sync, cleanup) = try make(health, grace: .milliseconds(50))
        defer { cleanup() }
        let request = Task { await model.requestHealth() }
        await waitUntil { health.waiting }
        model.appBecameActive()
        await waitUntil { model.health != .running }
        #expect(model.health == .failed)
        #expect(!sync.isConnected(.workouts))
        request.cancel()
    }

    @Test func aLostCallbackAfterAllowCountsAsConnected() async throws {
        let health = ControlledHealth(.never, allowed: Set(HealthScope.allCases))
        let (model, sync, cleanup) = try make(health, grace: .milliseconds(50))
        defer { cleanup() }
        let request = Task { await model.requestHealth() }
        await waitUntil { health.waiting }
        model.appBecameActive()
        await waitUntil { model.health != .running }
        #expect(model.health == .returned)
        #expect(sync.isConnected(.workouts) && sync.isConnected(.bodyMass))
        request.cancel()
    }

    @Test func aLateAnswerAfterSkipIsDropped() async throws {
        let health = ControlledHealth(.later)
        let (model, sync, cleanup) = try make(health)
        defer { cleanup() }
        let request = Task { await model.requestHealth() }
        await waitUntil { health.waiting }
        model.declineHealth()
        health.answerLate(true)
        await request.value
        #expect(model.step == .planChoice)
        #expect(model.health == .failed)
        #expect(!sync.isConnected(.workouts) && !sync.isConnected(.bodyMass))
    }

    @Test func onlyOneAllowedTypeAfterALostCallbackRollsBack() async throws {
        let health = ControlledHealth(.never, allowed: [.workouts])
        let (model, sync, cleanup) = try make(health, grace: .milliseconds(50))
        defer { cleanup() }
        let request = Task { await model.requestHealth() }
        await waitUntil { health.waiting }
        model.appBecameActive()
        await waitUntil { model.health != .running }
        #expect(model.health == .failed)
        #expect(!sync.isConnected(.workouts) && !sync.isConnected(.bodyMass))
        request.cancel()
    }
}
