import Foundation

/// Moves data between Apple Health and the API. Imports post with ids derived from the Health
/// sample, so a repeated import is a harmless replay; the anchor only advances once every post of
/// a batch went through. Samples this app wrote are skipped, so exports never come back in.
@MainActor
final class HealthSync {
    /// How far back the first import after connecting reaches.
    static let lookback: TimeInterval = 30 * 24 * 60 * 60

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

    /// Stops syncing. Data already imported stays in the log.
    func disconnect(_ scope: HealthScope) {
        defaults.removeObject(forKey: scope.connectedKey)
        defaults.removeObject(forKey: scope.anchorKey)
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

    /// Imports body mass from other apps, the latest reading per Berlin day. Returns how many days
    /// were posted; a day that already has a weigh-in counts as done.
    @discardableResult
    func importWeights() async throws(APIError) -> Int {
        guard let since = importStart(.bodyMass) else { return 0 }
        let batch: HealthBatch<HealthWeight>
        do {
            batch = try await store.weights(since: since, after: defaults.data(forKey: HealthScope.bodyMass.anchorKey))
        } catch {
            return 0
        }
        let entries = Self.latestPerDay(batch.items.filter { !$0.fromThisApp })
        for entry in entries {
            do {
                _ = try await app.send(try Self.endpoint(.createBodyweight(entry)))
            } catch {
                guard case .conflict = error else { throw error }
            }
        }
        defaults.set(batch.anchor, forKey: HealthScope.bodyMass.anchorKey)
        return entries.count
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

    /// The last reading of each Berlin calendar day, oldest day first. Readings outside the API's
    /// 30–300 kg are dropped.
    static func latestPerDay(_ weights: [HealthWeight]) -> [NewBodyweight] {
        var latest: [CalendarDate: HealthWeight] = [:]
        for weight in weights where (30...300).contains(weight.kg) {
            guard let day = CalendarDate.today(now: weight.measuredAt) else { continue }
            if let kept = latest[day], kept.measuredAt >= weight.measuredAt { continue }
            latest[day] = weight
        }
        return latest.sorted { $0.key < $1.key }.map { day, weight in
            NewBodyweight(measuredOn: day, weightKg: (weight.kg * 10).rounded() / 10, notes: nil)
        }
    }
}
