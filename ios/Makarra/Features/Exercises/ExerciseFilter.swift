import Foundation

/// Coarse muscle groups of the catalog (`muscle_group`), the same groups the captions fall back to.
enum ExerciseMuscleGroup: String, CaseIterable, Identifiable, Hashable, Sendable {
    case chest, back, shoulders, arms, core, legs, cardio

    var id: Self { self }

    var label: LocalizedStringResource {
        switch self {
        case .chest: LocalizedStringResource("Brust")
        case .back: LocalizedStringResource("Rücken")
        case .shoulders: LocalizedStringResource("Schultern")
        case .arms: LocalizedStringResource("Arme")
        case .core: LocalizedStringResource("Rumpf")
        case .legs: LocalizedStringResource("Beine")
        case .cardio: LocalizedStringResource("Ausdauer")
        }
    }
}

/// One equipment choice. `equipmentFree` means the Worker explicitly said `equipment_free: true`;
/// it is never derived from coarse `bodyweight`, because some bodyweight exercises still need a
/// bar, bench or dip bars, and a missing or unknown coarse value says nothing about gear.
enum ExerciseEquipmentFilter: String, CaseIterable, Identifiable, Hashable, Sendable {
    case equipmentFree = "free"
    case barbell, dumbbell, kettlebell, cable, machine, band, other

    var id: Self { self }

    var equipment: ExerciseEquipment? {
        switch self {
        case .equipmentFree: nil
        case .barbell: .barbell
        case .dumbbell: .dumbbell
        case .kettlebell: .kettlebell
        case .cable: .cable
        case .machine: .machine
        case .band: .band
        case .other: .other
        }
    }

    var label: LocalizedStringResource {
        if let equipment { return equipment.label }
        return LocalizedStringResource("Ohne Geräte")
    }
}

/// Explicit filters of the exercise pickers (#436). OR within a category, AND across categories.
/// The value is local to one sheet: closing it drops the filters, including the Home shortcut.
struct ExerciseCatalogFilter: Equatable, Sendable {
    var equipment: Set<ExerciseEquipmentFilter> = []
    var muscles: Set<ExerciseMuscleGroup> = []

    var isActive: Bool { !equipment.isEmpty || !muscles.isEmpty }

    /// True while the Home shortcut is the only equipment choice; muscle filters may still apply.
    var isHomeShortcutActive: Bool { equipment == [.equipmentFree] }

    mutating func toggleEquipment(_ option: ExerciseEquipmentFilter) {
        if equipment.contains(option) {
            equipment.remove(option)
        } else {
            equipment.insert(option)
        }
    }

    mutating func toggleMuscle(_ muscle: ExerciseMuscleGroup) {
        if muscles.contains(muscle) {
            muscles.remove(muscle)
        } else {
            muscles.insert(muscle)
        }
    }

    /// The Home shortcut is a temporary equipment filter for exercises the Worker marks gear-free.
    /// It needs `equipment_free` from the summaries; an old server or cache cannot provide it.
    mutating func applyHomeShortcut(equipmentFreeAvailable: Bool) {
        guard equipmentFreeAvailable else { return }
        if isHomeShortcutActive {
            equipment.remove(.equipmentFree)
        } else {
            equipment = [.equipmentFree]
        }
    }

    mutating func clear() {
        equipment.removeAll()
        muscles.removeAll()
    }

    /// Checks one row against both categories. Missing equipment, unknown coarse values and a
    /// missing `equipment_free` never satisfy any equipment choice.
    func matches(muscleGroup: String, equipment: ExerciseEquipment?, equipmentFree: Bool?) -> Bool {
        let muscleMatches = muscles.isEmpty || muscles.contains { $0.rawValue == muscleGroup.lowercased() }
        guard muscleMatches else { return false }
        guard !self.equipment.isEmpty else { return true }
        return self.equipment.contains { option in
            switch option {
            case .equipmentFree: equipmentFree == true
            default: option.equipment == equipment
            }
        }
    }

    func matches<Row: ExerciseRow>(_ row: Row) -> Bool {
        matches(muscleGroup: row.muscleGroup, equipment: row.equipment, equipmentFree: row.equipmentFree)
    }

    func filter<Row: ExerciseRow>(_ rows: [Row]) -> [Row] {
        guard isActive else { return rows }
        return rows.filter(matches)
    }
}
