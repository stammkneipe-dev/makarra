import Foundation

/// Which exercises the active gym can do (#291). A gym with no equipment saved means no preference,
/// so nothing is ranked down; an exercise with no known equipment, and a bodyweight one, needs nothing.
enum GymAvailability {
    static func isAvailable<Row: ExerciseRow>(_ exercise: Row, equipment: [ExerciseEquipment]?) -> Bool {
        guard let equipment else { return true }
        guard let needed = exercise.equipment else { return true }
        return needed == .bodyweight || equipment.contains(needed)
    }

    /// Stable partition: available exercises first, the rest keeps its order and stays visible.
    static func ranked<Row: ExerciseRow>(_ exercises: [Row], equipment: [ExerciseEquipment]?) -> [Row] {
        guard equipment != nil else { return exercises }
        return exercises.filter { isAvailable($0, equipment: equipment) }
            + exercises.filter { !isAvailable($0, equipment: equipment) }
    }
}
