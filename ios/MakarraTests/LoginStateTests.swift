import Foundation
import Testing
@testable import Makarra

private let validToken = "ft_" + String(repeating: "a", count: 43)
private let profileJSON = #"{"display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let profileWithIDJSON = #"{"id":"u-1","display_name":"henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
private let exportJSON = #"{"user":{"id":"u-9","email":"henry@example.com","created_at":"2026-01-01T00:00:00.000Z"}}"#
private let unauthorizedJSON = #"{"error":{"code":"unauthorized","message":"A valid bearer token or session is required."}}"#

private final class MemoryVault: TokenVault, @unchecked Sendable {
    var stored: String?
    init(_ stored: String? = nil) { self.stored = stored }
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

private struct StubTransport: HTTPTransport {
    let status: Int
    let body: String
    let seen: @Sendable (URLRequest) -> Void

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        seen(request)
        let url = request.url ?? URL(fileURLWithPath: "/")
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

private final class SwitchableServer: HTTPTransport, @unchecked Sendable {
    var status: Int
    var body: String
    /// When set, the next request fails like an airplane-mode launch instead of answering.
    var unreachable = false
    init(status: Int, body: String) {
        self.status = status
        self.body = body
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        if unreachable { throw URLError(.notConnectedToInternet) }
        let url = request.url ?? URL(fileURLWithPath: "/")
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

private struct UnreachableTransport: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        throw URLError(.notConnectedToInternet)
    }
}

/// Answers a scripted list of requests and holds one until the test releases it, so an in-flight
/// tab load can be cancelled or overtaken exactly like a rapid tab switch.
private final class ScriptedTransport: HTTPTransport, @unchecked Sendable {
    enum Reply: Sendable {
        case answer(String)
        case hold(String)
        case fail(URLError.Code)
    }

    private let lock = NSLock()
    private let replies: [Reply]
    private let url = URL(string: "https://makarra.example/") ?? URL(fileURLWithPath: "/")
    private var calls = 0
    private var held: [Int: CheckedContinuation<Void, any Error>] = [:]
    /// Releases that arrived before the request stored its continuation.
    private var releases: [Int: Result<Void, any Error>] = [:]
    private var startWaiters: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    init(_ replies: [Reply]) {
        self.replies = replies
    }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let (index, ready) = lock.withLock { () -> (Int, [CheckedContinuation<Void, Never>]) in
            let index = calls
            calls += 1
            let ready = startWaiters.filter { $0.count <= calls }.map(\.continuation)
            startWaiters.removeAll { $0.count <= calls }
            return (index, ready)
        }
        for continuation in ready { continuation.resume() }
        switch replies[min(index, replies.count - 1)] {
        case .answer(let body):
            return try answer(body)
        case .fail(let code):
            throw URLError(code)
        case .hold(let body):
            try await withTaskCancellationHandler {
                try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, any Error>) in
                    let early = lock.withLock { () -> Result<Void, any Error>? in
                        if Task.isCancelled { return .failure(URLError(.cancelled)) }
                        if let release = releases.removeValue(forKey: index) { return release }
                        held[index] = continuation
                        return nil
                    }
                    if let early { continuation.resume(with: early) }
                }
            } onCancel: {
                let continuation = lock.withLock { held.removeValue(forKey: index) }
                continuation?.resume(throwing: URLError(.cancelled))
            }
            return try answer(body)
        }
    }

    /// Waits until the transport has seen `count` requests.
    func waitForStart(_ count: Int) async {
        await withCheckedContinuation { continuation in
            // Register under the same lock as the counter, or a request finishing in between
            // would resume nobody and the test would hang.
            let reached = lock.withLock { () -> Bool in
                if calls >= count { return true }
                startWaiters.append((count, continuation))
                return false
            }
            if reached { continuation.resume() }
        }
    }

    /// Fails a held request like a real outage, after a newer one already answered.
    func release(_ index: Int, with error: URLError) {
        release(index, .failure(error))
    }

    /// Lets a held request through with its scripted body.
    func release(_ index: Int) {
        release(index, .success(()))
    }

    private func release(_ index: Int, _ outcome: Result<Void, any Error>) {
        let continuation = lock.withLock { () -> CheckedContinuation<Void, any Error>? in
            if let continuation = held.removeValue(forKey: index) { return continuation }
            releases[index] = outcome
            return nil
        }
        continuation?.resume(with: outcome)
    }

    private func answer(_ body: String) throws -> (Data, URLResponse) {
        guard let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil) else {
            throw URLError(.badServerResponse)
        }
        return (Data(body.utf8), response)
    }
}

