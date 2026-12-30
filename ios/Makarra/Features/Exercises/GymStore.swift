import Foundation
import Observation

/// The gym profiles of one sign-in (#291), shared by Einstellungen, the exercise pickers and the
/// swap sheet (#363). Every write reloads, so the active equipment is right everywhere at once.
@MainActor
@Observable
final class GymStore {
    /// The outcome of choosing a gym or no preference (#363). The switch request and the follow-up
    /// list refresh are separate: a failed request keeps the previous selection, while a failed
    /// refresh keeps the confirmed selection and tells the caller that the list may be stale.
    enum PreferenceResult: Equatable {
        case success
        case failed(APIError)
        case reloadFailed(APIError)
    }

    private(set) var phase: Loadable<[Gym]> = .loading
    /// True while a preference request and its reload run; the pickers disable the switcher.
    private(set) var switching = false
    /// IDs the server says the active gym shows. Used only for ranking and hints, never as the
    /// picker's source list: switching gyms must not hide rows (#363).
    private(set) var activeExerciseIDs: Set<String>?
    /// True when the active-gym membership request failed; pickers fall back to the coarse rank.
    private(set) var rankingFailed = false
    @ObservationIgnored private var accountGeneration = 0
    @ObservationIgnored private var reloadGeneration = 0
    @ObservationIgnored private var rankingGeneration = 0

    var gyms: [Gym] { phase.value ?? [] }

    var active: Gym? { gyms.first(where: \.active) }

    /// nil when no gym is active or it saved no equipment: then the offline fallback ranks nothing down.
    var activeEquipment: [ExerciseEquipment]? {
        guard let active, !active.equipment.isEmpty else { return nil }
        return active.equipment
    }

    /// True when a gym is active. Callers then pass `gym=active` for membership and ranking.
    var filtersExercises: Bool { active != nil }

    /// Changes whenever the active gym or its rules change. Views key their membership/suggestion
    /// refresh task on this, so switching gyms while a sheet is open refreshes ranking and hints.
    var preferenceKey: String {
        guard let active else { return "none" }
        let equipment = active.equipment.map(\.rawValue).joined(separator: ",")
        let detail = active.equipmentDetail.map(\.rawValue).joined(separator: ",")
        let allow = active.exerciseAllow.joined(separator: ",")
        let deny = active.exerciseDeny.joined(separator: ",")
        return "\(active.id)|\(equipment)|\(detail)|\(allow)|\(deny)"
    }

    /// Loads unless the list is already here; a failed load is retried.
    func load(using app: LoginState) async {
        guard phase.value == nil else { return }
        _ = await reload(using: app)
    }

    /// Reloads the list. A failed refresh keeps the last confirmed content; a stale response from
    /// an older reload never overwrites a newer one. Returns the error for callers that report it.
    @discardableResult
    func reload(using app: LoginState) async -> APIError? {
        reloadGeneration += 1
        let generation = reloadGeneration
        do {
            let list = try await app.send(.gyms()).gyms
            guard generation == reloadGeneration else { return nil }
            phase = .loaded(list)
            invalidateRanking()
            return nil
        } catch {
            guard generation == reloadGeneration else { return nil }
            if Task.isCancelled || error == .transport(.cancelled) { return nil }
            phase = phase.finished(.failure(error))
            return error
        }
    }

    /// Loads the active gym's visible exercise ids for ranking and hints. The source list of a
    /// picker stays the unfiltered catalog; this set only decides order and the hint. A failure
    /// leaves the callers on the coarse fallback and never hides an exercise.
    func refreshActiveExercises(using app: LoginState) async {
        rankingGeneration += 1
        let generation = rankingGeneration
        guard let active else {
            activeExerciseIDs = nil
            rankingFailed = false
            return
        }
        activeExerciseIDs = nil
        rankingFailed = false
        do {
            let list = try await app.send(.exerciseSummaries(includeArchived: false, gymActive: true)).exercises
            guard generation == rankingGeneration, active.id == self.active?.id else { return }
            activeExerciseIDs = Set(list.map(\.id))
            rankingFailed = false
        } catch {
            guard generation == rankingGeneration else { return }
            if Task.isCancelled || error == .transport(.cancelled) { return }
            activeExerciseIDs = nil
            rankingFailed = true
        }
    }

    /// Whether the active gym shows this exercise. Server membership (detailed needs, allow, deny)
    /// wins when present; the coarse fallback only marks known equipment not saved at the gym and
    /// leaves bodyweight and missing values unmarked.
    func isAvailable<Row: ExerciseRow>(_ exercise: Row) -> Bool {
        guard active != nil else { return true }
        if let activeExerciseIDs { return activeExerciseIDs.contains(exercise.id) }
        return GymAvailability.isAvailable(exercise, equipment: activeEquipment)
    }

