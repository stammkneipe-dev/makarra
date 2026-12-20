import Foundation
import Observation

/// What the server supports of the plan-editing contract, one answer per API server and process.
enum PlanEditAvailability: Equatable, Sendable {
    case unknown
    case unsupported
    case supported(PlanEditing)
}

/// The plan-editing calls of the Plan tab: capability probe, one-off move, exercise edit, and the
/// series preview/apply. It keeps the last conflict apart from other errors, so a sheet can offer
/// "Neu laden" instead of a generic message.
@MainActor
@Observable
final class PlanEditsModel {
    /// A 409 of the contract, by its machine reason.
    enum Conflict: Equatable, Sendable {
        case started
        case stale
        case stalePreview
        case seriesConflict
        case targetOccupied
        case order
        case notPlanned
        case other(String)

        init(reason: String?) {
            switch reason {
            case "started": self = .started
            case "stale": self = .stale
            case "stale_preview": self = .stalePreview
            case "series_conflict": self = .seriesConflict
            case "target_occupied": self = .targetOccupied
            case "order": self = .order
            case "not_planned": self = .notPlanned
            default: self = .other(reason ?? "")
            }
        }

        /// The contract's wording; every one ends in a reload or a clear next step.
        var message: String {
            switch self {
            case .started: String(localized: "Diese Einheit wurde auf einem anderen Gerät gestartet.")
            case .stale, .stalePreview: String(localized: "Der Plan wurde inzwischen geändert. Neu laden?")
            case .seriesConflict, .targetOccupied: String(localized: "Der Termin ist schon belegt. Neu laden?")
            case .order: String(localized: "Diese Einheit würde die nächste Einheit überholen.")
            case .notPlanned: String(localized: "Diese Einheit ist nicht mehr offen.")
            case .other(let reason): reason
            }
        }

        /// The conflict a reload resolves; `order` and `notPlanned` need a different choice.
        var needsReload: Bool {
            switch self {
            case .started, .stale, .stalePreview, .seriesConflict, .targetOccupied: true
            case .order, .notPlanned, .other: false
            }
        }
    }

    private(set) var availability: PlanEditAvailability
    private(set) var busy = false
    var error: APIError?
    private(set) var conflict: Conflict?

    @ObservationIgnored let app: LoginState
    /// Per API server, for the process lifetime (plan-editing contract, "Feature detection").
    @ObservationIgnored private static var cache: [APIServer: PlanEditAvailability] = [:]

    init(app: LoginState) {
        self.app = app
        self.availability = Self.cache[app.server] ?? .unknown
    }

    var editing: PlanEditing? {
        if case .supported(let editing) = availability { return editing }
        return nil
    }

    var canMove: Bool { editing?.move == true }
    var canEditExercises: Bool { editing?.editExercises == true }
    var canChangeSeries: Bool { editing?.seriesPreview == true && editing?.seriesApply == true }
    var canChangeWeekOnly: Bool { canChangeSeries && editing?.weekScope == true }

    func load() async {
        guard case .unknown = availability else { return }
        do {
            let envelope = try await app.send(.planEditing)
            availability = envelope.planEditing.map(PlanEditAvailability.supported) ?? .unsupported
        } catch {
            // An older Worker answers 404: keep today's UI and hide the new actions.
            if case .notFound = error {
                availability = .unsupported
            } else {
                self.error = error
                availability = .unsupported
            }
        }
        Self.cache[app.server] = availability
    }

    // MARK: - One unit

    func move(_ plan: Plan, to day: CalendarDate) async -> Plan? {
        guard editing?.move == true else { return nil }
        return await perform {
            try await app.send(try endpoint { () throws(UnencodableBody) -> Endpoint<Plan> in
                try .updatePlanEdits(id: plan.id, PlanEditBody(plannedOn: day, expectedUpdatedAt: plan.updatedAt))
            })
        }
    }

    func saveExercises(plan: Plan, draft: PlanDraft) async -> Plan? {
        guard editing?.editExercises == true else { return nil }
        let exercises = draft.items.map(\.body)
        return await perform {
            try await app.send(try endpoint { () throws(UnencodableBody) -> Endpoint<Plan> in
                try .updatePlanEdits(
                    id: plan.id,
                    PlanEditBody(plannedOn: nil, expectedUpdatedAt: plan.updatedAt, exercises: exercises))
            })
        }
    }

    // MARK: - Series

    func preview(
        source: PlanSeriesSource,
        change: PlanSeriesChange,
        weekStart: CalendarDate? = nil,
        skipPlanIDs: [String] = []
    ) async -> PlanSeriesPreview? {
        guard editing?.seriesPreview == true else { return nil }
        guard weekStart == nil || editing?.weekScope == true else { return nil }
        let skips: [String]? = skipPlanIDs.isEmpty ? nil : skipPlanIDs
        return await read {
            try await app.send(try endpoint { () throws(UnencodableBody) -> Endpoint<PlanSeriesPreviewEnvelope> in
                try .previewPlanSeries(PlanSeriesPreviewBody(source: source, change: change, weekStart: weekStart, skipPlanIDs: skips))
            }).preview
        }
    }

    func apply(
        source: PlanSeriesSource,
        change: PlanSeriesChange,
        revision: String,
        weekStart: CalendarDate? = nil,
        skipPlanIDs: [String] = []
    ) async -> PlanSeriesApplied? {
        guard editing?.seriesApply == true else { return nil }
        guard weekStart == nil || editing?.weekScope == true else { return nil }
        let skips: [String]? = skipPlanIDs.isEmpty ? nil : skipPlanIDs
        return await perform {
            try await app.send(try endpoint { () throws(UnencodableBody) -> Endpoint<PlanSeriesAppliedEnvelope> in
                try .applyPlanSeries(PlanSeriesApplyBody(source: source, change: change, revision: revision, weekStart: weekStart, skipPlanIDs: skips))
            }).applied
        }
    }

    // MARK: - Plumbing

    func clearError() {
        error = nil
        conflict = nil
    }

    /// Builds a request whose body may fail to encode, as the API error the caller already handles.
    private func endpoint<Response: Decodable & Sendable>(
        _ make: () throws(UnencodableBody) -> Endpoint<Response>
    ) throws(APIError) -> Endpoint<Response> {
        do {
            return try make()
        } catch {
            throw APIError.invalidRequest(error.detail)
        }
    }

    private func perform<Response>(_ call: () async throws -> Response) async -> Response? {
        guard !busy else { return nil }
        busy = true
        conflict = nil
        error = nil
        defer { busy = false }
        do {
            return try await call()
        } catch let error as APIError {
            handle(error)
            return nil
        } catch {
            self.error = .invalidRequest(error.localizedDescription)
            return nil
        }
    }

    /// A read is never dropped because a write is running: rapid scope changes each get an answer,
    /// and the newest request wins in the view.
    private func read<Response>(_ call: () async throws -> Response) async -> Response? {
        do {
            return try await call()
        } catch let error as APIError {
            handle(error)
            return nil
        } catch {
            self.error = .invalidRequest(error.localizedDescription)
            return nil
        }
    }

    private func handle(_ error: APIError) {
        if case .planConflict(let message, _, let reason) = error {
            conflict = Conflict(reason: reason)
            self.error = .planConflict(message: message, id: nil, reason: reason)
        } else {
            self.error = error
        }
    }
}
