import Foundation
import Observation

/// The Maße tracker: one kind's trend, the measurement list, create, edit, delete.
@MainActor
@Observable
final class MeasurementModel {
    /// `loading` until the first list arrives; refreshes keep the old list on screen.
    private(set) var entries: Loadable<[Measurement]> = .loading
    private(set) var trend: MeasurementTrend?
    private(set) var error: APIError?
    /// The kind whose trend is shown; a known kind by default.
    private(set) var kind = MeasurementKind.waist.rawValue

    @ObservationIgnored private let app: LoginState
    /// Bumped by every trend load, so a late reply for an old kind cannot replace the chart (#28).
    @ObservationIgnored private var trendGeneration = 0

    init(app: LoginState) {
        self.app = app
    }

    static let trendWeeks = 26
    static let listLimit = 100

    func refresh() async {
        await load()
    }

    /// Switches the trend to another kind and reloads only that. The old chart is cleared at
    /// once, so a failed or slow reply can never show another body part's trend under the new label.
    func select(_ next: String) async {
        guard next != kind else { return }
        kind = next
        trend = nil
        error = nil
        trendGeneration += 1
        let generation = trendGeneration
        await loadTrend(kind: next, generation: generation)
    }

    func load() async {
        entries = entries.reloading
        let requestedKind = kind
        trendGeneration += 1
        let generation = trendGeneration
        async let listResult = result(.measurements(limit: Self.listLimit))
        async let trendResult = result(.measurementTrend(kind: requestedKind, weeks: Self.trendWeeks))
        let (loadedList, loadedTrend) = await (listResult, trendResult)
        entries = entries.finished(loadedList.map(\.entries))
        guard generation == trendGeneration, requestedKind == kind else { return }
        if case .success(let value) = loadedTrend { trend = value }
        // A failed first load has its own screen; a failed trend next to a list is an alert.
        if case .loaded = entries, case .failure(let failure) = loadedTrend { error = failure }
    }

    private func loadTrend(kind requested: String, generation: Int) async {
        let loaded = await result(.measurementTrend(kind: requested, weeks: Self.trendWeeks))
        guard generation == trendGeneration, requested == kind else { return }
        switch loaded {
        case .success(let value): trend = value
        case .failure(let failure): error = failure
        }
    }

    func create(on date: CalendarDate, kind: String, valueCm: Double, notes: String?) async -> SaveOutcome {
        let endpoint: Endpoint<Measurement>
        do {
            endpoint = try .createMeasurement(NewMeasurement(measuredOn: date, kind: kind, valueCm: valueCm, notes: notes))
        } catch {
            return .failed(.invalidRequest(error.detail))
        }
        return await save(endpoint)
    }

    func update(_ entry: Measurement, valueCm: Double, notes: String?) async -> SaveOutcome {
        let endpoint: Endpoint<Measurement>
        do {
            endpoint = try .updateMeasurement(id: entry.id, MeasurementUpdate(valueCm: valueCm, notes: notes))
        } catch {
            return .failed(.invalidRequest(error.detail))
        }
        return await save(endpoint)
    }

    func delete(_ entry: Measurement) async {
        do {
            _ = try await app.send(.deleteMeasurement(id: entry.id))
            entries = entries.map { rows in rows.filter { $0.id != entry.id } }
            await load()
        } catch {
            self.error = error
        }
    }

    func entry(id: String) -> Measurement? {
        entries.value?.first { $0.id == id }
    }

    /// The listed entry, or the row fetched by its id when the conflict's day is older than the
    /// loaded page (#45), so it can still be edited.
    func resolveEntry(id: String) async -> Measurement? {
        if let existing = entry(id: id) { return existing }
        return try? await app.send(.measurement(id: id))
    }

    func clearError() {
        error = nil
    }

    private func save(_ endpoint: Endpoint<Measurement>) async -> SaveOutcome {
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

extension Endpoint where Response == Measurement {
    /// `GET /api/measurements/:id`, used when a conflict points at a row outside the loaded page (#45).
    static func measurement(id: String) -> Self {
        Endpoint(.get, ["api", "measurements", id])
    }
}

/// The cm field's text: a comma or a dot, kept inside the server's 1...500 range.
enum MeasurementInput {
    static func parse(_ text: String) -> Double? {
        let trimmed = text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: ".")
        guard let value = Double(trimmed), MeasurementKind.range.contains(value) else { return nil }
        return value
    }

    static func text(for value: Double, locale: Locale = .current) -> String {
        value.formatted(.number.precision(.fractionLength(0...1)).grouping(.never).locale(locale))
    }
}