    /// Stable partition: exercises the active gym can do first, the rest keeps its order and stays
    /// visible. No gym means no change.
    func ranked<Row: ExerciseRow>(_ exercises: [Row]) -> [Row] {
        guard active != nil else { return exercises }
        return exercises.filter(isAvailable) + exercises.filter { !isAvailable($0) }
    }

    func create(_ draft: GymDraft, using app: LoginState) async -> APIError? {
        await write(using: app, make: { () throws(UnencodableBody) in try .createGym(draft.create) }, confirmed: upsert)
    }

    func update(id: String, _ draft: GymDraft, using app: LoginState) async -> APIError? {
        await write(using: app, make: { () throws(UnencodableBody) in try .updateGym(id: id, draft.patch) }, confirmed: upsert)
    }

    /// PUT /api/gyms/:id/active. On failure the previous selection stays; on a confirmed switch
    /// the local list reflects the selection even when the follow-up reload fails.
    func activate(id: String, using app: LoginState) async -> PreferenceResult {
        guard active?.id != id else { return .success }
        switching = true
        defer { switching = false }
        do {
            let updated = try await app.send(.setActiveGym(id: id))
            invalidateReload()
            applyConfirmed(activeID: updated.id)
            invalidateRanking()
        } catch {
            return .failed(error)
        }
        if let error = await reload(using: app) { return .reloadFailed(error) }
        return .success
    }

    /// DELETE /api/gyms/active: choose no preference without deleting a gym (#363, parity contract).
    func clearActive(using app: LoginState) async -> PreferenceResult {
        guard active != nil else { return .success }
        switching = true
        defer { switching = false }
        do {
            _ = try await app.send(.clearActiveGym())
            invalidateReload()
            applyConfirmed(activeID: nil)
            invalidateRanking()
        } catch {
            return .failed(error)
        }
        if let error = await reload(using: app) { return .reloadFailed(error) }
        return .success
    }

    func delete(id: String, using app: LoginState) async -> APIError? {
        await write(using: app, make: { .deleteGym(id: id) }) { _ in
            phase = phase.map { $0.filter { $0.id != id } }
        }
    }

    /// After sign-out no gym of the old account stays in memory.
    func reset() {
        phase = .loading
        accountGeneration += 1
        reloadGeneration += 1
        invalidateRanking()
    }

    /// Invalidates any GET /api/gyms that started before a confirmed write.
    private func invalidateReload() {
        reloadGeneration += 1
    }

    private func invalidateRanking() {
        rankingGeneration += 1
        activeExerciseIDs = nil
        rankingFailed = false
    }

    /// Applies the server-confirmed selection locally so a failed follow-up reload cannot show
    /// the previous gym as active.
    private func applyConfirmed(activeID: String?) {
        phase = phase.map { list in
            let updated = list.map { $0.withActive($0.id == activeID) }
            let activeRows = updated.filter(\.active)
            let rest = updated.filter { !$0.active }
            return activeRows + rest
        }
    }

    private func write<Response>(
        using app: LoginState,
        make: () throws(UnencodableBody) -> Endpoint<Response>,
        confirmed: (Response) -> Void
    ) async -> APIError? {
        let endpoint: Endpoint<Response>
        do {
            endpoint = try make()
        } catch {
            return .invalidRequest(error.detail)
        }
        let account = accountGeneration
        do {
            let response = try await app.send(endpoint)
            guard account == accountGeneration else { return nil }
            invalidateReload()
            confirmed(response)
            invalidateRanking()
            await reload(using: app)
            return nil
        } catch {
            return error
        }
    }

    /// Keep confirmed changes visible even if the following refresh fails.
    private func upsert(_ gym: Gym) {
        phase = phase.map { gyms in
            var result = gyms
            if let index = result.firstIndex(where: { $0.id == gym.id }) {
                result[index] = gym
            } else {
                result.append(gym)
            }
            return result
        }
    }
}

/// The alert a picker or settings screen shows for a failed gym switch or a failed reload after a
/// confirmed switch. It is nil for an ordinary success.
struct GymPreferenceNotice: Identifiable {
    let id = UUID()
    let title: String
    let message: String

    init?(_ result: GymStore.PreferenceResult) {
        switch result {
        case .success:
            return nil
        case .failed(let error):
            title = String(localized: "Fehler")
            message = error.userMessage
        case .reloadFailed:
            title = String(localized: "Fehler")
            message = String(localized: "Auswahl gespeichert, aber die Studios konnten nicht aktualisiert werden.")
        }
    }
}