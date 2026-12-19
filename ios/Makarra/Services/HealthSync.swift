import Foundation
import Synchronization

/// Why the last Health import did nothing: Health could not be read, or the API refused a write.
/// Kept after the call so the Gewicht page can explain a silent import instead of showing zero.
enum HealthSyncFailure: Equatable, Sendable {
    case read
    case api(APIError)
}

/// One import in flight. The gate is shared by every `HealthSync` instance on this phone and
/// invalidated by a disconnect or an account change, so a late query cannot post more rows or
/// rewrite the anchor after the user stopped syncing (#35).
@MainActor
final class HealthImportGate {
    private(set) var isInvalid = false
    private var waiters: [UUID: CheckedContinuation<Void, Never>] = [:]

    func invalidate() {
        guard !isInvalid else { return }
        isInvalid = true
        let pending = waiters
        waiters.removeAll()
        for continuation in pending.values { continuation.resume() }
    }

    func wait() async {
        if isInvalid { return }
        let id = UUID()
        await withTaskCancellationHandler {
            await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                if isInvalid {
                    continuation.resume()
                } else {
                    waiters[id] = continuation
                }
            }
        } onCancel: {
            Task { @MainActor in self.cancel(id) }
        }
    }

    private func cancel(_ id: UUID) {
        waiters.removeValue(forKey: id)?.resume()
    }
}

private final class ResumeOnce: @unchecked Sendable {
    private let lock = NSLock()
    private var claimed = false

    func claim() -> Bool {
        lock.withLock {
            guard !claimed else { return false }
            claimed = true
            return true
        }
    }
}

/// Moves data between Apple Health and the API. Imports post with ids derived from the Health
/// sample, so a repeated import is a harmless replay; the anchor only advances once every post of
/// a batch went through. Samples this app wrote are skipped, so exports never come back in. For
/// body mass Health wins: a reading from another app replaces the weigh-in of its day, unless a
/// newer reading of that day was already imported or written here (#13). Consent, anchors and
/// every in-flight batch are bound to the signed-in account (#1).
@MainActor
final class HealthSync {
    /// How far back the first import after connecting reaches.
    static let lookback: TimeInterval = 30 * 24 * 60 * 60
    /// Without a body mass reading for this long, the Gewicht page asks to check the Health access.
    static let quietWeights: TimeInterval = 7 * 24 * 60 * 60
    /// Version 1 counted a day that already had a weigh-in as done and moved the anchor past its
    /// readings. Version 2 lets Health win, so it reads those readings once more.
    static let weightImportVersion = 2
    private static let weightImportVersionKey = "health.bodyMass.importVersion"
    /// The newest body mass reading Health returned, as seconds since 1970.
    private static let lastWeightKey = "health.bodyMass.lastReadingAt"
    /// Per Berlin day high-water marks of readings already imported or written from this app,
    /// stored with the account they belong to.
    private static let weightHighWaterKey = "health.bodyMass.dayHighWater"
    /// Gates in flight in this process by the id persisted in UserDefaults.
    private static var gates: [String: HealthImportGate] = [:]

    private let app: LoginState
    private let store: any HealthStore
    private let defaults: UserDefaults
    private let now: @Sendable () -> Date

    /// The last read or API failure; nil after a successful import.
    private(set) var lastFailure: HealthSyncFailure?

    init(
        app: LoginState,
        store: any HealthStore = SystemHealthStore(),
        defaults: UserDefaults = .standard,
        now: @escaping @Sendable () -> Date = { Date() }
    ) {
        self.app = app
        self.store = store
        self.defaults = defaults
        self.now = now
    }

    var isAvailable: Bool { store.isAvailable }

    var isConnected: Bool { isConnected(.workouts) || isConnected(.bodyMass) }

    func isConnected(_ scope: HealthScope) -> Bool {
        guard let identity = currentIdentity(),
              defaults.string(forKey: scope.ownerKey) == identity,
              connectedAt(scope) != nil
        else { return false }
        return true
    }

