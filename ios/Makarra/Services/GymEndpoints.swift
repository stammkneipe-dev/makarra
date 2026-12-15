import Foundation

/// `POST /api/gyms`.
struct GymCreateBody: Encodable, Sendable, Equatable {
    let name: String
    let equipment: [ExerciseEquipment]
}

/// `PATCH /api/gyms/:id`; a nil field is left out, so the server keeps it.
struct GymPatchBody: Encodable, Sendable, Equatable {
    let name: String?
    let equipment: [ExerciseEquipment]?
}

extension Endpoint where Response == GymList {
    static func gyms() -> Self {
        Endpoint(.get, ["api", "gyms"])
    }
}

extension Endpoint where Response == Gym {
    static func createGym(_ body: GymCreateBody) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "gyms"], body: try MakarraJSON.encode(body))
    }

    static func updateGym(id: String, _ body: GymPatchBody) throws(UnencodableBody) -> Self {
        Endpoint(.patch, ["api", "gyms", id], body: try MakarraJSON.encode(body))
    }

    static func setActiveGym(id: String) -> Self {
        Endpoint(.put, ["api", "gyms", id, "active"])
    }
}

extension Endpoint where Response == Deleted {
    static func deleteGym(id: String) -> Self {
        Endpoint(.delete, ["api", "gyms", id])
    }
}
