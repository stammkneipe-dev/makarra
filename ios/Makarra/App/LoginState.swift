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

    private struct RequestScope {
        let token: String
        let generation: UInt64
    }

    private struct PlanRange: Codable, Equatable {
        let from: String
        let to: String
    }

    static let logoutMarkerKey = "dev.stammkneipe.makarra.logoutPending"
    private static let planRangesKey = "__plans-ranges__"
    /// One stable server user id per token scope, so a relaunch or an offline start still knows
    /// which account device-local data (Health consent, the workout draft) belongs to.
    private static let accountIDPrefix = "account.userID."

    private static func accountIDKey(scope: String) -> String { accountIDPrefix + scope }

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
    /// Cached responses currently behind visible screens, keyed by what was read. An unrelated live
    /// answer clears only its own key, so a stale list keeps its warning (finding #31).
    private var staleSources: [String: Date] = [:]
    /// Ordering per cache key while reads can overlap. The newest success owns the cache entry,
    /// the newest outcome owns the banner; entries go away once nothing is in flight.
    private var readKeys: [String: ReadKeyState] = [:]
    private var attemptCounter: UInt64 = 0
    /// The cached profile while the server is unreachable, so the weekly target survives a launch.
    private(set) var cachedProfile: Profile?
    /// Bumped after a confirmed write so on-demand lists kept alive across tabs reload (#38).
    private(set) var workoutsRevision = 0
    private(set) var bodyweightRevision = 0
    private(set) var measurementsRevision = 0
    private let vault: any TokenVault
    private let defaults: UserDefaults
    private let makeClient: @Sendable (any TokenSource) -> APIClient
    /// Bumped on every sign-in and sign-out. Work started under an older generation never writes
    /// cache, profile, or triggers sign-out again (finding #3).
    private var generation: UInt64 = 0
    private var signedInToken: String?
    /// Durable fail-closed marker: a failed keychain delete keeps the UI signed out and intents
    /// without a token until a retry succeeds (finding #4).
    private(set) var logoutRetryNeeded: Bool
    private var restoreTask: (generation: UInt64, task: Task<Void, Never>)?

    init(
        vault: any TokenVault = KeychainTokenStore(),
        cache: any ResponseCache = NoResponseCache(),
        defaults: UserDefaults = .standard,
        makeClient: @escaping @Sendable (any TokenSource) -> APIClient = { APIClient(server: .configured, tokens: $0) }
    ) {
        self.vault = vault
        self.cache = cache
        self.defaults = defaults
        self.makeClient = makeClient
        let pending = defaults.bool(forKey: Self.logoutMarkerKey)
        logoutRetryNeeded = pending
        state = !pending && (try? vault.token()).flatMap { APIToken($0) } != nil ? .restoring : .signedOut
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

    /// The cache scope of the signed-in account, used to tie widget snapshots to their owner.
    var ownerScope: String? { cacheScope }

    /// Visible to callers that must not apply a late response to another session.
    var sessionGeneration: UInt64 { generation }

    /// Whether a well-formed token is stored. Intents check this before they touch the network.
    var hasToken: Bool {
        guard !logoutRetryNeeded else { return false }
        return (try? vault.token()).flatMap { APIToken($0) } != nil
    }

    /// The server's stable user id for the signed-in account, remembered per token scope. Nil
    /// while signed out or before the first profile answer after the update.
    var stableAccountIdentity: String? {
        guard !logoutRetryNeeded, let token = try? vault.token(), APIToken(token) != nil else { return nil }
        return defaults.string(forKey: Self.accountIDKey(scope: OfflineCache.scope(for: token)))
    }

    /// The identity device-local data used before the stable id existed: the token scope. Only
    /// for migrating consent and draft owners, never for new data.
    var legacyAccountIdentity: String? { cacheScope }

    /// Stable identity for device-local data such as Health consent and anchors. It falls back
    /// to the token scope until the first profile answer after the update, so nothing asks to
    /// reconnect in that window; a token rotation stays the same account once the id is known.
    var accountIdentity: String? { stableAccountIdentity ?? legacyAccountIdentity }

    /// Resolves the stable account id once: from the last profile answer, or on a Worker that
    /// does not send it yet, from the export document. Cheap after the first success.
    @discardableResult
    func resolveAccountIdentity() async -> String? {
        if let known = stableAccountIdentity { return known }
        guard !logoutRetryNeeded, let token = try? vault.token(), APIToken(token) != nil else { return nil }
        if let id = profile?.id {
            rememberAccountIdentity(id, token: token)
            return id
        }
        guard let export = try? await send(.export) else { return nil }
        // A late answer after sign-out or a token switch must not stamp the old account again.
        guard !logoutRetryNeeded, (try? vault.token()) == token else { return nil }
        rememberAccountIdentity(export.user.id, token: token)
        return export.user.id
    }

    /// The stored token's kind for the diagnostics; the value itself never leaves the vault read.
    var signInKind: SignInKind {
        guard !logoutRetryNeeded else { return SignInKind.from(nil) }
        return SignInKind.from((try? vault.token()).flatMap { APIToken($0) })
    }

    /// Every signed-in request goes through here, so any `401` ends the session in one place. A
    /// transport failure first answers from the offline cache; only a miss reports the error.
    /// `visible` is false for background reads (widget refresh) that must not show the offline
    /// banner over live screens.
    func send<Response>(_ endpoint: Endpoint<Response>, visible: Bool = true) async throws(APIError) -> Response {
        let scope: RequestScope
        do {
            scope = try requestScope()
        } catch {
            handle(error)
            throw error
        }
        let client = makeClient(FixedToken(value: scope.token))
        let key = Self.cacheKey(endpoint)
        let attempt = beginAttempt(for: key)
        do {
            let (response, data) = try await client.sendWithData(endpoint)
            guard isCurrent(scope) else { return response }
            SyncStamp.record()
            let cacheScope = OfflineCache.scope(for: scope.token)
            // Only the newest success writes the cache and only the newest outcome changes the
            // banner: an older success must not overwrite newer data nor clear a newer warning.
            let outcome = settleAttempt(attempt, for: key, succeeded: true)
            if outcome.canUseCache {
                saveToCache(endpoint, data: data, scope: cacheScope)
            }
            if visible, outcome.ownsBanner { clearStale(for: key) }
            recordWrite(endpoint, scope: cacheScope)
            if state == .offline { Task { await reconnect() } }
            return response
        } catch {
            // A tab switched away from cancels its load; URLSession reports URLError.cancelled
            // and a plain CancellationError arrives as transport too. A cancelled request says
            // nothing about the server: no cache answer, no offline banner over live screens.
            if case .transport(.cancelled) = error {
                abandonAttempt(for: key)
                throw error
            }
            if Task.isCancelled, case .transport = error {
                abandonAttempt(for: key)
                throw error
            }
            guard isCurrent(scope) else { throw error }
            // A failure may answer from the cache while no newer read succeeded, whatever the
            // order of concurrent failures: during a real outage every read keeps its data.
            // Only the newest outcome marks the banner, so a newer success is never re-marked.
            if case .transport = error {
                let outcome = settleAttempt(attempt, for: key, succeeded: false)
                if outcome.canUseCache,
                   let cached = cachedResponse(endpoint, scope: OfflineCache.scope(for: scope.token)) {
                    if visible, outcome.ownsBanner { markStale(for: key, savedAt: cached.savedAt) }
                    return cached.value
                }
            } else {
                abandonAttempt(for: key)
            }
            handle(error, scope: scope)
            throw error
        }
    }

    /// Like `send`, for a body the app keeps as received, such as the export document.
    func sendData<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Data {
        let scope: RequestScope
        do {
            scope = try requestScope()
        } catch {
            handle(error)
            throw error
        }
        let client = makeClient(FixedToken(value: scope.token))
        do {
            let data = try await client.sendData(endpoint)
            guard isCurrent(scope) else { return data }
            SyncStamp.record()
            if state == .offline { Task { await reconnect() } }
            return data
        } catch {
            guard isCurrent(scope) else { throw error }
            handle(error, scope: scope)
            throw error
        }
    }

    /// Like `send`, for a body read as it arrives (the coach's server-sent events). A `503` is handed
    /// back for the caller to read; every other non-2xx ends here as an `APIError`, so a `401` still
    /// ends the session in one place. Nothing is cached.
    func stream<Response>(_ endpoint: Endpoint<Response>, accept: String) async throws(APIError) -> StreamedResponse {
        let scope: RequestScope
        do {
            scope = try requestScope()
        } catch {
            handle(error)
            throw error
        }
        let client = makeClient(FixedToken(value: scope.token))
        do throws(APIError) {
            let response = try await client.stream(endpoint, accept: accept)
            if (200..<300).contains(response.status) || response.status == 503 {
                if isCurrent(scope) { SyncStamp.record() }
                return response
            }
            try await APIClient.check(status: response.status, body: response.errorBody())
            throw APIError.transport(.badServerResponse)
        } catch {
            handle(error, scope: scope)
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
        let startGeneration = generation
        _ = try await send(endpoint)
        guard generation == startGeneration else { return }
        signOut()
    }

    /// Restores a stored token on launch. A token the server no longer accepts is removed. An
    /// unreachable server keeps the token and opens the app `offline` instead of the login.
    func restore() async {
        let started = generation
        if let existing = restoreTask, existing.generation == started {
            await existing.task.value
            return
        }
        let task = Task { await self.performRestore(generation: started) }
        restoreTask = (started, task)
        await task.value
        if restoreTask?.generation == started { restoreTask = nil }
    }

    private func performRestore(generation started: UInt64) async {
        guard !logoutRetryNeeded else {
            state = .signedOut
            return
        }
        guard let stored = try? vault.token(), APIToken(stored) != nil else {
            state = .signedOut
            return
        }
        guard started == generation else { return }
        let outcome = await fetchProfile(using: FixedToken(value: stored))
        guard started == generation, !logoutRetryNeeded, (try? vault.token()) == stored else { return }
        switch outcome {
        case .success(let payload):
            SyncStamp.record()
            cache.save(payload.data, for: Self.cacheKey(.profile), scope: OfflineCache.scope(for: stored))
            signedIn(payload.profile, token: stored)
        case .failure(let error):
            if case .unauthorized = error {
                signOut()
                return
            }
            if case .clientOutdated = error { handle(error) }
            signedInToken = stored
            // A running session that loses the network keeps the profile it already has.
            if case .signedIn(let profile) = state { cachedProfile = profile }
            state = .offline
            if cachedProfile == nil { loadCachedProfile() }
        }
    }

    /// Retries the profile check while `offline`, for example when the app becomes active again.
    func reconnect() async {
        guard state == .offline || !staleSources.isEmpty else { return }
        await restore()
    }

    /// Verifies a pasted token before storing it, so a typo never lands in the keychain.
    func signIn(pasted raw: String) async -> PasteFailure? {
        guard let token = APIToken(raw) else { return .notAToken }
        let started = generation
        switch await fetchProfile(using: FixedToken(value: token.value)) {
        case .success(let payload):
            guard started == generation else { return .rejected }
            do {
                try vault.save(token.value)
            } catch {
                return .keychain
            }
            clearLogoutMarker()
            SyncStamp.record()
            cache.save(payload.data, for: Self.cacheKey(.profile), scope: OfflineCache.scope(for: token.value))
            signedIn(payload.profile, token: token.value)
            return nil
        case .failure(let error):
            if case .unauthorized = error { return .rejected }
            if case .clientOutdated = error, started == generation { handle(error) }
            return .unreachable
        }
    }

    /// The stammkneipe account (Ory) in the system browser sheet, then the handoff code for an app token.
    /// The token is checked against the profile before it is stored, like a pasted one.
    func signInWithBrowser(using authenticator: any WebAuthenticator, deviceName: String) async -> BrowserFailure? {
        guard let start = AppLogin.startURL(server: server) else { return .unreachable }
        let started = generation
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
            if case .clientOutdated = error, started == generation { handle(error) }
            return .unreachable
        }
        guard started == generation else { return .cancelled }
        switch await signIn(pasted: issued.token) {
        case nil: return nil
        case .keychain: return .keychain
        case .unreachable: return .unreachable
        case .notAToken, .rejected: return .rejected
        }
    }

    /// A profile the server just returned from a `PATCH`, so the weekly ring and share target show
    /// it at once, and the next offline launch reads it from the cache (finding #26). A late
    /// response from an older session never overwrites the current account (finding #3).
    func profileChanged(_ profile: Profile, from generation: UInt64) {
        guard generation == self.generation, case .signedIn = state else { return }
        state = .signedIn(profile)
        cachedProfile = nil
        guard let scope = cacheScope else { return }
        if let id = profile.id { defaults.set(id, forKey: Self.accountIDKey(scope: scope)) }
        if let data = try? MakarraJSON.encode(profile) {
            cache.save(data, for: Self.cacheKey(.profile), scope: scope)
        }
        clearStale(for: Self.cacheKey(.profile))
    }

    func profileChanged(_ profile: Profile) {
        profileChanged(profile, from: generation)
    }

    /// Sign-out fails closed: UI, cache and intents drop the session immediately. If the keychain
    /// delete itself fails, a durable marker keeps the next launch signed out and the login screen
    /// offers a retry (finding #4).
    func signOut() {
        generation &+= 1
        signedInToken = nil
        restoreTask = nil
        // Nothing cached survives a sign-out: the next account starts clean (issue #203).
        cache.removeAll()
        clearAccountIdentities()
        staleSources.removeAll()
        readKeys.removeAll()
        cachedAt = nil
        cachedProfile = nil
        state = .signedOut
        exerciseCatalog.reset()
        gymStore.reset()
        machineSettings.reset()
        entitlements.reset()
        do {
            try vault.delete()
            clearLogoutMarker()
        } catch {
            logoutRetryNeeded = true
            defaults.set(true, forKey: Self.logoutMarkerKey)
        }
    }

    /// Retries a keychain delete that failed during sign-out. The marker stays until it succeeds.
    func retryPendingLogout() {
        guard logoutRetryNeeded else { return }
        do {
            try vault.delete()
            clearLogoutMarker()
        } catch {
            logoutRetryNeeded = true
        }
    }

    /// Reconciles the keychain with an authenticated foreground session, for example after an
    /// intent removed a revoked token (finding #17).
    func reconcileVault() {
        guard !logoutRetryNeeded else { return }
        switch state {
        case .signedIn, .offline:
            guard let stored = try? vault.token(), APIToken(stored) != nil, stored == signedInToken else {
                signOut()
                return
            }
        case .restoring, .signedOut:
            break
        }
    }

    /// Any `401` from the API means the token was revoked or deleted. A `426` blocks the UI but
    /// keeps the session and everything unsent (ADR-027).
    func handle(_ error: APIError) {
        switch error {
        case .unauthorized:
            signOut()
        case .missingToken:
            switch state {
            case .signedIn, .offline: signOut()
            case .restoring, .signedOut: break
            }
        case .clientOutdated(let message, let storeURL):
            updateRequired = UpdateRequired(message: message, storeURL: storeURL)
        default: break
        }
    }

    private func handle(_ error: APIError, scope: RequestScope) {
        guard isCurrent(scope) else { return }
        handle(error)
    }

    private func fetchProfile(using tokens: any TokenSource) async -> Result<(profile: Profile, data: Data), APIError> {
        do {
            let (profile, data) = try await makeClient(tokens).sendWithData(.profile)
            return .success((profile: profile, data: data))
        } catch {
            return .failure(error)
        }
    }

    /// A sign-in that reached the server: the profile is live, and another account's cache goes.
    private func signedIn(_ profile: Profile, token: String) {
        generation &+= 1
        signedInToken = token
        restoreTask = nil
        state = .signedIn(profile)
        cachedProfile = nil
        cachedAt = nil
        staleSources.removeAll()
        readKeys.removeAll()
        cache.keepOnly(scope: OfflineCache.scope(for: token))
        if let id = profile.id { rememberAccountIdentity(id, token: token) }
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
            markStale(for: Self.cacheKey(.profile), savedAt: entry.savedAt)
        } catch {
            cache.remove(for: Self.cacheKey(.profile), scope: scope)
        }
    }

    private var cacheScope: String? {
        guard !logoutRetryNeeded, let token = try? vault.token() else { return nil }
        return OfflineCache.scope(for: token)
    }

    private func requestScope() throws(APIError) -> RequestScope {
        guard !logoutRetryNeeded else { throw .missingToken }
        let token: String?
        do {
            token = try vault.token()
        } catch {
            throw .tokenStore(error)
        }
        guard let token, !token.isEmpty else { throw .missingToken }
        return RequestScope(token: token, generation: generation)
    }

    private func isCurrent(_ scope: RequestScope) -> Bool {
        guard scope.generation == generation, !logoutRetryNeeded else { return false }
        guard let stored = try? vault.token(), stored == scope.token else { return false }
        return true
    }

    /// What one settled read may touch: the cache entry and/or the offline banner.
    private struct SettledRead {
        let canUseCache: Bool
        let ownsBanner: Bool
    }

    /// Overlapping reads of the same key, newest first: a slow answer must not undo a newer one.
    private struct ReadKeyState {
        var inFlight = 0
        /// Newest attempt that settled, success or failure: it owns the banner.
        var newestSettled: UInt64 = 0
        /// Newest successful attempt: it owns the cache entry.
        var newestSuccess: UInt64 = 0
    }

    private func beginAttempt(for key: String) -> UInt64 {
        attemptCounter &+= 1
        var state = readKeys[key] ?? ReadKeyState()
        state.inFlight += 1
        readKeys[key] = state
        return attemptCounter
    }

    /// A cancelled attempt says nothing about the server; just stop counting it.
    private func abandonAttempt(for key: String) {
        guard var state = readKeys[key] else { return }
        state.inFlight -= 1
        if state.inFlight <= 0 {
            readKeys.removeValue(forKey: key)
        } else {
            readKeys[key] = state
        }
    }

    /// Settles one attempt. The newest success owns the cache; the newest outcome owns the
    /// banner. A failure may still read the cache unless a newer read succeeded, so concurrent
    /// reads during a real outage all get their data.
    private func settleAttempt(_ attempt: UInt64, for key: String, succeeded: Bool) -> SettledRead {
        guard var state = readKeys[key] else { return SettledRead(canUseCache: false, ownsBanner: false) }
        let canUseCache = attempt > state.newestSuccess
        if succeeded, canUseCache { state.newestSuccess = attempt }
        let ownsBanner = attempt > state.newestSettled
        if ownsBanner { state.newestSettled = attempt }
        state.inFlight -= 1
        if state.inFlight <= 0 {
            readKeys.removeValue(forKey: key)
        } else {
            readKeys[key] = state
        }
        return SettledRead(canUseCache: canUseCache, ownsBanner: ownsBanner)
    }

    private func markStale(for key: String, savedAt: Date) {
        staleSources[key] = savedAt
        cachedAt = staleSources.values.max()
    }

    private func clearStale(for key: String) {
        staleSources.removeValue(forKey: key)
        cachedAt = staleSources.values.max()
    }

    private func clearLogoutMarker() {
        logoutRetryNeeded = false
        if defaults.object(forKey: Self.logoutMarkerKey) != nil {
            defaults.removeObject(forKey: Self.logoutMarkerKey)
        }
    }

    private func rememberAccountIdentity(_ id: String, token: String) {
        let key = Self.accountIDKey(scope: OfflineCache.scope(for: token))
        if defaults.string(forKey: key) != id { defaults.set(id, forKey: key) }
    }

    /// A sign-out drops every remembered id; the tokens they belonged to are gone with it.
    private func clearAccountIdentities() {
        for key in defaults.dictionaryRepresentation().keys where key.hasPrefix(Self.accountIDPrefix) {
            defaults.removeObject(forKey: key)
        }
    }

    /// Writes a successful read. Writes, errors, and the two bulk account routes stay out of the
    /// cache: the export is the whole account and the token list is not needed offline.
    private func saveToCache<Response>(_ endpoint: Endpoint<Response>, data: Data, scope: String) {
        guard endpoint.method == .get, endpoint.requiresToken, Self.isCacheable(endpoint.path) else { return }
        cache.save(data, for: Self.cacheKey(endpoint), scope: scope)
        recordPlanRange(endpoint, scope: scope)
    }

    private func cachedResponse<Response>(_ endpoint: Endpoint<Response>, scope: String) -> (value: Response, savedAt: Date)? {
        guard endpoint.method == .get, endpoint.requiresToken, Self.isCacheable(endpoint.path) else { return nil }
        let key = Self.cacheKey(endpoint)
        if let entry = cache.load(for: key, scope: scope) {
            do {
                return (try MakarraJSON.decode(Response.self, from: entry.data), entry.savedAt)
            } catch {
                cache.remove(for: key, scope: scope)
                removePlanRange(key: key, scope: scope)
                return nil
            }
        }
        return cachedPlanCovering(endpoint, scope: scope)
    }

    /// Plans are cached by their exact range. A request whose range is fully covered by a cached
    /// range may reuse it, filtered to the requested days; a partial or unrelated range never
    /// stands in and hides upcoming workouts (finding #29).
    private func cachedPlanCovering<Response>(_ endpoint: Endpoint<Response>, scope: String) -> (value: Response, savedAt: Date)? {
        guard Response.self == PlanList.self, endpoint.method == .get, endpoint.requiresToken,
              endpoint.path == ["api", "plans"],
              let fromText = endpoint.query.first(where: { $0.name == "from" })?.value,
              let toText = endpoint.query.first(where: { $0.name == "to" })?.value,
              let from = CalendarDate(fromText), let to = CalendarDate(toText),
              let index = cache.load(for: Self.planRangesKey, scope: scope),
              let ranges = try? MakarraJSON.decode([PlanRange].self, from: index.data)
        else { return nil }
        for range in ranges where range.from <= fromText && range.to >= toText {
            let rangeKey = "GET api/plans?from=\(range.from)&to=\(range.to)"
            guard let entry = cache.load(for: rangeKey, scope: scope) else { continue }
            do {
                let list = try MakarraJSON.decode(PlanList.self, from: entry.data)
                let filtered = PlanList(plans: list.plans.filter { $0.plannedOn >= from && $0.plannedOn <= to })
                let data = try MakarraJSON.encode(filtered)
                let value = try MakarraJSON.decode(Response.self, from: data)
                return (value, entry.savedAt)
            } catch {
                cache.remove(for: rangeKey, scope: scope)
                removePlanRange(key: rangeKey, scope: scope)
            }
        }
        return nil
    }

    private func recordPlanRange<Response>(_ endpoint: Endpoint<Response>, scope: String) {
        guard endpoint.path == ["api", "plans"],
              let from = endpoint.query.first(where: { $0.name == "from" })?.value,
              let to = endpoint.query.first(where: { $0.name == "to" })?.value
        else { return }
        var ranges = cache.load(for: Self.planRangesKey, scope: scope)
            .flatMap { try? MakarraJSON.decode([PlanRange].self, from: $0.data) } ?? []
        guard !ranges.contains(where: { $0.from == from && $0.to == to }) else { return }
        ranges.append(PlanRange(from: from, to: to))
        if let data = try? MakarraJSON.encode(ranges) {
            cache.save(data, for: Self.planRangesKey, scope: scope)
        }
    }

    private func removePlanRange(key: String, scope: String) {
        guard let index = cache.load(for: Self.planRangesKey, scope: scope),
              var ranges = try? MakarraJSON.decode([PlanRange].self, from: index.data)
        else { return }
        let remaining = ranges.filter { "GET api/plans?from=\($0.from)&to=\($0.to)" != key }
        guard remaining.count != ranges.count else { return }
        ranges = remaining
        if let data = try? MakarraJSON.encode(ranges) {
            cache.save(data, for: Self.planRangesKey, scope: scope)
        }
    }

    /// A confirmed write changed a resource: drop its cached reads so an offline fallback never
    /// resurrects deleted or edited rows (#44), and bump the matching list revision (#38). Uses
    /// the initiating token's scope, never a newer account's cache.
    private func recordWrite<Response>(_ endpoint: Endpoint<Response>, scope: String) {
        guard endpoint.method != .get else { return }
        let prefixes = Self.cacheReadPrefixes(affectedBy: endpoint.path)
        for prefix in prefixes {
            cache.remove(matching: prefix, scope: scope)
            let staleKeys = staleSources.keys.filter { $0.hasPrefix(prefix) }
            for key in staleKeys { staleSources.removeValue(forKey: key) }
        }
        if !prefixes.isEmpty { cachedAt = staleSources.values.max() }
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
        case "coach" where path.last == "confirm":
            return ["GET api/plans", "GET api/program-runs", "GET api/sessions", "GET api/stats"]
        default: return ["GET api/\(path[1])"]
        }
    }

    static func isCacheable(_ path: [String]) -> Bool {
        let route = path.joined(separator: "/")
        return route != "api/export" && route != "api/tokens" && !route.hasPrefix("api/coach/")
    }

    /// One entry per exact read. Query values, including a plans `from`/`to` range, are part of
    /// the key: an ISO week, a rolling week and a history window are different reads.
    static func cacheKey<Response>(_ endpoint: Endpoint<Response>) -> String {
        let query = endpoint.query.map { item in
            "\(item.name)=\(item.value ?? "")"
        }.joined(separator: "&")
        let path = endpoint.path.joined(separator: "/")
        return query.isEmpty ? "GET \(path)" : "GET \(path)?\(query)"
    }
}

/// One session per app process, shared by the foreground UI and one-shot AppIntents so a 401 in
/// either ends the same session (finding #17).
@MainActor
final class SessionCoordinator {
    static let shared = SessionCoordinator()

    private var stored: LoginState?

    private init() {}

    var session: LoginState {
        if let stored { return stored }
        let created = LoginState(cache: OfflineCache())
        stored = created
        return created
    }

    func register(_ session: LoginState) {
        stored = session
    }
}

/// A token that is only checked, never stored.
private struct FixedToken: TokenSource {
    let value: String

    func token() throws(TokenStoreError) -> String? { value }
}
