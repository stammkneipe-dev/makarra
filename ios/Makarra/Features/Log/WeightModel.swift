import Foundation
import Observation

/// The Gewicht tracker: trend window, weigh-in list, create, edit, delete.
@MainActor
@Observable
final class WeightModel {
    /// `loading` until the first weigh-in list arrives; refreshes keep the old log on screen.
    private(set) var log: Loadable<WeightLog> = .loading
    private(set) var error: APIError?
    /// Mirrors `health.isConnected(.bodyMass)`. HealthSync keeps it in UserDefaults, which SwiftUI
    /// does not observe, so the connect row would stay until the next launch without this.
    private(set) var healthConnected: Bool
    /// Connected, but no reading came from Health for a week: the read permission may be off.
    /// Set after each import, so it never flashes before the first one finished.
    private(set) var healthQuiet = false
    /// Why the last Health import did nothing; nil after it succeeded (#34).
    private(set) var healthFailure: HealthSyncFailure?

    @ObservationIgnored private let app: LoginState
    @ObservationIgnored let health: HealthSync

    init(app: LoginState, health: HealthSync? = nil) {
        self.app = app
        let sync = health ?? HealthSync(app: app)
        self.health = sync
        healthConnected = sync.isConnected(.bodyMass)
    }

    static let quietHint = String(localized: "Aus Apple Health kommen keine Werte. Prüfe in Health → Apps → Makarra, ob Körpergewicht lesen erlaubt ist.")

    var entries: [Bodyweight] { log.value?.entries ?? [] }

    /// Shows the server's log first, then pulls new readings from Health and reloads only if
    /// some came in, so a slow Health query never holds back the list.
    func refresh() async {
        // Picks up a "Trennen" from Einstellungen.
        healthConnected = health.isConnected(.bodyMass)
        await load()
        do {
            if try await health.importWeights() > 0 { await load() }
        } catch {
            self.error = error
        }
        healthConnected = health.isConnected(.bodyMass)
        healthQuiet = health.weightsQuiet
        healthFailure = health.lastFailure
    }

    func connectHealth() async {
        guard await health.connect(.bodyMass) else { return }
        healthConnected = true
        await refresh()
    }

    func load() async {
        log = log.reloading
        async let trendResult = result(.trend(weeks: 26))
        async let listResult = result(.bodyweight(limit: 100))
        let (loadedTrend, loadedList) = await (trendResult, listResult)
        let next = log.finished(WeightLog.combine(trend: loadedTrend, list: loadedList.map(\.entries)))
        // A failed first load shows its own state; an alert on top would say the same twice.
        if next.value != nil, let failure = WeightLog.failure(trend: loadedTrend, list: loadedList) { error = failure }
        log = next
        await WidgetSync(app: app).refresh()
    }

    /// `measuredAt` is the moment written to Health; edits are not re-exported.
    func create(on date: CalendarDate, weightKg: Double, notes: String?, measuredAt: Date = Date()) async -> SaveOutcome {
        let endpoint: Endpoint<Bodyweight>
        do {
            endpoint = try .createBodyweight(NewBodyweight(measuredOn: date, weightKg: weightKg, notes: notes))
        } catch {
            return .failed(.invalidRequest(error.detail))
        }
        let outcome = await save(endpoint)
        if outcome == .saved {
            await health.exportWeight(kg: weightKg, at: measuredAt)
        }
        return outcome
    }

    func update(_ entry: Bodyweight, weightKg: Double, notes: String?) async -> SaveOutcome {
        let endpoint: Endpoint<Bodyweight>
        do {
            endpoint = try .updateBodyweight(id: entry.id, BodyweightUpdate(weightKg: weightKg, notes: notes))
        } catch {
            return .failed(.invalidRequest(error.detail))
        }
        return await save(endpoint)
    }

    func delete(_ entry: Bodyweight) async {
        do {
            _ = try await app.send(.deleteBodyweight(id: entry.id))
            log = log.map { $0.removing(id: entry.id) }
            await load()
        } catch {
            self.error = error
        }
    }

    func entry(id: String) -> Bodyweight? {
        entries.first { $0.id == id }
    }

    /// The listed entry, or the row fetched by its id when the conflict's day is older than the
    /// loaded page (#45), so it can still be edited.
    func resolveEntry(id: String) async -> Bodyweight? {
        if let existing = entry(id: id) { return existing }
        return try? await app.send(.bodyweight(id: id))
    }

    func clearError() {
        error = nil
    }

    private func save(_ endpoint: Endpoint<Bodyweight>) async -> SaveOutcome {
        do {
            _ = try await app.send(endpoint)
            await load()
            return .saved
        } catch {
            if case .conflict(_, let id) = error { return .dateTaken(existingID: id) }
            return .failed(error)
        }
    }

    private func result<Response>(_ endpoint: Endpoint<Response>) async -> Result<Response, APIError> {
        do {
            return .success(try await app.send(endpoint))
        } catch {
            return .failure(error)
        }
    }
}

/// What the Gewicht page shows. The list decides whether the page loaded; a missing trend only
/// hides the chart.
struct WeightLog: Equatable, Sendable {
    var trend: TrendResponse?
    var entries: [Bodyweight]

    static func combine(trend: Result<TrendResponse, APIError>, list: Result<[Bodyweight], APIError>) -> Result<WeightLog, APIError> {
        list.map { WeightLog(trend: try? trend.get(), entries: $0) }
    }

    /// The error to report for a load whose list arrived. The list's own error wins.
    static func failure(trend: Result<TrendResponse, APIError>, list: Result<BodyweightList, APIError>) -> APIError? {
        if case .failure(let error) = list { return error }
        if case .failure(let error) = trend { return error }
        return nil
    }

    func removing(id: String) -> WeightLog {
        WeightLog(trend: trend, entries: entries.filter { $0.id != id })
    }
}

/// `PATCH /api/bodyweight/:id`. The date is fixed once a weigh-in exists; `notes == nil` clears it.
struct BodyweightUpdate: Encodable, Sendable, Equatable {
    let weightKg: Double
    let notes: String?

    enum CodingKeys: String, CodingKey {
        case weightKg = "weight_kg"
        case notes
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(weightKg, forKey: .weightKg)
        try container.encode(notes, forKey: .notes)
    }
}

/// `PATCH /api/bodyweight/:id` with the weight only, so the notes stay as they are.
struct BodyweightWeight: Encodable, Sendable, Equatable {
    let weightKg: Double

    enum CodingKeys: String, CodingKey {
        case weightKg = "weight_kg"
    }
}

extension Endpoint where Response == Bodyweight {
    static func bodyweight(id: String) -> Self {
        Endpoint(.get, ["api", "bodyweight", id])
    }

    static func updateBodyweight(id: String, _ update: BodyweightUpdate) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "bodyweight", id], body: try MakarraJSON.encode(update))
    }

    static func updateBodyweightWeight(id: String, _ update: BodyweightWeight) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "bodyweight", id], body: try MakarraJSON.encode(update))
    }
}