    /// Asks iOS for access and remembers the scope as connected for the verified account. iOS
    /// never tells an app whether read access was denied; a denied read just returns nothing.
    func connect(_ scope: HealthScope) async -> Bool {
        guard await store.requestAccess(scope) else { return false }
        return record(scope)
    }

    /// Asks for several scopes in one iOS sheet, then records each like `connect(_:)`. Returns the
    /// scopes now connected; an unanswered request connects none.
    func connect(_ scopes: Set<HealthScope>) async -> Set<HealthScope> {
        guard await store.requestAccess(scopes) else { return [] }
        return Set(scopes.filter(record))
    }

    /// Records the scopes whose writing iOS already reports as allowed, without asking. For a
    /// request abandoned after its sheet closed but its callback never came.
    func connectAllowed(_ scopes: Set<HealthScope>) -> Set<HealthScope> {
        Set(scopes.filter { store.writeStatus($0) == .allowed && record($0) })
    }

    private func record(_ scope: HealthScope) -> Bool {
        guard let identity = currentIdentity() else { return false }
        let previousOwner = defaults.string(forKey: scope.ownerKey)
        if previousOwner != identity {
            // Another account's consent, anchors and cutoffs never carry over (#1).
            invalidateGate(scope)
            clearScope(scope)
            defaults.set(identity, forKey: scope.ownerKey)
            defaults.set(now().timeIntervalSince1970, forKey: scope.connectedKey)
            openGate(scope)
        } else if connectedAt(scope) == nil {
            defaults.set(now().timeIntervalSince1970, forKey: scope.connectedKey)
            ensureGate(scope)
        } else {
            ensureGate(scope)
        }
        lastFailure = nil
        return isConnected(scope)
    }

    /// Asks Health for both scopes again. iOS shows its sheet only for types the user has not
    /// decided yet, so after an allow or deny this returns without any UI; the Health app is the
    /// only place to change a decision. Nothing is marked connected here.
    func requestAccessAgain() async {
        guard store.isAvailable else { return }
        _ = await store.requestAccess(Set(HealthScope.allCases))
    }

    /// What iOS reports about writing one scope, for the Apple Health section.
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus {
        store.writeStatus(scope)
    }

    /// Stops syncing. Data already imported stays in the log. Any running import for the scope is
    /// invalidated before its next write or anchor commit (#35).
    func disconnect(_ scope: HealthScope) {
        invalidateGate(scope)
        defaults.removeObject(forKey: scope.ownerKey)
        defaults.removeObject(forKey: scope.connectedKey)
        defaults.removeObject(forKey: scope.anchorKey)
        if scope == .workouts { defaults.removeObject(forKey: HealthScope.swimAnchorKey) }
        if scope == .bodyMass { defaults.removeObject(forKey: Self.lastWeightKey) }
        defaults.set(defaults.integer(forKey: scope.generationKey) + 1, forKey: scope.generationKey)
    }

    /// Body mass is connected, but Health returned no reading from the last `quietWeights`. iOS
    /// answers a denied read with nothing, so this is the only sign of a missing permission.
    var weightsQuiet: Bool {
        guard isConnected(.bodyMass) else { return false }
        let seconds = defaults.double(forKey: Self.lastWeightKey)
        guard seconds > 0 else { return true }
        return now().timeIntervalSince(Date(timeIntervalSince1970: seconds)) > Self.quietWeights
    }

    /// Imports new cycling workouts from other apps. Returns how many were posted.
    @discardableResult
    func importRides() async throws(APIError) -> Int {
        guard let context = importContext(.workouts),
              let since = connectedAt(.workouts)?.addingTimeInterval(-Self.lookback)
        else { return 0 }
        guard let batch = await fetch(context, anchorKey: HealthScope.workouts.anchorKey, { anchor in
            try await self.store.rides(since: since, after: anchor)
        }) else { return 0 }
        let rides = batch.items.filter { !$0.fromThisApp }.compactMap(Self.workout)
        var posted = 0
        for ride in rides {
            guard isCurrent(context) else { return posted }
            let endpoint: Endpoint<Workout>
            do {
                endpoint = try Self.endpoint(.createSession(ride))
            } catch {
                lastFailure = .api(error)
                throw error
            }
            do {
                _ = try await app.send(endpoint)
            } catch {
                lastFailure = .api(error)
                throw error
            }
            posted += 1
        }
        guard isCurrent(context) else { return posted }
        defaults.set(batch.anchor, forKey: HealthScope.workouts.anchorKey)
        lastFailure = nil
        return posted
    }

