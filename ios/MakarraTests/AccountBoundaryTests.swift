import Foundation
import Testing
@testable import Makarra

private let tokenA = "ft_" + String(repeating: "a", count: 43)
private let tokenB = "ft_" + String(repeating: "b", count: 43)
private let profileAJSON = #"{"display_name":"Anna","height_cm":170,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let profileBJSON = #"{"display_name":"Ben","height_cm":180,"weekly_strength_target":4,"latest_bodyweight":null}"#
private let updatedProfileJSON = #"{"display_name":"Neu","height_cm":172,"weekly_strength_target":6,"latest_bodyweight":null}"#
private let weeksBJSON = #"{"target":4,"weeks":[{"week_start":"2026-12-07","week_end":"2026-12-13","strength_sessions":1,"bike_sessions":0,"met_target":false}]}"#

private func makeCache() -> OfflineCache {
    OfflineCache(directory: FileManager.default.temporaryDirectory
        .appending(path: "AccountBoundaryTests-\(UUID().uuidString)", directoryHint: .isDirectory))
}

private func reply(_ request: URLRequest, _ status: Int, _ body: String) throws -> (Data, URLResponse) {
    guard let url = request.url, let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil) else {
        throw URLError(.badServerResponse)
    }
    return (Data(body.utf8), response)
}

private struct ClosureTransport: HTTPTransport {
    let handler: @Sendable (URLRequest) async throws -> (Data, URLResponse)
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        try await handler(request)
    }
}

private struct UnreachableTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        throw URLError(.notConnectedToInternet)
    }
}

private final class Gate: @unchecked Sendable {
    private let lock = NSLock()
    private var continuations: [CheckedContinuation<Void, Never>] = []
    private var opened = false

    func wait() async {
        await withCheckedContinuation { continuation in
            lock.withLock {
                if opened { continuation.resume() } else { continuations.append(continuation) }
            }
        }
    }

    func open() {
        lock.withLock {
            opened = true
            let waiting = continuations
            continuations = []
            for continuation in waiting { continuation.resume() }
        }
    }
}

private final class LockFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var flag = false
    var value: Bool { lock.withLock { flag } }
    func set() { lock.withLock { flag = true } }
}

private final class TestVault: TokenVault, @unchecked Sendable {
    private let lock = NSLock()
    private var value: String?
    private var failDelete = false

    init(_ stored: String? = nil, failDelete: Bool = false) {
        value = stored
        self.failDelete = failDelete
    }

    var stored: String? { lock.withLock { value } }
    func setStored(_ token: String?) { lock.withLock { value = token } }
    func setFailDelete(_ fail: Bool) { lock.withLock { failDelete = fail } }

    func token() throws(TokenStoreError) -> String? { lock.withLock { value } }
    func save(_ token: String) throws(TokenStoreError) { lock.withLock { value = token } }
    func delete() throws(TokenStoreError) {
        lock.lock()
        defer { lock.unlock() }
        if failDelete { throw .keychain(-25308) }
        value = nil
    }
}

private func planJSON(_ id: String, _ day: String) -> String {
    #"{"id":"\#(id)","client_request_id":null,"planned_on":"\#(day)","title":"Plan \#(id)","notes":null,"status":"planned","session_id":null,"exercises":[],"created_at":"2026-12-01T00:00:00.000Z","updated_at":"2026-12-01T00:00:00.000Z"}"#
}