private final class Recorder: @unchecked Sendable {
    var authorization: String?
}

private struct StubAuthenticator: WebAuthenticator {
    func authenticate(url: URL, callbackScheme: String) async throws -> URL {
        guard let callback = URL(string: "makarra://auth/finish?code=handoff") else {
            throw URLError(.badURL)
        }
        return callback
    }
}

private final class RoutedTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var replies: [String: (Int, String)]
    private var seen: [String] = []

    init(_ replies: [String: (Int, String)]) { self.replies = replies }

    var requests: [String] { lock.withLock { seen } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let path = request.url?.path ?? ""
        let reply = lock.withLock { () -> (Int, String)? in
            seen.append(path)
            return replies[path]
        }
        guard let (status, body) = reply, let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        else { throw URLError(.cannotConnectToHost) }
        return (Data(body.utf8), response)
    }
}

@MainActor
private func makeSession(vault: MemoryVault, status: Int, body: String, cache: OfflineCache = makeCache(), defaults: UserDefaults = .standard, recorder: Recorder = Recorder()) -> LoginState {
    LoginState(vault: vault, cache: cache, defaults: defaults) { tokens in
        APIClient(transport: StubTransport(status: status, body: body) { request in
            recorder.authorization = request.value(forHTTPHeaderField: "Authorization")
        }, tokens: tokens)
    }
}

private func makeCache() -> OfflineCache {
    OfflineCache(directory: FileManager.default.temporaryDirectory
        .appending(path: "LoginStateTests-\(UUID().uuidString)", directoryHint: .isDirectory))
}

