import Foundation

/// `Gym` from openapi.json (#291, ADR-038): a gym or home location, its coarse equipment for old
/// apps, and the detailed equipment, weights and exercise rules.
struct Gym: Decodable, Sendable, Equatable, Identifiable {
    let id: String
    let name: String
    /// Coarse list. Still decoded so a response from before ADR-038, and an old write, keep working.
    let equipment: [ExerciseEquipment]
    /// Fine ids. Missing on an old response, which reads as none: no filter until the user saves.
    let equipmentDetail: [EquipmentId]
    let weights: [GymWeights]
    let exerciseAllow: [String]
    let exerciseDeny: [String]
    let active: Bool
    let createdAt: Date

    private enum CodingKeys: String, CodingKey {
        case id
        case name
        case equipment
        case equipmentDetail = "equipment_detail"
        case weights
        case exerciseAllow = "exercise_allow"
        case exerciseDeny = "exercise_deny"
        case active
        case createdAt = "created_at"
    }

    init(
        id: String,
        name: String,
        equipment: [ExerciseEquipment],
        equipmentDetail: [EquipmentId] = [],
        weights: [GymWeights] = [],
        exerciseAllow: [String] = [],
        exerciseDeny: [String] = [],
        active: Bool,
        createdAt: Date
    ) {
        self.id = id
        self.name = name
        self.equipment = equipment
        self.equipmentDetail = equipmentDetail
        self.weights = weights
        self.exerciseAllow = exerciseAllow
        self.exerciseDeny = exerciseDeny
        self.active = active
        self.createdAt = createdAt
    }

    /// The same gym with a new active flag, for a confirmed switch before the list reload finishes.
    func withActive(_ active: Bool) -> Gym {
        Gym(
            id: id, name: name, equipment: equipment, equipmentDetail: equipmentDetail,
            weights: weights, exerciseAllow: exerciseAllow, exerciseDeny: exerciseDeny,
            active: active, createdAt: createdAt
        )
    }

    /// Unknown coarse values and unknown detail ids are skipped. A missing ADR-038 field is empty,
    /// so a Worker from before this screen still decodes.
    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        name = try container.decode(String.self, forKey: .name)
        equipment = try container.decodeIfPresent([String].self, forKey: .equipment)?.compactMap(ExerciseEquipment.init(rawValue:)) ?? []
        equipmentDetail = try container.decodeIfPresent([String].self, forKey: .equipmentDetail)?.compactMap(EquipmentId.init(rawValue:)) ?? []
        weights = try container.decodeIfPresent(KnownElements<GymWeights>.self, forKey: .weights)?.elements ?? []
        exerciseAllow = try container.decodeIfPresent([String].self, forKey: .exerciseAllow) ?? []
        exerciseDeny = try container.decodeIfPresent([String].self, forKey: .exerciseDeny) ?? []
        active = try container.decode(Bool.self, forKey: .active)
        createdAt = try container.decode(Date.self, forKey: .createdAt)
    }
}

/// `GET /api/gyms`.
struct GymList: Decodable, Sendable, Equatable {
    let gyms: [Gym]
}
