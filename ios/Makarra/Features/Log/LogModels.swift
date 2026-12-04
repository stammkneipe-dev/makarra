import Foundation
import Observation

/// Pure helpers for the Tracking and Verlauf tabs.
enum LogFormat {
    /// "62 min · 28,4 km · 640 kcal"; empty fields are left out.
    static func ride(_ ride: BikeWorkout, locale: Locale = .current) -> String {
        var parts = ["\(ride.durationMin) min"]
        if let km = ride.distanceKm {
            parts.append(km.formatted(.number.precision(.fractionLength(0...1)).locale(locale)) + " km")
        }
        if let kcal = ride.kcal {
            parts.append("\(kcal) kcal")
        }
        return parts.joined(separator: " · ")
    }

    /// Exercise names of a strength workout, in order.
    static func strength(_ workout: StrengthWorkout) -> String {
        workout.exercises.isEmpty ? "Keine Übungen" : workout.exercises.map(\.displayName).joined(separator: " · ")
    }

    /// Ride minutes inside the week that starts on `weekStart`.
    static func rideMinutes(_ rides: [BikeWorkout], weekStart: CalendarDate) -> Int {
        guard let weekEnd = weekStart.adding(days: 6) else { return 0 }
        return rides.filter { $0.performedOn >= weekStart && $0.performedOn <= weekEnd }.reduce(0) { $0 + $1.durationMin }
    }

    /// "+1,2 kg" with a sign, or nil.
    static func signedKg(_ value: Double?, locale: Locale = .current) -> String? {
        guard let value else { return nil }
        let text = value.formatted(.number.precision(.fractionLength(1)).sign(strategy: .always()).locale(locale))
        return text + " kg"
    }

    /// "8 × 60 kg" for strength, "45 s" for a hold (ADR-016), "5:00 · Stufe 3" for cardio.
    static func set(_ set: SetEntry, timed: Bool = false, locale: Locale = .current) -> String {
        if timed, let seconds = set.durationS { return HoldFormat.hold(seconds: seconds, weightKg: set.weightKg, locale: locale) }
        if let interval = set.cardio { return CardioFormat.interval(interval, locale: locale) }
        return "\(set.reps) × \(kg(set.weightKg, locale: locale))"
    }

    static func kg(_ value: Double, locale: Locale = .current) -> String {
        value.formatted(.number.precision(.fractionLength(0...1)).locale(locale)) + " kg"
    }
}

/// The y-axis of the Gewicht trend.
enum WeightChart {
    /// Whole kilograms around the readings with at least 1 kg of room on each side, so a steady
    /// weight still shows its small changes instead of a flat line on a 0–100 axis.
    static func domain(_ weights: [Double]) -> ClosedRange<Double> {
        guard let low = weights.min(), let high = weights.max() else { return 0...1 }
        return (low - 1).rounded(.down)...(high + 1).rounded(.up)
    }
}

/// The filter in the Verlauf tab, mapped to `?type=`.
enum WorkoutScope: String, CaseIterable, Identifiable, Sendable {
    case all
    case strength
    case bike

    var id: Self { self }

    var title: String {
        switch self {
        case .all: "Alle"
        case .strength: "Kraft"
        case .bike: "Rad"
        }
    }

    var filter: WorkoutFilter? {
        switch self {
        case .all: nil
        case .strength: .strength
        case .bike: .bike
        }
    }
}

/// Pages back through `GET /api/sessions` with `before`. The server's `before` is an exclusive
/// date, so a page boundary can split a day with several workouts; those are fetched again and
/// removed by id instead of being lost.
@MainActor
@Observable
final class WorkoutHistory {
    static let pageSize = 30

    /// The first page, then every page appended to it. `loading` until the first page arrives.
    private(set) var content: Loadable<[Workout]> = .loading
    private(set) var reachedEnd = false
    private(set) var error: APIError?
    private(set) var scope: WorkoutScope

    @ObservationIgnored private let app: LoginState
    @ObservationIgnored private var paging = false
    /// Bumped by every reload, so a page that arrives after a newer reload is dropped.
    @ObservationIgnored private var generation = 0

    init(app: LoginState, scope: WorkoutScope = .all) {
        self.app = app
        self.scope = scope
    }

    var workouts: [Workout] { content.value ?? [] }

    /// Fetches the first page again. The old list stays on screen until the new one replaces it;
    /// a new scope shows the placeholder, because the old list belongs to another filter.
    func reload(scope next: WorkoutScope? = nil) async {
        if let next, next != scope {
            scope = next
            content = .loading
        } else {
            content = content.reloading
        }
        generation += 1
        let current = generation
        let result = await page(before: nil)
        guard current == generation else { return }
        switch result {
        case .success(let page):
            reachedEnd = page.count < Self.pageSize
            error = nil
        case .failure(let failure):
            if content.value != nil { error = failure }
        }
        content = content.finished(result)
    }

    func loadMore() async {
        guard !paging, !reachedEnd, let loaded = content.value else { return }
        paging = true
        defer { paging = false }
        let current = generation
        let result = await page(before: loaded.last?.performedOn.adding(days: 1))
        guard current == generation else { return }
        switch result {
        case .success(let page):
            let known = Swift.Set(workouts.map(\.id))
            let fresh = page.filter { !known.contains($0.id) }
            content = content.map { $0 + fresh }
            reachedEnd = page.count < Self.pageSize || fresh.isEmpty
            error = nil
        case .failure(let failure):
            error = failure
        }
    }

    private func page(before: CalendarDate?) async -> Result<[Workout], APIError> {
        do {
            return .success(try await app.send(.sessions(limit: Self.pageSize, type: scope.filter, before: before)).sessions)
        } catch {
            return .failure(error)
        }
    }

    func appSend<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Response {
        try await app.send(endpoint)
    }

    func delete(_ workout: Workout) async {
        do {
            _ = try await app.send(.deleteSession(id: workout.id))
            content = content.map { $0.filter { $0.id != workout.id } }
        } catch {
            self.error = error
        }
    }


    func clearError() {
        error = nil
    }

    func report(_ error: APIError) {
        self.error = error
    }
}

extension [Workout] {
    var rides: [BikeWorkout] {
        compactMap { if case .bike(let ride) = $0 { ride } else { nil } }
    }
}

/// What a create sheet reports back: saved, or a day that already has a weigh-in.
enum SaveOutcome: Equatable {
    case saved
    case dateTaken(existingID: String?)
    case failed(APIError)
}
