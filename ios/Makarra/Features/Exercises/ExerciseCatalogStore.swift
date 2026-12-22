import Foundation
import Observation

/// The exercise catalog of one sign-in, shared by every picker and the own-exercise list (ADR-013). It
/// loads once, archived own exercises included, and every change replaces the row in memory, so a new,
/// renamed, or archived exercise is right in all pickers at once. The rows are summaries (#201): the
/// how-to steps stay on `GET /api/exercises/{id}`, which the detail sheet loads when it opens.
@MainActor
@Observable
final class ExerciseCatalogStore {
    /// What a create produced. A 409 names an exercise that already has the name.
    enum CreateOutcome: Equatable {
        case created(ExerciseSummary)
        case catalog(ExerciseSummary)
        case own(ExerciseSummary)
        case failed(APIError)
    }

    private(set) var phase: Loadable<[ExerciseSummary]> = .loading
    @ObservationIgnored private var inFlight = false

    /// Loads unless the catalog is already here; a failed load is retried.
    func load(using app: LoginState) async {
        guard phase.value == nil else { return }
        await reload(using: app)
    }

    func reload(using app: LoginState) async {
        guard !inFlight else { return }
        inFlight = true
        defer { inFlight = false }
        phase = phase.reloading
        do {
            let list = try await app.send(.exerciseSummaries(includeArchived: true))
            phase = phase.finished(.success(list.exercises))
        } catch {
            phase = phase.finished(.failure(error))
        }
    }

    /// After sign-out no exercise of the old account stays in memory.
    func reset() {
        phase = .loading
    }

    private var all: [ExerciseSummary] { phase.value ?? [] }

    /// What the pickers offer: strength and cardio, archived ones left out.
    var attachable: [ExerciseSummary] {
        ExerciseCatalog.attachable(all.filter { !$0.isArchived })
    }

    var own: [ExerciseSummary] { sortedOwn.filter { !$0.isArchived } }

    var archived: [ExerciseSummary] { sortedOwn.filter(\.isArchived) }

    private var sortedOwn: [ExerciseSummary] {
        all.filter(\.isOwn).sorted { $0.displayName.localizedStandardCompare($1.displayName) == .orderedAscending }
    }

    func exercise(id: String) -> ExerciseSummary? {
        all.first { $0.id == id }
    }

    /// True when the loaded summaries carry the Worker's optional `equipment_free` field. A cache or
    /// Worker from before #436 omits it, so "Ohne Geräte" stays unavailable instead of guessing from
    /// coarse `bodyweight`.
    var supportsEquipmentFree: Bool {
        all.contains { $0.equipmentFree != nil }
    }

    /// Loaded at least once; the filter bar can then explain that `equipment_free` is missing.
    var isLoaded: Bool { phase.value != nil }

    func create(_ draft: OwnExerciseDraft, using app: LoginState) async -> CreateOutcome {
        do {
            let created = try await app.send(try encoded { () throws(UnencodableBody) in try .createExercise(draft) })
            let summary = ExerciseSummary(created)
            replace(summary)
            return .created(summary)
        } catch {
            return outcome(of: error)
        }
    }

    func update(id: String, _ change: ExerciseChange, using app: LoginState) async throws(APIError) -> ExerciseSummary {
        let updated = try await app.send(try encoded { () throws(UnencodableBody) in try .updateExercise(id: id, change) })
        let summary = ExerciseSummary(updated)
        replace(summary)
        return summary
    }

    func delete(id: String, using app: LoginState) async throws(APIError) {
        _ = try await app.send(.deleteExercise(id: id))
        phase = phase.map { list in list.filter { $0.id != id } }
    }

    private func replace(_ exercise: ExerciseSummary) {
        phase = phase.map { list in
            var next = list.filter { $0.id != exercise.id }
            next.append(exercise)
            return next
        }
    }

    /// The 409 carries the id of the exercise with that name; the store says whose it is.
    private func outcome(of error: APIError) -> CreateOutcome {
        guard case .conflict(_, let id?) = error, let existing = exercise(id: id) else { return .failed(error) }
        return existing.isOwn ? .own(existing) : .catalog(existing)
    }
}