@MainActor
struct SessionTests {
    @Test func rejectsTextThatIsNotAToken() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 200, body: profileJSON)
        #expect(await session.signIn(pasted: "hello") == .notAToken)
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func storesAVerifiedTokenAndSendsItAsBearer() async {
        let vault = MemoryVault()
        let recorder = Recorder()
        let session = makeSession(vault: vault, status: 200, body: profileJSON, recorder: recorder)
        #expect(await session.signIn(pasted: "  " + validToken + "\n") == nil)
        #expect(vault.stored == validToken)
        #expect(recorder.authorization == "Bearer " + validToken)
        guard case .signedIn(let profile) = session.state else {
            Issue.record("not signed in")
            return
        }
        #expect(profile.displayName == "henry")
    }

    @Test func storesAVerifiedTalosKeyAndSendsItAsBearer() async {
        let key = "stk_v1_" + String(repeating: "t", count: 32)
        let vault = MemoryVault()
        let recorder = Recorder()
        let session = makeSession(vault: vault, status: 200, body: profileJSON, recorder: recorder)
        #expect(await session.signIn(pasted: key) == nil)
        #expect(vault.stored == key)
        #expect(recorder.authorization == "Bearer " + key)
    }

    @Test func keepsARejectedTokenOutOfTheKeychain() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 401, body: unauthorizedJSON)
        #expect(await session.signIn(pasted: validToken) == .rejected)
        #expect(vault.stored == nil)
    }

    @Test func startsRestoringWithAStoredTokenSoTheLoginNeverFlashes() async {
        let session = makeSession(vault: MemoryVault(validToken), status: 200, body: profileJSON)
        #expect(session.state == .restoring)
        await session.restore()
        guard case .signedIn = session.state else {
            Issue.record("not signed in after restore")
            return
        }
    }

    @Test func startsSignedOutWithoutAStoredToken() async {
        let session = makeSession(vault: MemoryVault(), status: 200, body: profileJSON)
        #expect(session.state == .signedOut)
        await session.restore()
        #expect(session.state == .signedOut)
    }

    @Test func browserExchangeClientOutdatedOpensTheUpdateScreen() async {
        let body = #"{"error":{"code":"client_outdated","message":"Update.","details":{"store_url":"https://apps.example/ios"}}}"#
        let session = makeSession(vault: MemoryVault(), status: 426, body: body)
        _ = await session.signInWithBrowser(using: StubAuthenticator(), deviceName: "test")
        #expect(session.updateRequired?.storeURL == URL(string: "https://apps.example/ios"))
    }

    @Test func clientOutdatedBlocksButKeepsTheTokenAndTheOutbox() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(
            vault: vault,
            status: 426,
            body: #"{"error":{"code":"client_outdated","message":"Update.","details":{"platform":"ios","minimum":"1.2","store_url":"https://apps.example/ios"}}}"#
        )
        await session.restore()
        #expect(vault.stored == validToken)
        #expect(session.state != .signedOut)
        #expect(session.updateRequired?.storeURL == URL(string: "https://apps.example/ios"))
    }

    @Test func opensOfflineAndKeepsTheTokenWhenTheServerIsUnreachable() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 503, body: #"{"error":{"code":"internal","message":"down"}}"#)
        await session.restore()
        #expect(session.state == .offline)
        #expect(vault.stored == validToken)
    }

    @Test func signsInOnceTheServerIsReachableAgain() async {
        let vault = MemoryVault(validToken)
        let server = SwitchableServer(status: 503, body: #"{"error":{"code":"internal","message":"down"}}"#)
        let session = LoginState(vault: vault) { tokens in APIClient(transport: server, tokens: tokens) }
        await session.restore()
        #expect(session.state == .offline)
        server.status = 200
        server.body = profileJSON
        await session.reconnect()
        guard case .signedIn = session.state else {
            Issue.record("not signed in after reconnect")
            return
        }
    }

    @Test func reconnectWithARevokedTokenSignsOut() async {
        let vault = MemoryVault(validToken)
        let server = SwitchableServer(status: 503, body: #"{"error":{"code":"internal","message":"down"}}"#)
        let session = LoginState(vault: vault) { tokens in APIClient(transport: server, tokens: tokens) }
        await session.restore()
        server.status = 401
        server.body = unauthorizedJSON
        await session.reconnect()
        #expect(session.state == .signedOut)
        #expect(vault.stored == nil)
    }

    @Test func dropsAStoredTokenThatTheServerRevoked() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 401, body: unauthorizedJSON)
        await session.restore()
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func dropsAStoredTokenOn401WithoutAJSONBody() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 401, body: "<html>proxy login</html>")
        await session.restore()
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func signsOutOnAnyUnauthorizedError() async {
        let vault = MemoryVault()
        let session = makeSession(vault: vault, status: 200, body: profileJSON)
        _ = await session.signIn(pasted: validToken)
        session.handle(.unauthorized(message: "revoked"))
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    @Test func keepsTheAccountWhenTheDeleteEmailIsWrong() async {
        let vault = MemoryVault()
        let ok = makeSession(vault: vault, status: 200, body: profileJSON)
        _ = await ok.signIn(pasted: validToken)
        let refusing = makeSession(vault: vault, status: 400, body: #"{"error":{"code":"validation","message":"The email does not match this account.","details":{"issues":[{"path":"email","message":"Does not match."}]}}}"#)
        do {
            try await refusing.deleteAccount(email: "wrong@example.com")
            Issue.record("delete should fail")
        } catch {
            guard case .validation = error else {
                Issue.record("expected validation, got \(error)")
                return
            }
        }
        #expect(vault.stored == validToken)
    }

    @Test func forgetsTheTokenAfterTheAccountIsDeleted() async {
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 200, body: #"{"deleted":true,"id":"u1"}"#)
        try? await session.deleteAccount(email: "henry@example.com")
        #expect(vault.stored == nil)
        #expect(session.state == .signedOut)
    }

    // MARK: - Offline cache (issue #203)

    @Test func opensOfflineWithTheCachedProfileAndItsDate() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let saved = Date(timeIntervalSince1970: 1_700_000_000)
        cache.save(Data(profileJSON.utf8), for: LoginState.cacheKey(.profile), scope: OfflineCache.scope(for: validToken), at: saved)
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: UnreachableTransport(), tokens: tokens)
        }

        await session.restore()

        #expect(session.state == .offline)
        #expect(session.profile?.displayName == "henry")
        let cachedAt = session.cachedAt
        #expect(cachedAt.map { abs($0.timeIntervalSince(saved)) < 0.001 } == true)
    }

    @Test func aReadFallsBackToTheCacheAndClearsWhenTheServerAnswers() async throws {
        let cache = makeCache()
        defer { cache.removeAll() }
        let server = SwitchableServer(status: 200, body: Fixture.weeks)
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: server, tokens: tokens)
        }

        _ = try await session.send(.weeks(8))
        #expect(session.cachedAt == nil)

        server.unreachable = true
        let cached = try await session.send(.weeks(8))
        #expect(cached.weeks.count == 3)
        #expect(session.cachedAt != nil)

        server.unreachable = false
        _ = try await session.send(.weeks(8))
        #expect(session.cachedAt == nil)
    }

    /// A tab switched away from cancels its load; URLSession reports URLError(.cancelled).
    /// That is not an outage: no cache fallback and no offline banner.
    @Test func aCancelledTabLoadDoesNotShowTheOfflineBanner() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let transport = ScriptedTransport([.answer(Fixture.weeks), .hold(Fixture.weeks)])
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        _ = try? await session.send(.weeks(8))
        #expect(session.cachedAt == nil)

        let tab = Task { try await session.send(.weeks(8)) }
        await transport.waitForStart(2)
        tab.cancel()
        _ = try? await tab.value

        #expect(session.cachedAt == nil)
        #expect(session.offlineNotice == nil)
    }

    /// A slow read that fails after a newer read of the same endpoint succeeded must not bring
    /// the offline banner back, and must not hand its old cached body to the caller.
    @Test func anOlderFailedReadDoesNotMarkStaleAfterANewerSuccess() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let transport = ScriptedTransport([.hold(Fixture.weeks), .answer(Fixture.weeks)])
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }

        let older = Task { try await session.send(.weeks(8)) }
        await transport.waitForStart(1)
        _ = try? await session.send(.weeks(8))
        #expect(session.cachedAt == nil)

        transport.release(0, with: URLError(.notConnectedToInternet))
        let olderResult = await older.result
        guard case .failure = olderResult else {
            Issue.record("the superseded read returned stale data")
            return
        }
        #expect(session.cachedAt == nil)
    }

    /// A slow success settling after a newer success must not overwrite the newer cache entry.
    @Test func anOlderSuccessDoesNotOverwriteANewerCacheEntry() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let olderProfile = #"{"display_name":"old","height_cm":null,"weekly_strength_target":1,"latest_bodyweight":null}"#
        let newerProfile = #"{"display_name":"new","height_cm":null,"weekly_strength_target":2,"latest_bodyweight":null}"#
        let transport = ScriptedTransport([.hold(olderProfile), .answer(newerProfile)])
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }

        let older = Task { try await session.send(.profile) }
        await transport.waitForStart(1)
        _ = try? await session.send(.profile)
        transport.release(0)
        let olderResult = await older.result
        #expect((try? olderResult.get())?.displayName == "old")

        let entry = cache.load(for: LoginState.cacheKey(.profile), scope: OfflineCache.scope(for: validToken))
        #expect(entry.flatMap { try? MakarraJSON.decode(Profile.self, from: $0.data) }?.displayName == "new")
    }

    /// A slow success settling after a newer outage must not clear that outage's banner.
    @Test func anOlderSuccessDoesNotClearANewerOutageBanner() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let baseProfile = #"{"display_name":"base","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"#
        let oldProfile = #"{"display_name":"old","height_cm":null,"weekly_strength_target":1,"latest_bodyweight":null}"#
        let transport = ScriptedTransport([.answer(baseProfile), .hold(oldProfile), .fail(.notConnectedToInternet)])
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        _ = try? await session.send(.profile)
        #expect(session.cachedAt == nil)

        let older = Task { try await session.send(.profile) }
        await transport.waitForStart(2)
        _ = try? await session.send(.profile)
        #expect(session.cachedAt != nil)

        transport.release(1)
        _ = try? await older.value
        #expect(session.cachedAt != nil)
    }

    /// Two concurrent reads of the same endpoint during a real outage both answer from the
    /// cache. The newer read fails and settles first, then the older one: the older read must
    /// still get its cached data even though a newer attempt already settled.
    @Test func concurrentReadsDuringARealOutageNewestFailsFirst() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let transport = ScriptedTransport([
            .answer(Fixture.weeks),
            .hold(Fixture.weeks),
            .hold(Fixture.weeks),
        ])
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        _ = try? await session.send(.weeks(8))

        let first = Task { try await session.send(.weeks(8)) }
        await transport.waitForStart(2)
        let second = Task { try await session.send(.weeks(8)) }
        await transport.waitForStart(3)
        transport.release(2, with: URLError(.notConnectedToInternet))
        let secondResult = await second.result
        #expect((try? secondResult.get())?.weeks.count == 3)
        transport.release(1, with: URLError(.notConnectedToInternet))
        let firstResult = await first.result
        #expect((try? firstResult.get())?.weeks.count == 3)
        #expect(session.cachedAt != nil)
    }

    /// The other failure order: the older read fails and settles first, the newer one after.
    @Test func concurrentReadsDuringARealOutageOldestFailsFirst() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let transport = ScriptedTransport([
            .answer(Fixture.weeks),
            .hold(Fixture.weeks),
            .hold(Fixture.weeks),
        ])
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        _ = try? await session.send(.weeks(8))

        let first = Task { try await session.send(.weeks(8)) }
        await transport.waitForStart(2)
        let second = Task { try await session.send(.weeks(8)) }
        await transport.waitForStart(3)
        transport.release(1, with: URLError(.notConnectedToInternet))
        let firstResult = await first.result
        #expect((try? firstResult.get())?.weeks.count == 3)
        transport.release(2, with: URLError(.notConnectedToInternet))
        let secondResult = await second.result
        #expect((try? secondResult.get())?.weeks.count == 3)
        #expect(session.cachedAt != nil)
    }

    /// A real outage still opens offline with the cached profile, and reconnect clears the banner.
    @Test func aRealOutageShowsTheBannerAndReconnectClearsIt() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        cache.save(Data(profileJSON.utf8), for: LoginState.cacheKey(.profile), scope: OfflineCache.scope(for: validToken))
        let server = SwitchableServer(status: 200, body: profileJSON)
        server.unreachable = true
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: server, tokens: tokens)
        }

        await session.restore()
        #expect(session.state == .offline)
        #expect(session.cachedAt != nil)
        #expect(session.profile?.displayName == "henry")

        server.unreachable = false
        await session.reconnect()
        guard case .signedIn = session.state else {
            Issue.record("reconnect did not sign in")
            return
        }
        #expect(session.cachedAt == nil)
        #expect(session.offlineNotice == nil)
    }

    @Test func dropsACachedBodyThatNoLongerDecodes() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let key = LoginState.cacheKey(.weeks(8))
        let scope = OfflineCache.scope(for: validToken)
        cache.save(Data(#"{"target":3,"weeks":"an old schema"}"#.utf8), for: key, scope: scope)
        let session = LoginState(vault: MemoryVault(validToken), cache: cache) { tokens in
            APIClient(transport: UnreachableTransport(), tokens: tokens)
        }

        await #expect(throws: APIError.self) {
            try await session.send(.weeks(8))
        }
        #expect(cache.load(for: key, scope: scope) == nil)
    }

    @Test func signingInWithANewTokenDropsTheOldAccountsCache() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let oldScope = OfflineCache.scope(for: "ft_" + String(repeating: "b", count: 43))
        cache.save(Data(profileJSON.utf8), for: LoginState.cacheKey(.profile), scope: oldScope)
        let session = makeSession(vault: MemoryVault(), status: 200, body: profileJSON, cache: cache)

        #expect(await session.signIn(pasted: validToken) == nil)

        #expect(cache.load(for: LoginState.cacheKey(.profile), scope: oldScope) == nil)
        #expect(cache.load(for: LoginState.cacheKey(.profile), scope: OfflineCache.scope(for: validToken)) != nil)
    }

    @Test func signOutDeletesTheCache() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let session = makeSession(vault: MemoryVault(), status: 200, body: profileJSON, cache: cache)
        _ = await session.signIn(pasted: validToken)

        session.signOut()

        #expect(cache.load(for: LoginState.cacheKey(.profile), scope: OfflineCache.scope(for: validToken)) == nil)
    }

    @Test func aLiveProfileIsThereForTheNextOfflineLaunch() async {
        let cache = makeCache()
        defer { cache.removeAll() }
        let vault = MemoryVault(validToken)
        let online = makeSession(vault: vault, status: 200, body: profileJSON, cache: cache)
        await online.restore()

        let offline = LoginState(vault: vault, cache: cache) { tokens in
            APIClient(transport: UnreachableTransport(), tokens: tokens)
        }
        await offline.restore()

        #expect(offline.state == .offline)
        #expect(offline.profile?.weeklyStrengthTarget == 3)
        #expect(offline.cachedAt != nil)
    }

    // MARK: - Stable account identity

    @Test func keepsTheStableAccountIDAcrossRelaunchAndDropsItOnSignOut() async throws {
        let suite = "LoginStateTests-identity-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let vault = MemoryVault(validToken)
        let session = makeSession(vault: vault, status: 200, body: profileWithIDJSON, defaults: defaults)
        await session.restore()
        #expect(session.stableAccountIdentity == "u-1")
        #expect(session.accountIdentity == "u-1")

        // A relaunch without a network still knows the account.
        let offline = LoginState(vault: vault, defaults: defaults) { tokens in
            APIClient(transport: UnreachableTransport(), tokens: tokens)
        }
        #expect(offline.stableAccountIdentity == "u-1")
        #expect(offline.accountIdentity == "u-1")

        offline.signOut()
        #expect(offline.stableAccountIdentity == nil)
        #expect(offline.accountIdentity == nil)
    }

    @Test func aProfileWithoutTheIDKeepsTheTokenScopeUntilTheExportResolvesIt() async throws {
        let suite = "LoginStateTests-export-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let transport = RoutedTransport([
            "/api/profile": (200, profileJSON),
            "/api/export": (200, exportJSON),
        ])
        let session = LoginState(vault: MemoryVault(validToken), defaults: defaults) { tokens in
            APIClient(transport: transport, tokens: tokens)
        }
        await session.restore()
        #expect(session.stableAccountIdentity == nil)
        #expect(session.accountIdentity == OfflineCache.scope(for: validToken))

        #expect(await session.resolveAccountIdentity() == "u-9")
        #expect(session.stableAccountIdentity == "u-9")
        #expect(await session.resolveAccountIdentity() == "u-9")
        #expect(transport.requests.filter { $0 == "/api/export" }.count == 1)
    }

    @Test func aProfilePatchWithoutTheIDDoesNotForgetTheStableID() async throws {
        let suite = "LoginStateTests-patch-\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        let session = makeSession(vault: MemoryVault(), status: 200, body: profileWithIDJSON, defaults: defaults)
        #expect(await session.signIn(pasted: validToken) == nil)
        let bare = try MakarraJSON.decode(Profile.self, from: Data(profileJSON.utf8))
        session.profileChanged(bare)
        #expect(session.stableAccountIdentity == "u-1")
        #expect(session.accountIdentity == "u-1")
    }
}
