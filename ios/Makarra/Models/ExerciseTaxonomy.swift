import Foundation

/// `Exercise.equipment` (ADR-013). Read through `Exercise.equipment`, so a value a newer server adds
/// reads as no equipment instead of failing the catalog.
enum ExerciseEquipment: String, Codable, Sendable, CaseIterable {
    case barbell, dumbbell, kettlebell, cable, machine, bodyweight, band, other

    var label: LocalizedStringResource {
        switch self {
        case .barbell: LocalizedStringResource("equipment.barbell", defaultValue: "Langhantel")
        case .dumbbell: LocalizedStringResource("equipment.dumbbell", defaultValue: "Kurzhantel")
        case .kettlebell: LocalizedStringResource("equipment.kettlebell", defaultValue: "Kettlebell")
        case .cable: LocalizedStringResource("equipment.cable", defaultValue: "Kabelzug")
        case .machine: LocalizedStringResource("equipment.machine", defaultValue: "Maschine")
        case .bodyweight: LocalizedStringResource("equipment.bodyweight", defaultValue: "Körpergewicht")
        case .band: LocalizedStringResource("equipment.band", defaultValue: "Band")
        case .other: LocalizedStringResource("equipment.other", defaultValue: "Sonstiges")
        }
    }
}

/// One entry of `Exercise.muscles` (ADR-011).
struct ExerciseMuscle: Codable, Sendable, Equatable {
    enum Role: String, Codable, Sendable {
        case primary, secondary
    }

    let muscle: Muscle
    let role: Role
}

/// An unknown muscle id is skipped, not fatal.
extension ExerciseMuscle: TaggedElement {
    typealias Tag = Muscle
    static var tagKey: String { "muscle" }
}

/// `Exercise.muscles` through `KnownElements`; a missing key is empty (ADR-009).
struct ExerciseMuscles: Codable, Sendable, Equatable, AbsentDefault {
    var elements: [ExerciseMuscle]

    static var absent: ExerciseMuscles { ExerciseMuscles(elements: []) }

    init(elements: [ExerciseMuscle]) {
        self.elements = elements
    }

    init(from decoder: any Decoder) throws {
        elements = try KnownElements<ExerciseMuscle>(from: decoder).elements
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(elements)
    }
}
