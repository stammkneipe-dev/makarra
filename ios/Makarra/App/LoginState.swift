import Foundation
import Observation

/// The token login, per docs/ios/plan.md section 2. Holds whether a token is stored, verifies a pasted
/// one against `GET /api/profile`, and drops the token on Abmelden or on any `401`.
@MainActor
@Observable
final class LoginState {
    enum State: Equatable {
        /// A token is stored and the launch check against the server is still running. The root
        /// shows the launch mark meanwhile, so a signed-in user never sees the login screen flash.
        case restoring
        case signedOut
        case signedIn(Profile)
        /// A token is stored but the launch check could not reach the server. The app opens as
        /// signed in, so a draft stays reachable in a gym without signal; no profile is known yet.
        case offline
    }

    enum PasteFailure: Error, Equatable {
        case notAToken
        case rejected
        case unreachable
        case keychain
    }

    enum BrowserFailure: Error, Equatable {
        /// Closed the sheet; not an error worth a message.
        case cancelled
        /// The callback had no code, or the server refused it.
        case rejected
        case unreachable
        case keychain
    }

    /// What a 426 said: the server's message and, when configured, where to update.
    struct UpdateRequired: Equatable, Sendable {
        let message: String
        let storeURL: URL?
    }

    private(set) var state: State
    /// Set by a 426 `client_outdated` (ADR-027): the root shows a blocking update screen. The
    /// session, the outbox, and the draft stay untouched, so an update continues where it stopped.
    private(set) var updateRequired: UpdateRequired?
    /// One catalog per sign-in, shared by every picker (ADR-013).
    let exerciseCatalog = ExerciseCatalogStore()
    /// Gym profiles and the active equipment (#291), shared by Einstellungen and the pickers.
    let gymStore = GymStore()
    /// Machine settings per exercise (#94), loaded as exercises appear.
    let machineSettings = MachineSettingsStore()
    /// Gold overlay access (ADR-018), from a verified proof in memory only.
    let entitlements = EntitlementStore()
    /// Last successful read responses, per user (issue #203). The app passes an `OfflineCache`;
    /// the no-op default keeps one-shot intents and tests free of shared disk state.
    private let cache: any ResponseCache
    /// When the screen last showed cached data instead of a live answer; nil once a request succeeds.
    private(set) var cachedAt: Date?
    /// The cached profile while the server is unreachable, so the weekly target survives a launch.
    private(set) var cachedProfile: Profile?
    /// Bumped after a confirmed write so on-demand lists kept alive across tabs reload (#38).
    private(set) var workoutsRevision = 0
    private(set) var bodyweightRevision = 0
    private(set) var measurementsRevision = 0
    private let vault: any TokenVault
    private let makeClient: @Sendable (any TokenSource) -> APIClient

    init(
        vault: any TokenVault = KeychainTokenStore(),
        cache: any ResponseCache = NoResponseCache(),
        makeClient: @escaping @Sendable (any TokenSource) -> APIClient = { APIClient(server: .configured, tokens: $0) }
    ) {
        self.vault = vault
        self.cache = cache
        self.makeClient = makeClient
        state = (try? vault.token()).flatMap { APIToken($0) } != nil ? .restoring : .signedOut
    }

    var client: APIClient { makeClient(vault) }

    /// The profile on screen: the live one, or the cached one while offline.
    var profile: Profile? {
        switch state {
        case .signedIn(let profile): profile
        case .offline: cachedProfile
        case .restoring, .signedOut: nil
        }
    }

    /// What the offline banner says; nil when everything on screen is live.
    var offlineNotice: String? {
        if let cachedAt {
            let date = cachedAt.formatted(date: .abbreviated, time: .shortened)
            return String(localized: "Offline – letzter Stand: \(date)")
        }
        if state == .offline { return String(localized: "Offline") }
        return nil
    }

    var server: APIServer { client.server }

    /// Whether a well-formed token is stored. Intents check this before they touch the network.
    var hasToken: Bool {
        (try? vault.token()).flatMap { APIToken($0) } != nil
    }

    /// Stable identity of the verified bearer token for device-local data such as Health consent
    /// and anchors (#1), the same scope the offline cache uses. Nil while signed out. A token
    /// rotation for the same account is a new identity and asks to reconnect Health explicitly.
    var accountIdentity: String? {
        guard let token = try? vault.token(), APIToken(token) != nil else { return nil }
        return OfflineCache.scope(for: token)
    }

    /// The stored token's kind for the diagnostics; the value itself never leaves the vault read.
    var signInKind: SignInKind {
        SignInKind.from((try? vault.token()).flatMap { APIToken($0) })
    }