    /// Imports new swimming workouts from other apps, like `importRides`. Returns how many were posted.
    @discardableResult
    func importSwims() async throws(APIError) -> Int {
        guard let context = importContext(.workouts),
              let since = connectedAt(.workouts)?.addingTimeInterval(-Self.lookback)
        else { return 0 }
        guard let batch = await fetch(context, anchorKey: HealthScope.swimAnchorKey, { anchor in
            try await self.store.swims(since: since, after: anchor)
        }) else { return 0 }
        let swims = batch.items.filter { !$0.fromThisApp }.compactMap(Self.workout)
        var posted = 0
        for swim in swims {
            guard isCurrent(context) else { return posted }
            let endpoint: Endpoint<Workout>
            do {
                endpoint = try Self.endpoint(.createSession(swim))
            } catch {
                lastFailure = .api(error)
                throw error
            }
            do {
                _ = try await app.send(endpoint)
            } catch {
                lastFailure = .api(error)
                throw error
            }
            posted += 1
        }
        guard isCurrent(context) else { return posted }
        defaults.set(batch.anchor, forKey: HealthScope.swimAnchorKey)
        lastFailure = nil
        return posted
    }

    /// Imports body mass from other apps, the latest reading per Berlin day. A day that already
    /// has a weigh-in takes the reading's weight and keeps its notes, unless this day already saw
    /// a newer reading here or in Health (#13). Returns how many days were posted or updated.
    @discardableResult
    func importWeights() async throws(APIError) -> Int {
        guard let context = importContext(.bodyMass),
              let since = connectedAt(.bodyMass)?.addingTimeInterval(-Self.lookback)
        else { return 0 }
        if defaults.integer(forKey: Self.weightImportVersionKey) < Self.weightImportVersion {
            defaults.removeObject(forKey: HealthScope.bodyMass.anchorKey)
        }
        guard let batch = await fetch(context, anchorKey: HealthScope.bodyMass.anchorKey, { anchor in
            try await self.store.weights(since: since, after: anchor)
        }) else { return 0 }
        // Own readings count too: they prove the read access the hint is about.
        noteLatestReading(batch.items)
        var highWater = loadHighWater(owner: context.identity)
        let entries = Self.latestPerDayDetailed(batch.items)
        var saved = 0
        for entry in entries {
            guard isCurrent(context) else { return saved }
            let dayKey = entry.day.description
            let measured = entry.measuredAt.timeIntervalSince1970
            if measured <= (highWater[dayKey] ?? -.greatestFiniteMagnitude) { continue }
            if !entry.fromThisApp {
                let didSave = try await save(entry.body, context: context)
                guard didSave else { return saved }
                saved += 1
            }
            // Own readings or a just-saved external one raise the bar for delayed samples.
            highWater[dayKey] = measured
            saveHighWater(highWater, owner: context.identity)
        }
        guard isCurrent(context) else { return saved }
        defaults.set(batch.anchor, forKey: HealthScope.bodyMass.anchorKey)
        defaults.set(Self.weightImportVersion, forKey: Self.weightImportVersionKey)
        saveHighWater(highWater, owner: context.identity)
        lastFailure = nil
        return saved
    }