@MainActor
struct AccountBoundaryTests {
    @Test func lateResponseNeverWritesTheNextAccountsCache() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let gate = Gate()
        let started = LockFlag()
        let transport = ClosureTransport { request in
            let path = request.url?.path ?? ""
            let auth = request.value(forHTTPHeaderField: "Authorization") ?? ""
            if path == "/api/profile" {
                return try reply(request, 200, auth.contains(tokenB) ? profileBJSON : profileAJSON)
            }
            if path == "/api/stats/weeks" {
                started.set()
                await gate.wait()
                return try reply(request, 200, auth.contains(tokenB) ? weeksBJSON : Fixture.weeks)
            }
            return try reply(request, 404, #"{"error":{"code":"not_found","message":"no"}}"#)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        let stale = Task { () -> Void in _ = try? await session.send(.weeks(8)) }
        while !started.value { await Task.yield() }
        #expect(await session.signIn(pasted: tokenB) == nil)
        gate.open()
        await stale.value
        let scopeB = OfflineCache.scope(for: tokenB)
        #expect(cache.load(for: LoginState.cacheKey(.weeks(8)), scope: scopeB) == nil)
        #expect(session.profile?.displayName == "Ben")
        #expect(vault.stored == tokenB)
    }

    @Test func lateUnauthorizedDoesNotSignOutTheNextAccount() async throws {
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let gate = Gate()
        let started = LockFlag()
        let transport = ClosureTransport { request in
            let path = request.url?.path ?? ""
            let auth = request.value(forHTTPHeaderField: "Authorization") ?? ""
            if path == "/api/profile" {
                return try reply(request, 200, auth.contains(tokenB) ? profileBJSON : profileAJSON)
            }
            if path == "/api/stats/weeks" {
                started.set()
                await gate.wait()
                return try reply(request, 401, "<html>proxy login</html>")
            }
            return try reply(request, 404, #"{"error":{"code":"not_found","message":"no"}}"#)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        let stale = Task { () -> APIError? in
            do {
                _ = try await session.send(.weeks(8))
                return nil
            } catch let error as APIError {
                return error
            } catch {
                return nil
            }
        }
        while !started.value { await Task.yield() }
        #expect(await session.signIn(pasted: tokenB) == nil)
        gate.open()
        let error = await stale.value
        #expect(error == .unauthorized(message: ""))
        #expect(vault.stored == tokenB)
        #expect(session.profile?.displayName == "Ben")
    }

    @Test func lateRestoreAfterSignOutDoesNotResurrectTheOldProfile() async throws {
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let gate = Gate()
        let started = LockFlag()
        let transport = ClosureTransport { request in
            started.set()
            await gate.wait()
            return try reply(request, 200, profileAJSON)
        }
        let vault = TestVault(tokenA)
        let session = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        let restore = Task { await session.restore() }
        while !started.value { await Task.yield() }
        session.signOut()
        gate.open()
        await restore.value
        #expect(session.state == .signedOut)
        #expect(session.profile == nil)
        #expect(vault.stored == nil)
    }

    @Test func failedKeychainDeleteFailsClosedAndRetries() async throws {
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let vault = TestVault(tokenA, failDelete: true)
        let session = LoginState(vault: vault, defaults: defaults)
        session.signOut()
        #expect(session.state == .signedOut)
        #expect(session.logoutRetryNeeded)
        #expect(vault.stored == tokenA)
        #expect(defaults.bool(forKey: LoginState.logoutMarkerKey))
        #expect(!session.hasToken)

        // A relaunch with the same durable marker stays signed out and sends nothing.
        let next = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: UnreachableTransport(), tokens: tokens)
        }
        #expect(next.state == .signedOut)
        #expect(next.logoutRetryNeeded)
        #expect(!next.hasToken)
        await next.restore()
        #expect(next.state == .signedOut)
        await #expect(throws: APIError.missingToken) {
            _ = try await next.send(.profile)
        }