    /// Every signed-in request goes through here, so any `401` ends the session in one place. A
    /// transport failure first answers from the offline cache; only a miss reports the error.
    func send<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Response {
        do {
            let (response, data) = try await client.sendWithData(endpoint)
            SyncStamp.record()
            saveToCache(endpoint, data: data)
            recordWrite(endpoint)
            cachedAt = nil
            if state == .offline { Task { await reconnect() } }
            return response
        } catch {
            if case .transport = error, let cached = cachedResponse(endpoint) {
                cachedAt = cached.savedAt
                return cached.value
            }
            handle(error)
            throw error
        }
    }

    /// Like `send`, for a body the app keeps as received, such as the export document.
    func sendData<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Data {
        do {
            let data = try await client.sendData(endpoint)
            SyncStamp.record()
            if state == .offline { Task { await reconnect() } }
            return data
        } catch {
            handle(error)
            throw error
        }
    }

    /// Deletes the account on the server, then forgets the token, which the server already killed.
    func deleteAccount(email: String) async throws(APIError) {
        let endpoint: Endpoint<Deleted>
        do {
            endpoint = try .deleteAccount(email: email)
        } catch {
            throw .invalidRequest(error.detail)
        }
        _ = try await send(endpoint)
        signOut()
    }

    /// Restores a stored token on launch. A token the server no longer accepts is removed. An
    /// unreachable server keeps the token and opens the app `offline` instead of the login.
    func restore() async {
        guard let stored = try? vault.token(), APIToken(stored) != nil else {
            state = .signedOut
            return
        }
        switch await fetchProfile(using: vault) {
        case .success(let profile):
            signedIn(profile)
        case .failure(.rejected): signOut()
        case .failure:
            // A running session that loses the network keeps the profile it already has.
            if case .signedIn(let profile) = state { cachedProfile = profile }
            state = .offline
            if cachedProfile == nil { loadCachedProfile() }
        }
    }

    /// Retries the profile check while `offline`, for example when the app becomes active again.
    func reconnect() async {
        guard state == .offline || cachedAt != nil else { return }
        await restore()
    }

    /// Verifies a pasted token before storing it, so a typo never lands in the keychain.
    func signIn(pasted raw: String) async -> PasteFailure? {
        guard let token = APIToken(raw) else { return .notAToken }
        switch await fetchProfile(using: FixedToken(value: token.value)) {
        case .success(let profile):
            do {
                try vault.save(token.value)
            } catch {
                return .keychain
            }
            signedIn(profile)
            return nil
        case .failure(let failure):
            return failure
        }
    }

    /// The stammkneipe account (Ory) in the system browser sheet, then the handoff code for an app token.
    /// The token is checked against the profile before it is stored, like a pasted one.
    func signInWithBrowser(using authenticator: any WebAuthenticator, deviceName: String) async -> BrowserFailure? {
        guard let start = AppLogin.startURL(server: server) else { return .unreachable }
        let callback: URL
        do {
            callback = try await authenticator.authenticate(url: start, callbackScheme: AppLogin.callbackScheme)
        } catch {
            return .cancelled
        }
        guard let code = AppLogin.handoffCode(from: callback) else { return .rejected }
        let endpoint: Endpoint<IssuedToken>
        do {
            endpoint = try .exchangeHandoff(HandoffExchange(code: code, deviceName: deviceName))
        } catch {
            return .rejected
        }
        let issued: IssuedToken
        do {
            issued = try await client.send(endpoint)
        } catch {
            if case .unauthorized = error { return .rejected }
            // A 426 is not "unreachable": it must open the blocking update screen (ADR-027).
            if case .clientOutdated = error { handle(error) }
            return .unreachable
        }
        switch await signIn(pasted: issued.token) {
        case nil: return nil
        case .keychain: return .keychain
        case .unreachable: return .unreachable
        case .notAToken, .rejected: return .rejected
        }
    }

    /// A profile the server just returned from a `PATCH`, so the weekly ring shows it at once.
    func profileChanged(_ profile: Profile) {
        if case .signedIn = state { state = .signedIn(profile) }
    }

    func signOut() {
        try? vault.delete()
        // Nothing cached survives a sign-out: the next account starts clean (issue #203).
        cache.removeAll()
        cachedAt = nil
        cachedProfile = nil
        state = .signedOut
        exerciseCatalog.reset()
        gymStore.reset()
        machineSettings.reset()
        entitlements.reset()
    }

    /// Any `401` from the API means the token was revoked or deleted. A `426` blocks the UI but
    /// keeps the session and everything unsent (ADR-027).
    func handle(_ error: APIError) {
        switch error {
        case .unauthorized: signOut()
        case .clientOutdated(let message, let storeURL):
            updateRequired = UpdateRequired(message: message, storeURL: storeURL)
        default: break
        }
    }

