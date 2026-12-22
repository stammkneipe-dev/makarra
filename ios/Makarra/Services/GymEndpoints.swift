import Foundation

/// `POST /api/gyms`. Nil fields are left out. A save from this app sends `equipment_detail`, not the
/// coarse list, so the Worker derives `equipment` and benches survive.
struct GymCreateBody: Encodable, Sendable, Equatable {
    var name: String
    var equipment: [ExerciseEquipment]? = nil
    var equipmentDetail: [EquipmentId]? = nil
    var weights: [GymWeights]? = nil
    var exerciseAllow: [String]? = nil
    var exerciseDeny: [String]? = nil

    enum CodingKeys: String, CodingKey {
        case name
        case equipment
        case equipmentDetail = "equipment_detail"
        case weights
        case exerciseAllow = "exercise_allow"
        case exerciseDeny = "exercise_deny"
    }
}

/// `PATCH /api/gyms/:id`; a nil field is left out, so the server keeps it.
struct GymPatchBody: Encodable, Sendable, Equatable {
    var name: String? = nil
    var equipment: [ExerciseEquipment]? = nil
    var equipmentDetail: [EquipmentId]? = nil
    var weights: [GymWeights]? = nil
    var exerciseAllow: [String]? = nil
    var exerciseDeny: [String]? = nil

    enum CodingKeys: String, CodingKey {
        case name
        case equipment
        case equipmentDetail = "equipment_detail"
        case weights
        case exerciseAllow = "exercise_allow"
        case exerciseDeny = "exercise_deny"
    }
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

extension Endpoint where Response == EmptyResponse {
    /// DELETE /api/gyms/active: clears the active choice (204), keeping every gym profile (#363).
    static func clearActiveGym() -> Self {
        Endpoint(.delete, ["api", "gyms", "active"])
    }
}
