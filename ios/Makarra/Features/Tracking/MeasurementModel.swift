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

    init(app: LoginState) {
        self.app = app
    }

    static let trendWeeks = 26
    static let listLimit = 100

    func refresh() async {
        await load()
    }

    /// Switches the trend to another kind and reloads only that.
    func select(_ next: String) async {
        guard next != kind else { return }
        kind = next
        await loadTrend()
    }

    func load() async {
        entries = entries.reloading
        async let listResult = result(.measurements(limit: Self.listLimit))
        async let trendResult = result(.measurementTrend(kind: kind, weeks: Self.trendWeeks))
        let (loadedList, loadedTrend) = await (listResult, trendResult)
        entries = entries.finished(loadedList.map(\.entries))
        trend = try? loadedTrend.get()
        // A failed first load has its own screen; a failed trend next to a list is an alert.
        if case .loaded = entries, case .failure(let failure) = loadedTrend { error = failure }
    }

    private func loadTrend() async {
        switch await result(.measurementTrend(kind: kind, weeks: Self.trendWeeks)) {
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
