import Foundation

/// The body of `PUT /api/exercises/:id/settings`: the whole list, which replaces the stored one.
struct MachineSettingsBody: Encodable, Sendable, Equatable {
    let settings: [MachineSetting]
}

extension Endpoint where Response == MachineSettings {
    static func exerciseSettings(id: String) -> Self {
        Endpoint(.get, ["api", "exercises", id, "settings"])
    }

    static func saveExerciseSettings(id: String, _ settings: [MachineSetting]) throws(UnencodableBody) -> Self {
        Endpoint(.put, ["api", "exercises", id, "settings"], body: try MakarraJSON.encode(MachineSettingsBody(settings: settings)))
    }
}