    /// Posts the day; when it is taken, overwrites the weigh-in holding it. If that one was deleted
    /// meanwhile, the post goes out once more. False when invalidated before the write.
    private func save(_ entry: NewBodyweight, context: ImportContext) async throws(APIError) -> Bool {
        guard isCurrent(context) else { return false }
        do {
            _ = try await app.send(try Self.endpoint(.createBodyweight(entry)))
            return true
        } catch {
            guard case .conflict(_, let existing) = error else {
                lastFailure = .api(error)
                throw error
            }
            guard let existing else {
                guard isCurrent(context) else { return false }
                do {
                    _ = try await app.send(try Self.endpoint(.createBodyweight(entry)))
                    return true
                } catch {
                    lastFailure = .api(error)
                    throw error
                }
            }
            guard isCurrent(context) else { return false }
            do {
                _ = try await app.send(try Self.endpoint(.updateBodyweightWeight(id: existing, BodyweightWeight(weightKg: entry.weightKg))))
                return true
            } catch {
                lastFailure = .api(error)
                throw error
            }
        }
    }

    private func noteLatestReading(_ weights: [HealthWeight]) {
        guard let latest = weights.map(\.measuredAt).max() else { return }
        let seconds = latest.timeIntervalSince1970
        if seconds > defaults.double(forKey: Self.lastWeightKey) {
            defaults.set(seconds, forKey: Self.lastWeightKey)
        }
    }

    /// Writes a finished strength workout. Health is optional, so a failure is dropped. Returns
    /// whether the attempt succeeded, so a watch save-failure fallback knows to retry (#7).
    @discardableResult
    func exportStrength(start: Date, end: Date, syncIdentifier: String) async -> Bool {
        guard isConnected(.workouts), start < end else { return false }
        do {
            try await store.saveStrength(start: start, end: end, syncIdentifier: syncIdentifier)
            return true
        } catch {
            return false
        }
    }

    /// Writes a weigh-in made in the app.
    @discardableResult
    func exportWeight(kg: Double, at date: Date) async -> Bool {
        guard let identity = currentIdentity(), isConnected(.bodyMass) else { return false }
        do {
            try await store.saveWeight(kg: kg, at: date)
        } catch {
            return false
        }
        // Our own writing is the newest reading of its day, even before Health returns it.
        if let day = CalendarDate.today(now: date) {
            var highWater = loadHighWater(owner: identity)
            let seconds = date.timeIntervalSince1970
            if seconds > (highWater[day.description] ?? -.greatestFiniteMagnitude) {
                highWater[day.description] = seconds
                saveHighWater(highWater, owner: identity)
            }
        }
        return true
    }

    // MARK: - Account binding and cancellation

    /// The account identity device-local Health state belongs to. Before the stable server id
    /// existed this was the token scope; the first time the id is known the stored consent and
    /// high-water marks are restamped, so the same account stays connected instead of being
    /// asked again (#1).
    private func currentIdentity() -> String? {
        guard let stable = app.stableAccountIdentity else { return app.legacyAccountIdentity }
        migrateLegacyOwner(to: stable)
        return stable
    }

    /// Rewrites owner fields this build wrote under the token scope. Only the current token's
    /// scope is migrated, so another account's consent is never adopted.
    private func migrateLegacyOwner(to stable: String) {
        guard let legacy = app.legacyAccountIdentity, legacy != stable else { return }
        for scope in HealthScope.allCases where defaults.string(forKey: scope.ownerKey) == legacy {
            defaults.set(stable, forKey: scope.ownerKey)
        }
        if let data = defaults.data(forKey: Self.weightHighWaterKey),
           let highWater = try? MakarraJSON.decode(WeightHighWater.self, from: data),
           highWater.owner == legacy {
            saveHighWater(highWater.days, owner: stable)
        }
    }

    private struct ImportContext {
        let scope: HealthScope
        let identity: String
        let gateID: String
        let gate: HealthImportGate
    }

    private enum FetchOutcome<Value: Sendable>: Sendable {
        case success(HealthBatch<Value>)
        case invalidAnchor
        case failed
        case invalidated
    }

    private func importContext(_ scope: HealthScope) -> ImportContext? {
        guard let identity = currentIdentity(), isConnected(scope),
              let gateID = ensureGate(scope),
              let gate = Self.gates[gateID]
        else { return nil }
        return ImportContext(scope: scope, identity: identity, gateID: gateID, gate: gate)
    }