    private func fetchProfile(using tokens: any TokenSource) async -> Result<Profile, PasteFailure> {
        do {
            let (profile, data) = try await makeClient(tokens).sendWithData(.profile)
            SyncStamp.record()
            if let token = try? tokens.token() {
                cache.save(data, for: Self.cacheKey(.profile), scope: OfflineCache.scope(for: token))
            }
            return .success(profile)
        } catch {
            if case .unauthorized = error { return .failure(.rejected) }
            if case .clientOutdated = error { handle(error) }
            return .failure(.unreachable)
        }
    }

    /// A sign-in that reached the server: the profile is live, and another account's cache goes.
    private func signedIn(_ profile: Profile) {
        state = .signedIn(profile)
        cachedProfile = nil
        cachedAt = nil
        if let scope = cacheScope { cache.keepOnly(scope: scope) }
    }

    /// The last profile, for a launch that cannot reach the server. Undecodable bytes (an older
    /// schema, a partial write) are dropped instead of shown.
    private func loadCachedProfile() {
        cachedProfile = nil
        cachedAt = nil
        guard let scope = cacheScope,
              let entry = cache.load(for: Self.cacheKey(.profile), scope: scope)
        else { return }
        do {
            cachedProfile = try MakarraJSON.decode(Profile.self, from: entry.data)
            cachedAt = entry.savedAt
        } catch {
            cache.remove(for: Self.cacheKey(.profile), scope: scope)
        }
    }

    private var cacheScope: String? {
        guard let token = try? vault.token() else { return nil }
        return OfflineCache.scope(for: token)
    }

    /// Writes a successful read. Writes, errors, and the two bulk account routes stay out of the
    /// cache: the export is the whole account and the token list is not needed offline.
    private func saveToCache<Response>(_ endpoint: Endpoint<Response>, data: Data) {
        guard endpoint.method == .get, endpoint.requiresToken, Self.isCacheable(endpoint.path),
              let scope = cacheScope
        else { return }
        cache.save(data, for: Self.cacheKey(endpoint), scope: scope)
    }

    private func cachedResponse<Response>(_ endpoint: Endpoint<Response>) -> (value: Response, savedAt: Date)? {
        guard endpoint.method == .get, endpoint.requiresToken, Self.isCacheable(endpoint.path),
              let scope = cacheScope,
              let entry = cache.load(for: Self.cacheKey(endpoint), scope: scope)
        else { return nil }
        do {
            return (try MakarraJSON.decode(Response.self, from: entry.data), entry.savedAt)
        } catch {
            cache.remove(for: Self.cacheKey(endpoint), scope: scope)
            return nil
        }
    }

    /// A confirmed write changed a resource: drop its cached reads so an offline fallback never
    /// resurrects deleted or edited rows (#44), and bump the matching list revision (#38).
    private func recordWrite<Response>(_ endpoint: Endpoint<Response>) {
        guard endpoint.method != .get else { return }
        if let scope = cacheScope {
            for prefix in Self.cacheReadPrefixes(affectedBy: endpoint.path) {
                cache.remove(matching: prefix, scope: scope)
            }
        }
        guard endpoint.path.count >= 2, endpoint.path[0] == "api" else { return }
        switch endpoint.path[1] {
        case "sets", "session-exercises", "sessions": workoutsRevision += 1
        case "bodyweight": bodyweightRevision += 1
        case "measurements": measurementsRevision += 1
        default: break
        }
    }

    /// The cached `GET` prefixes a write to `path` may have made stale.
    static func cacheReadPrefixes(affectedBy path: [String]) -> [String] {
        guard path.count >= 2, path[0] == "api" else { return [] }
        switch path[1] {
        case "sets", "session-exercises", "sessions": return ["GET api/sessions", "GET api/stats"]
        case "bodyweight": return ["GET api/bodyweight", "GET api/profile"]
        case "plans": return ["GET api/plans", "GET api/stats"]
        default: return ["GET api/\(path[1])"]
        }
    }

    static func isCacheable(_ path: [String]) -> Bool {
        let route = path.joined(separator: "/")
        return route != "api/export" && route != "api/tokens"
    }

    /// One entry per read route. `from`/`to` are a rolling week window, so their values are left
    /// out: tomorrow's request still finds the week that was loaded today.
    static func cacheKey<Response>(_ endpoint: Endpoint<Response>) -> String {
        let query = endpoint.query.map { item in
            switch item.name {
            case "from", "to": "\(item.name)=*"
            default: "\(item.name)=\(item.value ?? "")"
            }
        }.joined(separator: "&")
        let path = endpoint.path.joined(separator: "/")
        return query.isEmpty ? "GET \(path)" : "GET \(path)?\(query)"
    }
}

/// A token that is only checked, never stored.
private struct FixedToken: TokenSource {
    let value: String

    func token() throws(TokenStoreError) -> String? { value }
}
