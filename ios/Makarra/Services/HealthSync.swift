import Foundation

/// Moves data between Apple Health and the API. Imports post with ids derived from the Health
/// sample, so a repeated import is a harmless replay; the anchor only advances once every post of
/// a batch went through. Samples this app wrote are skipped, so exports never come back in. For
/// body mass Health wins: a reading from another app replaces the weigh-in of its day.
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

    private let app: LoginState
    private let store: any HealthStore
    private let defaults: UserDefaults
    private let now: @Sendable () -> Date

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

    func isConnected(_ scope: HealthScope) -> Bool {
        connectedAt(scope) != nil
    }

    /// Asks iOS for access and remembers the scope as connected. iOS never tells an app whether
    /// read access was denied; a denied read just returns nothing.
    func connect(_ scope: HealthScope) async -> Bool {
        guard await store.requestAccess(scope) else { return false }
        if connectedAt(scope) == nil {
            defaults.set(now().timeIntervalSince1970, forKey: scope.connectedKey)
        }
        return true
    }

    /// Asks Health for both scopes again. iOS shows its sheet only for types the user has not
    /// decided yet, so after an allow or deny this returns without any UI; the Health app is the
    /// only place to change a decision. Nothing is marked connected here.
    func requestAccessAgain() async {
        guard store.isAvailable else { return }
        _ = await store.requestAccess(.workouts)
        _ = await store.requestAccess(.bodyMass)
    }

    /// What iOS reports about writing one scope, for the Apple Health section.
    func writeStatus(_ scope: HealthScope) -> HealthWriteStatus {
        store.writeStatus(scope)
    }

    /// Stops syncing. Data already imported stays in the log.
    func disconnect(_ scope: HealthScope) {
        defaults.removeObject(forKey: scope.connectedKey)
        defaults.removeObject(forKey: scope.anchorKey)
        if scope == .workouts { defaults.removeObject(forKey: HealthScope.swimAnchorKey) }
        if scope == .bodyMass { defaults.removeObject(forKey: Self.lastWeightKey) }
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
        guard let since = importStart(.workouts) else { return 0 }
        let batch: HealthBatch<HealthRide>
        do {
            batch = try await store.rides(since: since, after: defaults.data(forKey: HealthScope.workouts.anchorKey))
        } catch {
            return 0
        }
        let rides = batch.items.filter { !$0.fromThisApp }.compactMap(Self.workout)
        for ride in rides {
            _ = try await app.send(try Self.endpoint(.createSession(ride)))
        }
        defaults.set(batch.anchor, forKey: HealthScope.workouts.anchorKey)
        return rides.count
    }

    /// Imports new swimming workouts from other apps, like `importRides`. Returns how many were posted.
    @discardableResult
    func importSwims() async throws(APIError) -> Int {
        guard let since = importStart(.workouts) else { return 0 }
        let batch: HealthBatch<HealthSwim>
        do {
            batch = try await store.swims(since: since, after: defaults.data(forKey: HealthScope.swimAnchorKey))
        } catch {
            return 0
        }
        let swims = batch.items.filter { !$0.fromThisApp }.compactMap(Self.workout)
        for swim in swims {
            _ = try await app.send(try Self.endpoint(.createSession(swim)))
        }
        defaults.set(batch.anchor, forKey: HealthScope.swimAnchorKey)
        return swims.count
    }

    /// Imports body mass from other apps, the latest reading per Berlin day. A day that already
    /// has a weigh-in takes the reading's weight and keeps its notes. Returns how many days were
    /// posted or updated.
    @discardableResult
    func importWeights() async throws(APIError) -> Int {
        guard let since = importStart(.bodyMass) else { return 0 }
        if defaults.integer(forKey: Self.weightImportVersionKey) < Self.weightImportVersion {
            defaults.removeObject(forKey: HealthScope.bodyMass.anchorKey)
        }
        let batch: HealthBatch<HealthWeight>
        do {
            batch = try await store.weights(since: since, after: defaults.data(forKey: HealthScope.bodyMass.anchorKey))
        } catch {
            return 0
        }
        // Own readings count too: they prove the read access the hint is about.
        noteLatestReading(batch.items)
        let entries = Self.latestPerDay(batch.items)
        for entry in entries {
            try await save(entry)
        }
        defaults.set(batch.anchor, forKey: HealthScope.bodyMass.anchorKey)
        defaults.set(Self.weightImportVersion, forKey: Self.weightImportVersionKey)
        return entries.count
    }

    /// Posts the day; when it is taken, overwrites the weigh-in holding it. If that one was deleted
    /// meanwhile, the post goes out once more.
    private func save(_ entry: NewBodyweight) async throws(APIError) {
        do {
            _ = try await app.send(try Self.endpoint(.createBodyweight(entry)))
        } catch {
            guard case .conflict(_, let existing) = error else { throw error }
            guard let existing else {
                _ = try await app.send(try Self.endpoint(.createBodyweight(entry)))
                return
            }
            _ = try await app.send(try Self.endpoint(.updateBodyweightWeight(id: existing, BodyweightWeight(weightKg: entry.weightKg))))
        }
    }

    private func noteLatestReading(_ weights: [HealthWeight]) {
        guard let latest = weights.map(\.measuredAt).max() else { return }
        let seconds = latest.timeIntervalSince1970
        if seconds > defaults.double(forKey: Self.lastWeightKey) {
            defaults.set(seconds, forKey: Self.lastWeightKey)
        }
    }

    /// Writes a finished strength workout. Health is optional, so a failure is dropped.
    func exportStrength(start: Date, end: Date, syncIdentifier: String) async {
        guard isConnected(.workouts), start < end else { return }
        try? await store.saveStrength(start: start, end: end, syncIdentifier: syncIdentifier)
    }

    /// Writes a weigh-in made in the app.
    func exportWeight(kg: Double, at date: Date) async {
        guard isConnected(.bodyMass) else { return }
        try? await store.saveWeight(kg: kg, at: date)
    }

    private func connectedAt(_ scope: HealthScope) -> Date? {
        let seconds = defaults.double(forKey: scope.connectedKey)
        return seconds > 0 ? Date(timeIntervalSince1970: seconds) : nil
    }

    private func importStart(_ scope: HealthScope) -> Date? {
        connectedAt(scope).map { $0.addingTimeInterval(-Self.lookback) }
    }

    private static func endpoint<Response>(_ make: @autoclosure () throws(UnencodableBody) -> Endpoint<Response>) throws(APIError) -> Endpoint<Response> {
        do {
            return try make()
        } catch {
            throw .invalidRequest(error.detail)
        }
    }

    /// The API body for one ride, clamped to what `POST /api/sessions` accepts.
    static func workout(_ ride: HealthRide) -> NewWorkout? {
        guard let day = CalendarDate.today(now: ride.start) else { return nil }
        let minutes = Int((ride.end.timeIntervalSince(ride.start) / 60).rounded())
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
    /// Health recorded, rounded to whole meters, or none when it is missing or out of range.
    static func workout(_ swim: HealthSwim) -> NewWorkout? {
        guard let day = CalendarDate.today(now: swim.start) else { return nil }
        let minutes = Int((swim.end.timeIntervalSince(swim.start) / 60).rounded())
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

    /// The last reading of each Berlin calendar day, oldest day first. Readings outside the API's
    /// 30–300 kg are dropped. A day whose last reading this app wrote is left out: that weigh-in is
    /// already in the log and newer than the scale's.
    static func latestPerDay(_ weights: [HealthWeight]) -> [NewBodyweight] {
        var latest: [CalendarDate: HealthWeight] = [:]
        for weight in weights where (30...300).contains(weight.kg) {
            guard let day = CalendarDate.today(now: weight.measuredAt) else { continue }
            if let kept = latest[day], kept.measuredAt >= weight.measuredAt { continue }
            latest[day] = weight
        }
        return latest.filter { !$0.value.fromThisApp }.sorted { $0.key < $1.key }.map { day, weight in
            NewBodyweight(measuredOn: day, weightKg: (weight.kg * 10).rounded() / 10, notes: nil)
        }
    }
}