    private func isCurrent(_ context: ImportContext) -> Bool {
        guard !context.gate.isInvalid, let identity = currentIdentity(), identity == context.identity,
              defaults.string(forKey: context.scope.ownerKey) == context.identity,
              defaults.string(forKey: context.scope.gateKey) == context.gateID,
              connectedAt(context.scope) != nil
        else { return false }
        return true
    }

    private func openGate(_ scope: HealthScope) {
        let id = UUID().uuidString
        Self.gates[id] = HealthImportGate()
        defaults.set(id, forKey: scope.gateKey)
    }

    @discardableResult
    private func ensureGate(_ scope: HealthScope) -> String? {
        if let id = defaults.string(forKey: scope.gateKey) {
            if Self.gates[id] == nil { Self.gates[id] = HealthImportGate() }
            return id
        }
        guard connectedAt(scope) != nil else { return nil }
        openGate(scope)
        return defaults.string(forKey: scope.gateKey)
    }

    private func invalidateGate(_ scope: HealthScope) {
        guard let id = defaults.string(forKey: scope.gateKey) else { return }
        Self.gates[id]?.invalidate()
        Self.gates.removeValue(forKey: id)
        defaults.removeObject(forKey: scope.gateKey)
    }

    /// Drops every piece of another account's Health state before this account connects (#1).
    private func clearScope(_ scope: HealthScope) {
        defaults.removeObject(forKey: scope.anchorKey)
        if scope == .workouts { defaults.removeObject(forKey: HealthScope.swimAnchorKey) }
        if scope == .bodyMass {
            defaults.removeObject(forKey: Self.lastWeightKey)
            defaults.removeObject(forKey: Self.weightImportVersionKey)
            defaults.removeObject(forKey: Self.weightHighWaterKey)
        }
        defaults.removeObject(forKey: scope.connectedKey)
    }

    /// Runs one Health query and stops waiting the moment its gate is invalidated. A stored anchor
    /// this build cannot decode is dropped once and the query retried from the beginning (#34).
    private func fetch<Value: Sendable>(
        _ context: ImportContext,
        anchorKey: String,
        _ query: @escaping @Sendable (Data?) async throws -> HealthBatch<Value>
    ) async -> HealthBatch<Value>? {
        var reseeded = false
        while true {
            guard isCurrent(context) else { return nil }
            let anchor = reseeded ? nil : defaults.data(forKey: anchorKey)
            let outcome = await guarded(context.gate) {
                do {
                    return .success(try await query(anchor))
                } catch let error as HealthStoreError where error == .invalidAnchor {
                    return .invalidAnchor
                } catch {
                    return .failed
                }
            }
            switch outcome {
            case .success(let batch):
                return batch
            case .invalidAnchor:
                guard !reseeded else {
                    lastFailure = .read
                    return nil
                }
                defaults.removeObject(forKey: anchorKey)
                reseeded = true
            case .failed:
                lastFailure = .read
                return nil
            case .invalidated:
                return nil
            }
        }
    }

    private func guarded<Value: Sendable>(
        _ gate: HealthImportGate,
        _ query: @escaping @Sendable () async -> FetchOutcome<Value>
    ) async -> FetchOutcome<Value> {
        let once = ResumeOnce()
        return await withCheckedContinuation { (continuation: CheckedContinuation<FetchOutcome<Value>, Never>) in
            let queryTask = Task {
                let outcome = await query()
                if once.claim() { continuation.resume(returning: outcome) }
            }
            let watcher = Task { @MainActor in
                await gate.wait()
                guard !Task.isCancelled else { return }
                if once.claim() {
                    queryTask.cancel()
                    continuation.resume(returning: .invalidated)
                }
            }
            Task {
                _ = await queryTask.value
                watcher.cancel()
            }
        }
    }

    // MARK: - Body mass high-water marks (#13)

    private struct WeightHighWater: Codable {
        let owner: String
        var days: [String: Double]
    }

    private func loadHighWater(owner: String) -> [String: Double] {
        guard let data = defaults.data(forKey: Self.weightHighWaterKey),
              let stored = try? MakarraJSON.decode(WeightHighWater.self, from: data),
              stored.owner == owner
        else { return [:] }
        return stored.days
    }

