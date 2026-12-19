import Foundation
import Observation

/// Pure helpers for the Tracking and Verlauf tabs.
enum LogFormat {
    /// "62 min · 28,4 km · 640 kcal"; empty fields are left out.
    static func ride(_ ride: BikeWorkout, locale: Locale = .current) -> String {
        var parts = ["\(ride.durationMin) min"]
        if let km = ride.distanceKm {
            parts.append(String(localized: "\(km.formatted(.number.precision(.fractionLength(0...1)).locale(locale))) km"))
        }
        if let kcal = ride.kcal {
            parts.append(String(localized: "\(kcal) kcal"))
        }
        return parts.joined(separator: " · ")
    }

    /// "40 min · 1.500 m · 2:40 /100 m · 60 Bahnen"; empty fields are left out.
    static func swim(_ swim: SwimWorkout, locale: Locale = .current) -> String {
        var parts = ["\(swim.durationMin) min"]
        if let meters = swim.distanceM {
            parts.append(String(localized: "\(meters.formatted(.number.locale(locale))) m"))
        }
        if let pace = pace(durationMin: swim.durationMin, distanceM: swim.distanceM) {
            parts.append(String(localized: "\(pace) /100 m"))
        }
        if let laps = swim.laps {
            parts.append(String(localized: "\(laps) Bahnen"))
        }
        return parts.joined(separator: " · ")
    }

    /// Minutes per 100 m as "m:ss", rounded to the second; nil without a distance. The Worker's
    /// `swimPace` in src/domain/swim.ts uses the same rule.
    static func pace(durationMin: Int, distanceM: Int?) -> String? {
        guard let distanceM, distanceM > 0 else { return nil }
        let seconds = Int((Double(durationMin * 60 * 100) / Double(distanceM)).rounded())
        let rest = seconds % 60
        return "\(seconds / 60):\(rest < 10 ? "0" : "")\(rest)"
    }

    /// Swim minutes and meters inside the week that starts on `weekStart`.
    static func swimTotals(_ swims: [SwimWorkout], weekStart: CalendarDate) -> (minutes: Int, meters: Int) {
        guard let weekEnd = weekStart.adding(days: 6) else { return (0, 0) }
        let inWeek = swims.filter { $0.performedOn >= weekStart && $0.performedOn <= weekEnd }
        return (inWeek.reduce(0) { $0 + $1.durationMin }, inWeek.reduce(0) { $0 + ($1.distanceM ?? 0) })
    }

    /// Exercise names of a strength workout, in order.
    static func strength(_ workout: StrengthWorkout) -> String {
        workout.exercises.isEmpty ? String(localized: "Keine Übungen") : workout.exercises.map(\.displayName).joined(separator: " · ")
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
        return String(localized: "\(text) kg")
    }

    /// "8 × 60 kg" for strength, "45 s" for a hold (ADR-016), "5:00 · Stufe 3" for cardio.
    static func set(_ set: SetEntry, timed: Bool = false, locale: Locale = .current) -> String {
        if timed, let seconds = set.durationS { return HoldFormat.hold(seconds: seconds, weightKg: set.weightKg, locale: locale) }
        if let interval = set.cardio { return CardioFormat.interval(interval, locale: locale) }
        return "\(set.reps) × \(loadKg(set.weightKg, locale: locale))"
    }

