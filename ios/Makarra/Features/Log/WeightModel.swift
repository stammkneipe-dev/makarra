import Foundation
import Observation

/// The Gewicht tracker: trend window, weigh-in list, create, edit, delete.
@MainActor
@Observable
final class WeightModel {
    private(set) var trend: TrendResponse?
    private(set) var entries: [Bodyweight] = []
    private(set) var error: APIError?
    /// Mirrors `health.isConnected(.bodyMass)`. HealthSync keeps it in UserDefaults, which SwiftUI
    /// does not observe, so the connect row would stay until the next launch without this.
    private(set) var healthConnected: Bool

    @ObservationIgnored private let app: LoginState
    @ObservationIgnored let health: HealthSync

    init(app: LoginState, health: HealthSync? = nil) {
        self.app = app
        let sync = health ?? HealthSync(app: app)
        self.health = sync
        healthConnected = sync.isConnected(.bodyMass)
    }

    /// Pulls new readings from Health, then reloads. Without a connection this is just a reload.
    func refresh() async {
        // Picks up a "Trennen" from Einstellungen.
        healthConnected = health.isConnected(.bodyMass)
        do {
            try await health.importWeights()
        } catch {
            self.error = error
        }
        await load()
    }

    func connectHealth() async {
        guard await health.connect(.bodyMass) else { return }
        healthConnected = true
        await refresh()
    }

    func load() async {
        async let trendResult = result(.trend(weeks: 26))
        async let listResult = result(.bodyweight(limit: 100))
        let (loadedTrend, loadedList) = await (trendResult, listResult)
        await WidgetSync(app: app).refresh()
        switch loadedTrend {
        case .success(let value): trend = value
        case .failure(let failure): error = failure
        }
        switch loadedList {
        case .success(let value): entries = value.entries
        case .failure(let failure): error = failure
        }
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
            await load()
        } catch {
            self.error = error
        }
    }

    func entry(id: String) -> Bodyweight? {
        entries.first { $0.id == id }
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

extension Endpoint where Response == Bodyweight {
    static func updateBodyweight(id: String, _ update: BodyweightUpdate) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "bodyweight", id], body: try MakarraJSON.encode(update))
    }
}
