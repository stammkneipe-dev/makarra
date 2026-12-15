import Foundation

/// `Gym` from openapi.json (#291): a gym or home location and the equipment it has.
struct Gym: Decodable, Sendable, Equatable, Identifiable {
    let id: String
    let name: String
    let equipment: [ExerciseEquipment]
    let active: Bool
    let createdAt: Date

    private enum CodingKeys: String, CodingKey {
        case id
        case name
        case equipment
        case active
        case createdAt = "created_at"
    }

    init(id: String, name: String, equipment: [ExerciseEquipment], active: Bool, createdAt: Date) {
        self.id = id
        self.name = name
        self.equipment = equipment
        self.active = active
        self.createdAt = createdAt
    }

    /// Equipment decodes through the known enum values: one a newer server adds is skipped, not fatal.
    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        name = try container.decode(String.self, forKey: .name)
        equipment = try container.decode([String].self, forKey: .equipment)
            .compactMap(ExerciseEquipment.init(rawValue:))
        active = try container.decode(Bool.self, forKey: .active)
        createdAt = try container.decode(Date.self, forKey: .createdAt)
    }
}

/// `GET /api/gyms`.
struct GymList: Decodable, Sendable, Equatable {
    let gyms: [Gym]
}
