import Foundation
import Observation

/// The gym profiles of one sign-in (#291), shared by Einstellungen and the exercise pickers. It loads
/// once; every write reloads, so the active equipment is right everywhere at once.
@MainActor
@Observable
final class GymStore {
    private(set) var phase: Loadable<[Gym]> = .loading

    var gyms: [Gym] { phase.value ?? [] }

    var active: Gym? { gyms.first(where: \.active) }

    /// nil when no gym is active or it saved no equipment: then the pickers rank nothing down.
    var activeEquipment: [ExerciseEquipment]? {
        guard let active, !active.equipment.isEmpty else { return nil }
        return active.equipment
    }

    /// Loads unless the list is already here; a failed load is retried.
    func load(using app: LoginState) async {
        guard phase.value == nil else { return }
        await reload(using: app)
    }

    func reload(using app: LoginState) async {
        do {
            phase = .loaded(try await app.send(.gyms()).gyms)
        } catch {
            phase = phase.finished(.failure(error))
        }
    }

    func create(name: String, equipment: [ExerciseEquipment], using app: LoginState) async -> APIError? {
        let body = GymCreateBody(name: trimmed(name), equipment: equipment)
        return await write(using: app) { () throws(UnencodableBody) in try .createGym(body) }
    }

    func update(id: String, name: String, equipment: [ExerciseEquipment], using app: LoginState) async -> APIError? {
        let body = GymPatchBody(name: trimmed(name), equipment: equipment)
        return await write(using: app) { () throws(UnencodableBody) in try .updateGym(id: id, body) }
    }

    func activate(id: String, using app: LoginState) async -> APIError? {
        await write(using: app) { .setActiveGym(id: id) }
    }

    func delete(id: String, using app: LoginState) async -> APIError? {
        await write(using: app) { .deleteGym(id: id) }
    }

    /// After sign-out no gym of the old account stays in memory.
    func reset() {
        phase = .loading
    }

    private func trimmed(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func write<Response>(using app: LoginState, _ make: () throws(UnencodableBody) -> Endpoint<Response>) async -> APIError? {
        let endpoint: Endpoint<Response>
        do {
            endpoint = try make()
        } catch {
            return .invalidRequest(error.detail)
        }
        do {
            _ = try await app.send(endpoint)
            await reload(using: app)
            return nil
        } catch {
            return error
        }
    }
}
