import Foundation
import Observation

/// The machine settings of one sign-in, by exercise id (#94). Each list loads once; a save replaces it,
/// so the workout header and the exercise detail show the same list.
@MainActor
@Observable
final class MachineSettingsStore {
    private(set) var lists: [String: [MachineSetting]] = [:]
    @ObservationIgnored private var inFlight: Set<String> = []

    func settings(for exerciseID: String) -> [MachineSetting] {
        lists[exerciseID] ?? []
    }

    /// Loads unless the list is here. A failed load leaves it empty: the header then shows no line,
    /// and the menu still offers "Einstellungen merken". A Worker from before #94 answers 404 here.
    func load(exerciseID: String, using app: LoginState) async {
        guard lists[exerciseID] == nil, !inFlight.contains(exerciseID) else { return }
        inFlight.insert(exerciseID)
        defer { inFlight.remove(exerciseID) }
        do {
            lists[exerciseID] = try await app.send(.exerciseSettings(id: exerciseID)).settings
        } catch {
            return
        }
    }

    func save(_ settings: [MachineSetting], exerciseID: String, using app: LoginState) async throws(APIError) {
        let saved = try await app.send(try encoded { () throws(UnencodableBody) in
            try .saveExerciseSettings(id: exerciseID, settings)
        })
        lists[exerciseID] = saved.settings
    }

    /// After sign-out no setting of the old account stays in memory.
    func reset() {
        lists = [:]
    }
}
