import Foundation
import Observation

/// The machine settings of one sign-in, by exercise id (#94). Each list loads once; a save replaces it,
/// so the workout header and the exercise detail show the same list.
@MainActor
@Observable
final class MachineSettingsStore {
    /// Pending and failed loads are not the same as a confirmed empty list (#40): the editor may
    /// only save over a list the server actually returned, or a slow load could erase seat and pad.
    enum LoadState: Equatable {
        case idle
        case loading
        case loaded([MachineSetting])
        case failed(APIError)
    }

    private(set) var states: [String: LoadState] = [:]
    /// Bumped per exercise so a late GET cannot overwrite a newer save, or a response from a
    /// previous sign-in cannot land in the next account's store.
    @ObservationIgnored private var generations: [String: Int] = [:]

    /// The confirmed list, empty while loading or after a failure. Views that save must check
    /// `state(for:)` first.
    func settings(for exerciseID: String) -> [MachineSetting] {
        if case .loaded(let settings) = states[exerciseID] { return settings }
        return []
    }

    func state(for exerciseID: String) -> LoadState {
        states[exerciseID] ?? .idle
    }

    /// True only after a successful server response, including a confirmed empty list.
    func isLoaded(_ exerciseID: String) -> Bool {
        if case .loaded = states[exerciseID] { return true }
        return false
    }

    /// Loads unless a list is here or already loading. A failed load stays failed until retried,
    /// so the editor never mistakes it for an empty list. A Worker from before #94 answers 404
    /// here: that route does not exist, so there are no stored settings to lose.
    func load(exerciseID: String, using app: LoginState, retry: Bool = false) async {
        switch state(for: exerciseID) {
        case .loaded, .loading: return
        case .failed where !retry: return
        case .idle, .failed: break
        }
        let generation = bump(exerciseID)
        states[exerciseID] = .loading
        do {
            let settings = try await app.send(.exerciseSettings(id: exerciseID)).settings
            guard generations[exerciseID] == generation else { return }
            states[exerciseID] = .loaded(settings)
        } catch {
            guard generations[exerciseID] == generation else { return }
            if case .notFound = error {
                states[exerciseID] = .loaded([])
            } else {
                states[exerciseID] = .failed(error)
            }
        }
    }

    /// Sends the whole list and replaces the stored one. A concurrent older load is dropped by
    /// the generation bump, and an older save cannot overwrite this one's response.
    func save(_ settings: [MachineSetting], exerciseID: String, using app: LoginState) async throws(APIError) {
        let generation = bump(exerciseID)
        let saved = try await app.send(try encoded { () throws(UnencodableBody) in
            try .saveExerciseSettings(id: exerciseID, settings)
        })
        guard generations[exerciseID] == generation else { return }
        states[exerciseID] = .loaded(saved.settings)
    }

    /// After sign-out no setting of the old account stays in memory.
    func reset() {
        states = [:]
        for key in Array(generations.keys) { generations[key] = (generations[key] ?? 0) + 1 }
    }

    private func bump(_ exerciseID: String) -> Int {
        let next = (generations[exerciseID] ?? 0) + 1
        generations[exerciseID] = next
        return next
    }
}
