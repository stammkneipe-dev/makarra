import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "s", count: 43)
private let otherToken = "ft_" + String(repeating: "t", count: 43)
private let connectedAt = Date(timeIntervalSince1970: 1_796_000_000)
private let weighInJSON = #"{"id":"bw1","measured_on":"2026-11-29","weight_kg":78.4,"notes":null,"created_at":"2026-11-29T07:00:00.000Z"}"#
private let profileJSON = #"{"display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let profileWithIDJSON = #"{"id":"u1","display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let profileOtherIDJSON = #"{"id":"u2","display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let ride = HealthRide(
    id: UUID(uuidString: "6A3F1C2E-0000-4000-8000-000000000011") ?? UUID(),
    start: connectedAt.addingTimeInterval(-7200),
    end: connectedAt.addingTimeInterval(-7200 + 50 * 60),
    duration: 20 * 60,
    distanceKm: 10,
    kcal: 400,
    sourceName: "Bike",
    fromThisApp: false
)

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String?
    init(_ stored: String?) { self.stored = stored }
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private final class BodyTransport: HTTPTransport, @unchecked Sendable {
    var replies: [(Int, String)]
    var calls: [String] = []
    var bodies: [[String: Any]] = []
    private let lock = NSLock()

    init(_ replies: [(Int, String)] = []) { self.replies = replies }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let reply = lock.withLock { () -> (Int, String)? in
            calls.append("\(request.httpMethod ?? "") \(request.url?.path ?? "")")
            if let data = request.httpBody, let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
                bodies.append(object)
            }
            return replies.isEmpty ? nil : replies.removeFirst()
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

private final class HealthFake: HealthStore, @unchecked Sendable {
    var isAvailable: Bool { true }
    var asks: [HealthScope: Bool] = [.workouts: true, .bodyMass: true]
    var ridesHandler: @Sendable () async throws -> HealthBatch<HealthRide> = { HealthBatch(items: [], anchor: Data("a".utf8)) }
    var weightsHandler: @Sendable () async throws -> HealthBatch<HealthWeight> = { HealthBatch(items: [], anchor: Data("a".utf8)) }
    var anchors: [Data?] = []
    var saves = 0
    private let lock = NSLock()

    func requestAccess(_ scope: HealthScope) async -> Bool { asks[scope] ?? true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .allowed }
    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> {
        lock.withLock { anchors.append(anchor) }
        return try await ridesHandler()
    }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> {
        HealthBatch(items: [], anchor: Data("a".utf8))
    }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> {
        lock.withLock { anchors.append(anchor) }
        return try await weightsHandler()
    }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws { saves += 1 }
    func saveWeight(kg: Double, at date: Date) async throws { saves += 1 }
}

private final class SuspendedHealth: HealthStore, @unchecked Sendable {
    var isAvailable: Bool { true }
    private let lock = NSLock()
    private var started = false
    private var startWaiter: CheckedContinuation<Void, Never>?
    private var releaseWaiter: CheckedContinuation<Void, Never>?

    func requestAccess(_ scope: HealthScope) async -> Bool { true }
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus { .notAsked }
    func swims(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthSwim> { HealthBatch(items: [], anchor: Data()) }
    func weights(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthWeight> { HealthBatch(items: [], anchor: Data()) }
    func saveStrength(start: Date, end: Date, syncIdentifier: String) async throws {}
    func saveWeight(kg: Double, at date: Date) async throws {}

    func rides(since: Date, after anchor: Data?) async throws -> HealthBatch<HealthRide> {
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            let resumeStart = lock.withLock { () -> CheckedContinuation<Void, Never>? in
                started = true
                let waiter = startWaiter
                startWaiter = nil
                return waiter
            }
            resumeStart?.resume()
            lock.withLock { releaseWaiter = continuation }
        }
        return HealthBatch(items: [ride], anchor: Data("a1".utf8))
    }

    func waitStarted() async {
        if lock.withLock({ started }) { return }
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            if lock.withLock({ started }) {
                continuation.resume()
            } else {
                startWaiter = continuation
            }
        }
    }

    func releaseQuery() {
        let waiter = lock.withLock { () -> CheckedContinuation<Void, Never>? in
            let current = releaseWaiter
            releaseWaiter = nil
            return current
        }
        waiter?.resume()
    }
}

private final class SwitchTransport: HTTPTransport, @unchecked Sendable {
    var patching = false
    var patchFails = true
    /// When set, `GET /api/program-runs/current` answers an active run with this many days per week.
    var currentRunSessionsPerWeek: Int?
    /// The `weekly_strength_target` of the last PATCH body, so a test can assert the sync.
    var patchedTarget: Int?

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let method = request.httpMethod ?? "GET"
        let path = request.url?.path ?? ""
        if method == "PATCH", path == "/api/profile",
           let body = request.httpBody,
           let object = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
           let target = object["weekly_strength_target"] as? Int {
            patchedTarget = target
        }
        let currentRun: String =
            if let n = currentRunSessionsPerWeek {
                #"{"run":{"id":"r1","client_request_id":null,"program_id":null,"title":"Ganzkörper","status":"active","weekdays":[1,3,5,7],"progressive":true,"sessions_per_week":\#(n),"weeks":8,"deload_week":null,"sessions_done":0,"sessions_total":32,"started_on":"2026-12-08","finished_on":null,"next":null,"workouts":[],"exercises":[],"summary":null,"created_at":"2026-12-01T00:00:00.000Z","updated_at":"2026-12-01T00:00:00.000Z"}}"#
            } else {
                #"{"run":null}"#
            }
        let (status, body): (Int, String) = switch (method, path) {
        case ("GET", "/api/profile"):
            (200, profileJSON)
        case ("PATCH", "/api/profile"):
            patchFails ? (500, #"{"error":{"code":"internal","message":"down"}}"#) : (200, #"{"display_name":"henry","height_cm":null,"weekly_strength_target":2,"latest_bodyweight":null}"#)
        case ("GET", "/api/export"):
            (200, #"{"user":{"id":"u1","email":"a@example.com","created_at":"2026-01-01T00:00:00.000Z"}}"#)
        case ("GET", "/api/sessions"):
            (200, #"{"sessions":[]}"#)
        case ("GET", "/api/program-runs"):
            (200, #"{"runs":[]}"#)
        case ("GET", "/api/program-runs/current"):
            (200, currentRun)
        case ("GET", "/api/programs"):
            (200, #"{"programs":[]}"#)
        default:
            (404, #"{"error":{"code":"not_found","message":"no"}}"#)
        }
        guard let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.badURL) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func defaults(_ suite: String) throws -> UserDefaults {
    let defaults = try #require(UserDefaults(suiteName: suite))
    defaults.removePersistentDomain(forName: suite)
    return defaults
}

@MainActor
@Suite("Health account boundary and history")
struct HealthAccountBoundaryTests {
    @Test func anotherAccountIsNotConnectedAndImportsNothing() async throws {
        let suite = "w3-health-account"
        let defaults = try defaults(suite)
        let health = HealthFake()
        health.ridesHandler = { HealthBatch(items: [ride], anchor: Data("a".utf8)) }
        let transport = BodyTransport([])
        let vault = MemoryVault(validToken)
        let a = LoginState(vault: vault) { tokens in APIClient(transport: transport, tokens: tokens) }
        let syncA = HealthSync(app: a, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncA.connect(.workouts))
        #expect(syncA.isConnected(.workouts))

        // A signs out and B signs in on the same phone.
        try vault.delete()
        let bVault = MemoryVault(otherToken)
        let b = LoginState(vault: bVault) { tokens in APIClient(transport: transport, tokens: tokens) }
        let syncB = HealthSync(app: b, store: health, defaults: defaults, now: { connectedAt })
        #expect(!syncB.isConnected(.workouts))
        #expect(try await syncB.importRides() == 0)
        #expect(transport.calls.isEmpty)
    }

    @Test func healthConsentIsMigratedFromTheTokenScopeToTheStableID() async throws {
        let suite = "w3-health-migrate"
        let defaults = try defaults(suite)
        let health = HealthFake()
        let transport = BodyTransport([(200, profileWithIDJSON)])
        let vault = MemoryVault(validToken)
        let app = LoginState(vault: vault, defaults: defaults) { tokens in APIClient(transport: transport, tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        #expect(await sync.connect(.workouts))
        let legacy = try #require(app.legacyAccountIdentity)
        #expect(defaults.string(forKey: HealthScope.workouts.ownerKey) == legacy)
        let highWater = try JSONSerialization.data(withJSONObject: ["owner": legacy, "days": ["2026-11-29": 1_796_000_000.0]])
        defaults.set(highWater, forKey: "health.bodyMass.dayHighWater")

        // The profile now carries the server id: the same consent stays, restamped.
        #expect(await app.signIn(pasted: validToken) == nil)
        #expect(sync.isConnected(.workouts))
        #expect(defaults.string(forKey: HealthScope.workouts.ownerKey) == "u1")
        let stored = try JSONSerialization.jsonObject(with: try #require(defaults.data(forKey: "health.bodyMass.dayHighWater"))) as? [String: Any]
        #expect(stored?["owner"] as? String == "u1")
    }

    @Test func signingInAgainToTheSameAccountKeepsHealthConnected() async throws {
        let suite = "w3-health-reconnect"
        let defaults = try defaults(suite)
        let health = HealthFake()
        let vault = MemoryVault(validToken)
        let a = LoginState(vault: vault, defaults: defaults) { tokens in APIClient(transport: BodyTransport([(200, profileWithIDJSON)]), tokens: tokens) }
        #expect(await a.signIn(pasted: validToken) == nil)
        let syncA = HealthSync(app: a, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncA.connect(.workouts))

        // A fresh token for the same account is the same owner.
        let b = LoginState(vault: MemoryVault(otherToken), defaults: defaults) { tokens in
            APIClient(transport: BodyTransport([(200, profileWithIDJSON)]), tokens: tokens)
        }
        #expect(await b.signIn(pasted: otherToken) == nil)
        let syncB = HealthSync(app: b, store: health, defaults: defaults, now: { connectedAt })
        #expect(syncB.isConnected(.workouts))
    }

    @Test func anotherAccountWithAStableIDIsNotConnected() async throws {
        let suite = "w3-health-other-id"
        let defaults = try defaults(suite)
        let health = HealthFake()
        let vault = MemoryVault(validToken)
        let a = LoginState(vault: vault, defaults: defaults) { tokens in APIClient(transport: BodyTransport([(200, profileWithIDJSON)]), tokens: tokens) }
        #expect(await a.signIn(pasted: validToken) == nil)
        let syncA = HealthSync(app: a, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncA.connect(.workouts))

        let b = LoginState(vault: MemoryVault(otherToken), defaults: defaults) { tokens in
            APIClient(transport: BodyTransport([(200, profileOtherIDJSON)]), tokens: tokens)
        }
        #expect(await b.signIn(pasted: otherToken) == nil)
        let syncB = HealthSync(app: b, store: health, defaults: defaults, now: { connectedAt })
        #expect(!syncB.isConnected(.workouts))
        #expect(try await syncB.importRides() == 0)
    }

    @Test func connectForANewAccountClearsTheAnchorsAndOwner() async throws {
        let suite = "w3-health-account-connect"
        let defaults = try defaults(suite)
        let health = HealthFake()
        let transport = BodyTransport([])
        let vault = MemoryVault(validToken)
        let a = LoginState(vault: vault) { tokens in APIClient(transport: transport, tokens: tokens) }
        let syncA = HealthSync(app: a, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncA.connect(.workouts))
        defaults.set(Data("a-anchor".utf8), forKey: HealthScope.workouts.anchorKey)
        try vault.delete()
        let b = LoginState(vault: MemoryVault(otherToken)) { tokens in APIClient(transport: transport, tokens: tokens) }
        let syncB = HealthSync(app: b, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncB.connect(.workouts))
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == nil)
        #expect(syncB.isConnected(.workouts))
    }

    @Test func aConnectForTheNextAccountInvalidatesAnImportInFlight() async throws {
        let suite = "w3-health-inflight-account"
        let defaults = try defaults(suite)
        let health = SuspendedHealth()
        let transport = BodyTransport([])
        let vault = MemoryVault(validToken)
        let a = LoginState(vault: vault) { tokens in APIClient(transport: transport, tokens: tokens) }
        let syncA = HealthSync(app: a, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncA.connect(.workouts))
        let importTask = Task { try await syncA.importRides() }
        await health.waitStarted()
        let b = LoginState(vault: MemoryVault(otherToken)) { tokens in APIClient(transport: transport, tokens: tokens) }
        let syncB = HealthSync(app: b, store: health, defaults: defaults, now: { connectedAt })
        #expect(await syncB.connect(.workouts))
        health.releaseQuery()
        let posted = try await importTask.value
        #expect(posted == 0)
        #expect(transport.calls.isEmpty)
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == nil)
    }

    @Test func disconnectStopsAnImportInFlight() async throws {
        let suite = "w3-health-inflight-disconnect"
        let defaults = try defaults(suite)
        let health = SuspendedHealth()
        let transport = BodyTransport([])
        let app = LoginState(vault: MemoryVault(validToken)) { tokens in APIClient(transport: transport, tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        #expect(await sync.connect(.workouts))
        let importTask = Task { try await sync.importRides() }
        await health.waitStarted()
        // The disconnect can come from another screen's HealthSync instance.
        let other = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        other.disconnect(.workouts)
        health.releaseQuery()
        #expect(try await importTask.value == 0)
        #expect(transport.calls.isEmpty)
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == nil)
    }

    @Test func anOlderReadingOfTheSameDayDoesNotOverwriteTheNewerOne() async throws {
        let suite = "w3-health-highwater"
        let defaults = try defaults(suite)
        let health = HealthFake()
        let newer = HealthWeight(id: UUID(), measuredAt: connectedAt.addingTimeInterval(-7200), kg: 80.0, fromThisApp: false)
        let older = HealthWeight(id: UUID(), measuredAt: connectedAt.addingTimeInterval(-10_800), kg: 75.0, fromThisApp: false)
        health.weightsHandler = { HealthBatch(items: [newer], anchor: Data("a1".utf8)) }
        let transport = BodyTransport([(201, weighInJSON)])
        let app = LoginState(vault: MemoryVault(validToken)) { tokens in APIClient(transport: transport, tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        #expect(await sync.connect(.bodyMass))
        #expect(try await sync.importWeights() == 1)
        #expect(transport.bodies.count == 1)
        #expect(transport.bodies.first?["weight_kg"] as? Double == 80.0)

        health.weightsHandler = { HealthBatch(items: [older], anchor: Data("a2".utf8)) }
        #expect(try await sync.importWeights() == 0)
        #expect(transport.bodies.count == 1)
    }

    @Test func anInvalidStoredAnchorIsReseededAndReadAgain() async throws {
        let suite = "w3-health-anchor"
        let defaults = try defaults(suite)
        let health = HealthFake()
        let attempts = Counter()
        health.ridesHandler = {
            if attempts.next() == 1 { throw HealthStoreError.invalidAnchor }
            return HealthBatch(items: [], anchor: Data("a2".utf8))
        }
        let app = LoginState(vault: MemoryVault(validToken)) { tokens in APIClient(transport: BodyTransport([]), tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        #expect(await sync.connect(.workouts))
        defaults.set(Data("broken".utf8), forKey: HealthScope.workouts.anchorKey)
        #expect(try await sync.importRides() == 0)
        #expect(health.anchors == [Data("broken".utf8), nil])
        #expect(defaults.data(forKey: HealthScope.workouts.anchorKey) == Data("a2".utf8))
        #expect(sync.lastFailure == nil)
    }

    @Test func aPersistentReadFailureIsExposedInsteadOfSilentZero() async throws {
        let suite = "w3-health-failure"
        let defaults = try defaults(suite)
        let health = HealthFake()
        health.ridesHandler = { throw HealthStoreError.invalidAnchor }
        let app = LoginState(vault: MemoryVault(validToken)) { tokens in APIClient(transport: BodyTransport([]), tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        #expect(await sync.connect(.workouts))
        #expect(try await sync.importRides() == 0)
        #expect(sync.lastFailure == .read)
    }

    @Test func pausedRideUsesTheActiveDuration() throws {
        let body = try #require(HealthSync.workout(ride))
        guard case .bike(_, _, _, let durationMin, _, _) = body else {
            Issue.record("expected a bike workout")
            return
        }
        #expect(durationMin == 20)
    }

    @Test func pausedSwimUsesTheActiveDuration() throws {
        let swim = HealthSwim(
            id: UUID(), start: connectedAt.addingTimeInterval(-7200), end: connectedAt.addingTimeInterval(-7200 + 3000),
            duration: 1500, distanceM: 1500, kcal: 300, lapLengthM: 25, location: .pool, sourceName: "Watch", fromThisApp: false
        )
        let body = try #require(HealthSync.workout(swim))
        guard case .swim(_, _, _, let durationMin, _, _, _) = body else {
            Issue.record("expected a swim workout")
            return
        }
        #expect(durationMin == 25)
    }
}

private final class Counter: @unchecked Sendable {
    private let lock = NSLock()
    private var value = 0
    func next() -> Int {
        lock.withLock {
            value += 1
            return value
        }
    }
}

@MainActor
@Suite("Onboarding Health and weekly goal outcomes")
struct FirstRunOutcomeTests {
    @Test func aDeclinedSecondHealthScopeRollsBackTheFirst() async throws {
        let suite = "w3-firstrun-health"
        let defaults = try defaults(suite)
        let health = HealthFake()
        health.asks = [.workouts: true, .bodyMass: false]
        let app = LoginState(vault: MemoryVault(validToken)) { tokens in APIClient(transport: BodyTransport([]), tokens: tokens) }
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        let model = FirstRunModel(app: app, healthSync: sync, defaults: defaults)
        model.step = .health
        await model.requestHealth()
        #expect(model.health == .failed)
        #expect(!sync.isConnected(.workouts))
        #expect(!sync.isConnected(.bodyMass))
        model.declineHealth()
        #expect(model.step == .planChoice)
        #expect(!sync.isConnected(.workouts))
    }

    @Test func aFailedWeeklyGoalSaveKeepsTheIntroOpenUntilItSucceeds() async throws {
        let suite = "w3-firstrun-finish"
        let defaults = try defaults(suite)
        let transport = SwitchTransport()
        let app = LoginState(vault: MemoryVault(validToken), cache: NoResponseCache(), defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        await app.restore()
        let health = HealthFake()
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        let model = FirstRunModel(app: app, healthSync: sync, defaults: defaults)
        await model.evaluate()
        #expect(model.presented)
        #expect(model.userID == "u1")

        await model.finish(opening: nil)
        if case .failed = model.finishState {
            // Expected: the failed PATCH keeps the intro open and does not mark it seen.
        } else {
            Issue.record("expected failed finish")
        }
        #expect(model.presented)
        #expect(!FirstRunSeenStore(defaults: defaults).isSeen(userID: "u1"))

        transport.patchFails = false
        await model.finish(opening: nil)
        #expect(model.finishState == .ready)
        #expect(!model.presented)
        #expect(FirstRunSeenStore(defaults: defaults).isSeen(userID: "u1"))
    }

    @Test func coachFinishSyncsTheWeeklyGoalToTheStartedProgram() async throws {
        let suite = "w3-firstrun-coach"
        let defaults = try defaults(suite)
        let transport = SwitchTransport()
        transport.patchFails = false
        let app = LoginState(vault: MemoryVault(validToken), cache: NoResponseCache(), defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        await app.restore()
        let health = HealthFake()
        let sync = HealthSync(app: app, store: health, defaults: defaults, now: { connectedAt })
        let model = FirstRunModel(app: app, healthSync: sync, defaults: defaults)
        await model.evaluate()
        #expect(model.presented)
        #expect(model.userID == "u1")

        // The coach's start card was confirmed, so the program run is now active with 4 days.
        transport.currentRunSessionsPerWeek = 4
        await model.finishCoach()
        #expect(model.finishState == .ready)
        #expect(!model.presented)
        #expect(transport.patchedTarget == 4)
        #expect(FirstRunSeenStore(defaults: defaults).isSeen(userID: "u1"))
    }
}