        vault.setFailDelete(false)
        next.retryPendingLogout()
        #expect(!next.logoutRetryNeeded)
        #expect(vault.stored == nil)
        #expect(!defaults.bool(forKey: LoginState.logoutMarkerKey))
    }

    @Test func newSignInClearsAPendingLogoutMarker() async throws {
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        defaults.set(true, forKey: LoginState.logoutMarkerKey)
        let vault = TestVault(tokenA)
        let transport = ClosureTransport { request in
            try reply(request, 200, profileBJSON)
        }
        let session = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(session.state == .signedOut)
        #expect(await session.signIn(pasted: tokenB) == nil)
        #expect(!session.logoutRetryNeeded)
        #expect(!defaults.bool(forKey: LoginState.logoutMarkerKey))
        #expect(vault.stored == tokenB)
        guard case .signedIn(let profile) = session.state else {
            Issue.record("not signed in")
            return
        }
        #expect(profile.displayName == "Ben")
    }

    @Test func profileSavePropagatesToAppAndCache() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let transport = ClosureTransport { request in
            if request.httpMethod == "PATCH" { return try reply(request, 200, updatedProfileJSON) }
            return try reply(request, 200, profileAJSON)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        let profile = try MakarraJSON.decode(Profile.self, from: Data(updatedProfileJSON.utf8))
        session.profileChanged(profile)
        #expect(session.profile == profile)
        let scope = OfflineCache.scope(for: tokenA)
        let entry = try #require(cache.load(for: LoginState.cacheKey(.profile), scope: scope))
        #expect(try MakarraJSON.decode(Profile.self, from: entry.data) == profile)

        let offline = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: UnreachableTransport(), tokens: tokens)
        }
        await offline.restore()
        #expect(offline.state == .offline)
        #expect(offline.profile?.weeklyStrengthTarget == 6)
        #expect(offline.profile?.displayName == "Neu")
    }

    @Test func settingsProfileSaveAlsoUpdatesTheAppCopy() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let transport = ClosureTransport { request in
            if request.httpMethod == "PATCH" { return try reply(request, 200, updatedProfileJSON) }
            return try reply(request, 200, profileAJSON)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        let original = try #require(session.profile)
        let model = SettingsModel(app: session)
        var draft = ProfileDraft(original)
        draft.displayName = "Neu"
        draft.heightText = "172"
        draft.weeklyStrengthTarget = 6
        await model.saveProfile(draft)
        #expect(model.profileSaved)
        #expect(session.profile?.displayName == "Neu")
        #expect(session.profile?.weeklyStrengthTarget == 6)
    }

    @Test func weeklyTargetSendsOnlyThatFieldAndPropagatesTheProfile() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let patched = UpdatedBody()
        let updated = #"{"display_name":"Anna","height_cm":170,"weekly_strength_target":5,"latest_bodyweight":null}"#
        let transport = ClosureTransport { request in
            if request.httpMethod == "PATCH" {
                patched.set(request.httpBody)
                return try reply(request, 200, updated)
            }
            return try reply(request, 200, profileAJSON)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        try await session.setWeeklyStrengthTarget(5)
        let body = try #require(patched.body)
        let object = try #require(try JSONSerialization.jsonObject(with: body) as? [String: Any])
        #expect(Set(object.keys) == ["weekly_strength_target"])
        #expect(object["weekly_strength_target"] as? Int == 5)
        #expect(session.profile?.weeklyStrengthTarget == 5)
        let scope = OfflineCache.scope(for: tokenA)
        let entry = try #require(cache.load(for: LoginState.cacheKey(.profile), scope: scope))
        #expect(try MakarraJSON.decode(Profile.self, from: entry.data).weeklyStrengthTarget == 5)
    }

    @Test func staleBannerTracksItsOwnReadAndIgnoresBackgroundReads() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let server = PathToggleTransport(bodies: ["/api/profile": profileAJSON, "/api/stats/weeks": Fixture.weeks])
        let vault = TestVault()
        let session = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: server, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        _ = try await session.send(.weeks(8))
        server.offline.insert("/api/stats/weeks")
        _ = try await session.send(.weeks(8))
        #expect(session.cachedAt != nil)

        // An unrelated live read must not hide the stale weeks list.
        server.offline.removeAll()
        _ = try await session.send(.profile)
        #expect(session.cachedAt != nil)

        // The same read succeeding clears its warning.
        _ = try await session.send(.weeks(8))
        #expect(session.cachedAt == nil)

        // A background widget read falling back to cache must not show the banner.
        server.offline.insert("/api/stats/weeks")
        _ = try await session.send(.weeks(8), visible: false)
        #expect(session.cachedAt == nil)
    }

    @Test func planCacheKeepsRangesApartAndOnlyFallsBackToACoveringRange() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let server = PathToggleTransport(bodies: [
            "/api/profile": profileAJSON,
            "/api/plans": #"{"plans":[\#(planJSON("p-old", "2026-12-02")),\#(planJSON("p-mid", "2026-12-10")),\#(planJSON("p-far", "2026-12-25"))]}"#,
        ])
        let vault = TestVault()
        let session = LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
            APIClient(transport: server, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        let fromOld = try #require(CalendarDate("2026-12-01"))
        let toOld = try #require(CalendarDate("2026-12-15"))
        let fromMid = try #require(CalendarDate("2026-12-07"))
        let toMid = try #require(CalendarDate("2026-12-13"))
        let fromFar = try #require(CalendarDate("2026-12-20"))
        let toFar = try #require(CalendarDate("2026-12-26"))
        #expect(LoginState.cacheKey(.plans(from: fromOld, to: toOld)) != LoginState.cacheKey(.plans(from: fromMid, to: toMid)))
        _ = try await session.send(.plans(from: fromOld, to: toOld))

        server.offline.insert("/api/plans")
        let covered = try await session.send(.plans(from: fromMid, to: toMid))
        #expect(covered.plans.map(\.id) == ["p-mid"])
        await #expect(throws: APIError.self) {
            _ = try await session.send(.plans(from: fromFar, to: toFar))
        }
    }

    @Test func missingTokenInAnAuthenticatedSessionSignsOut() async throws {
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let transport = ClosureTransport { request in
            try reply(request, 200, profileAJSON)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        vault.setStored(nil)
        await #expect(throws: APIError.missingToken) {
            _ = try await session.send(.profile)
        }
        #expect(session.state == .signedOut)
    }

    @Test func reconcileVaultReturnsToLoginWhenTokenDisappears() async throws {
        let suite = "AccountBoundary-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let transport = ClosureTransport { request in
            try reply(request, 200, profileAJSON)
        }
        let vault = TestVault()
        let session = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        #expect(await session.signIn(pasted: tokenA) == nil)
        vault.setStored(nil)
        session.reconcileVault()
        #expect(session.state == .signedOut)
        #expect(session.profile == nil)
    }
}

private final class PathToggleTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    let bodies: [String: String]
    var offline: Set<String> = []

    init(bodies: [String: String]) { self.bodies = bodies }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let path = request.url?.path ?? ""
        let isOffline = lock.withLock { offline.contains(path) }
        if isOffline { throw URLError(.notConnectedToInternet) }
        guard let body = bodies[path] else {
            return try reply(request, 404, #"{"error":{"code":"not_found","message":"no"}}"#)
        }
        return try reply(request, 200, body)
    }
}

private final class UpdatedBody: @unchecked Sendable {
    private let lock = NSLock()
    private var value: Data?
    var body: Data? { lock.withLock { value } }
    func set(_ data: Data?) { lock.withLock { value = data } }
}
