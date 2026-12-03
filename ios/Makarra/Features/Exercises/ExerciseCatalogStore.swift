import Foundation
import Observation

/// The exercise catalog of one sign-in, shared by every picker and the own-exercise list (ADR-013). It
/// loads once, archived own exercises included, and every change replaces the row in memory, so a new,
/// renamed, or archived exercise is right in all pickers at once.
@MainActor
@Observable
final class ExerciseCatalogStore {
    /// What a create produced. A 409 names an exercise that already has the name.
    enum CreateOutcome: Equatable {
        case created(Exercise)
        case catalog(Exercise)
        case own(Exercise)
        case failed(APIError)
    }

    private(set) var phase: Loadable<[Exercise]> = .loading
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
            let list = try await app.send(.exercises(includeArchived: true))
            phase = phase.finished(.success(list.exercises))
        } catch {
            phase = phase.finished(.failure(error))
        }
    }

    /// After sign-out no exercise of the old account stays in memory.
    func reset() {
        phase = .loading
    }

    private var all: [Exercise] { phase.value ?? [] }

    /// What the pickers offer: strength and cardio, archived ones left out.
    var attachable: [Exercise] {
        ExerciseCatalog.attachable(ExerciseList(exercises: all.filter { !$0.isArchived }))
    }

    var own: [Exercise] { sortedOwn.filter { !$0.isArchived } }

    var archived: [Exercise] { sortedOwn.filter(\.isArchived) }

    private var sortedOwn: [Exercise] {
        all.filter(\.isOwn).sorted { $0.displayName.localizedStandardCompare($1.displayName) == .orderedAscending }
    }

    func exercise(id: String) -> Exercise? {
        all.first { $0.id == id }
    }

    func create(_ draft: OwnExerciseDraft, using app: LoginState) async -> CreateOutcome {
        do {
            let created = try await app.send(try encoded { () throws(UnencodableBody) in try .createExercise(draft) })
            replace(created)
            return .created(created)
        } catch {
            return outcome(of: error)
        }
    }

    func update(id: String, _ change: ExerciseChange, using app: LoginState) async throws(APIError) -> Exercise {
        let updated = try await app.send(try encoded { () throws(UnencodableBody) in try .updateExercise(id: id, change) })
        replace(updated)
        return updated
    }

    func delete(id: String, using app: LoginState) async throws(APIError) {
        _ = try await app.send(.deleteExercise(id: id))
        phase = phase.map { list in list.filter { $0.id != id } }
    }

    private func replace(_ exercise: Exercise) {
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