    private func saveHighWater(_ days: [String: Double], owner: String) {
        guard let data = try? MakarraJSON.encode(WeightHighWater(owner: owner, days: days)) else { return }
        defaults.set(data, forKey: Self.weightHighWaterKey)
    }

    private func connectedAt(_ scope: HealthScope) -> Date? {
        let seconds = defaults.double(forKey: scope.connectedKey)
        return seconds > 0 ? Date(timeIntervalSince1970: seconds) : nil
    }

    private static func endpoint<Response>(_ make: @autoclosure () throws(UnencodableBody) -> Endpoint<Response>) throws(APIError) -> Endpoint<Response> {
        do {
            return try make()
        } catch {
            throw .invalidRequest(error.detail)
        }
    }

    /// The API body for one ride, clamped to what `POST /api/sessions` accepts. The duration is
    /// the workout's active duration, so pauses do not count as moving minutes (#33).
    static func workout(_ ride: HealthRide) -> NewWorkout? {
        guard let day = CalendarDate.today(now: ride.start) else { return nil }
        let minutes = Int((ride.duration / 60).rounded())
        return .bike(
            clientRequestID: "hk-" + ride.id.uuidString.lowercased(),
            performedOn: day,
            notes: ride.sourceName.isEmpty ? nil : ride.sourceName,
            durationMin: min(max(minutes, 1), 600),
            distanceKm: ride.distanceKm.flatMap { (0...500).contains($0) ? ($0 * 100).rounded() / 100 : nil },
            kcal: ride.kcal.flatMap { (0...10_000).contains($0) ? Int($0.rounded()) : nil }
        )
    }

    /// The API body for one swim. Open water has no pool length; a pool swim keeps the lap length
    /// Health recorded, rounded to whole meters, or none when it is missing or out of range. The
    /// duration is the workout's active duration, so pauses do not count (#33).
    static func workout(_ swim: HealthSwim) -> NewWorkout? {
        guard let day = CalendarDate.today(now: swim.start) else { return nil }
        let minutes = Int((swim.duration / 60).rounded())
        let lap = swim.lapLengthM.map { Int($0.rounded()) }.flatMap { (10...100).contains($0) ? $0 : nil }
        return .swim(
            clientRequestID: "hk-" + swim.id.uuidString.lowercased(),
            performedOn: day,
            notes: swim.sourceName.isEmpty ? nil : swim.sourceName,
            durationMin: min(max(minutes, 1), 600),
            distanceM: swim.distanceM.map { Int($0.rounded()) }.flatMap { (0...100_000).contains($0) ? $0 : nil },
            poolLengthM: swim.location == .openWater ? nil : lap,
            kcal: swim.kcal.flatMap { (0...10_000).contains($0) ? Int($0.rounded()) : nil }
        )
    }

    private struct DayReading {
        let day: CalendarDate
        let measuredAt: Date
        let kg: Double
        let fromThisApp: Bool

        var body: NewBodyweight {
            NewBodyweight(measuredOn: day, weightKg: (kg * 10).rounded() / 10, notes: nil)
        }
    }

    private static func latestPerDayDetailed(_ weights: [HealthWeight]) -> [DayReading] {
        var latest: [CalendarDate: DayReading] = [:]
        for weight in weights where (30...300).contains(weight.kg) {
            guard let day = CalendarDate.today(now: weight.measuredAt) else { continue }
            if let kept = latest[day], kept.measuredAt >= weight.measuredAt { continue }
            latest[day] = DayReading(day: day, measuredAt: weight.measuredAt, kg: weight.kg, fromThisApp: weight.fromThisApp)
        }
        return latest.values.sorted { $0.day < $1.day }
    }

    /// The last reading of each Berlin calendar day, oldest day first. Readings outside the API's
    /// 30–300 kg are dropped. A day whose last reading this app wrote is left out: that weigh-in is
    /// already in the log and newer than the scale's.
    static func latestPerDay(_ weights: [HealthWeight]) -> [NewBodyweight] {
        latestPerDayDetailed(weights).filter { !$0.fromThisApp }.map(\.body)
    }
}