    /// "Drop · RPE 8,5 · RIR 2" for a set with a set type or rating (#288); nil for a plain set.
    static func effort(_ set: SetEntry, locale: Locale = .current) -> String? {
        var parts: [String] = []
        if set.setType != .normal { parts.append(set.setType.title) }
        if let rpe = set.rpe {
            parts.append("RPE " + rpe.formatted(.number.precision(.fractionLength(0...1)).locale(locale)))
        }
        if let rir = set.rir { parts.append("RIR " + String(rir)) }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    static func kg(_ value: Double, locale: Locale = .current) -> String {
        String(localized: "\(value.formatted(.number.precision(.fractionLength(0...1)).locale(locale))) kg")
    }

    /// Sets carry quarter kilos like 61.25 kg through to history (#55); body mass keeps one decimal.
    static func loadKg(_ value: Double, locale: Locale = .current) -> String {
        String(localized: "\(value.formatted(.number.precision(.fractionLength(0...2)).locale(locale))) kg")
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
    case swim

    var id: Self { self }

    var title: String {
        switch self {
        case .all: String(localized: "Alle")
        case .strength: String(localized: "Kraft")
        case .bike: String(localized: "Rad")
        case .swim: String(localized: "Schwimmen")
        }
    }

    var filter: WorkoutFilter? {
        switch self {
        case .all: nil
        case .strength: .strength
        case .bike: .bike
        case .swim: .swim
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
    /// Oldest `performed_on` the server returned so far, including types this build skips (#39).
    @ObservationIgnored private var oldestDate: CalendarDate?
    /// The workout revision the current content came from; nil until the first page loaded (#38).
    @ObservationIgnored private var loadedRevision: Int?

    init(app: LoginState, scope: WorkoutScope = .all) {
        self.app = app
        self.scope = scope
    }

    var workouts: [Workout] { content.value ?? [] }

    /// True when a confirmed write changed the workouts since this list last loaded (#38).
    var isStale: Bool { loadedRevision != app.workoutsRevision }

    func reloadIfStale() async {
        guard isStale else { return }
        await reload()
    }

    /// Fetches the first page again. The old list stays on screen until the new one replaces it;
    /// a new scope shows the placeholder, because the old list belongs to another filter.
    func reload(scope next: WorkoutScope? = nil) async {
        if let next, next != scope {
            scope = next
            content = .loading
            oldestDate = nil
            reachedEnd = false
        } else {
            content = content.reloading
        }
        generation += 1
        let current = generation
        let revision = app.workoutsRevision
        let result = await page(before: nil)
        guard current == generation else { return }
        switch result {
        case .success(let page):
            oldestDate = page.oldestPerformedOn
            reachedEnd = page.rawCount < Self.pageSize
            loadedRevision = revision
            error = nil
        case .failure(let failure):
            if content.value != nil { error = failure }
        }
        content = content.finished(result.map(\.sessions))
    }

    func loadMore() async {
        guard !paging, !reachedEnd, content.value != nil, let cursor = oldestDate,
              let inclusive = cursor.adding(days: 1)
        else { return }
        paging = true
        defer { paging = false }
        let current = generation
        let result = await page(before: inclusive)
        guard current == generation else { return }
        switch result {
        case .failure(let failure):
            error = failure
        case .success(let page):
            let known = Swift.Set(workouts.map(\.id))
            let fresh = page.sessions.filter { !known.contains($0.id) }
            if !fresh.isEmpty {
                append(fresh)
                oldestDate = page.oldestPerformedOn ?? cursor
                reachedEnd = page.rawCount < Self.pageSize
                error = nil
                return
            }
            guard page.rawCount >= Self.pageSize else {
                reachedEnd = true
                error = nil
                return
            }
            // The boundary day alone fills a page, so an inclusive query keeps returning the same
            // rows; skip to the day before it so older days are not lost (#39).
            await loadOlderPage(before: cursor, generation: current)
        }
    }

    private func loadOlderPage(before cursor: CalendarDate, generation current: Int) async {
        let result = await page(before: cursor)
        guard current == generation else { return }
        switch result {
        case .failure(let failure):
            error = failure
        case .success(let page):
            let known = Swift.Set(workouts.map(\.id))
            append(page.sessions.filter { !known.contains($0.id) })
            error = nil
            let next = page.oldestPerformedOn
            let advanced = next.map { $0 < cursor } ?? false
            oldestDate = next ?? cursor
            reachedEnd = page.rawCount < Self.pageSize || !advanced
        }
    }

    private func append(_ fresh: [Workout]) {
        guard !fresh.isEmpty else { return }
        content = content.map { $0 + fresh }
    }

    private func page(before: CalendarDate?) async -> Result<WorkoutList, APIError> {
        do {
            return .success(try await app.send(.sessions(limit: Self.pageSize, type: scope.filter, before: before)))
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

    var swims: [SwimWorkout] {
        compactMap { if case .swim(let swim) = $0 { swim } else { nil } }
    }
}

/// What a create sheet reports back: saved, or a day that already has a weigh-in.
enum SaveOutcome: Equatable {
    case saved
    case dateTaken(existingID: String?)
    case failed(APIError)
}
