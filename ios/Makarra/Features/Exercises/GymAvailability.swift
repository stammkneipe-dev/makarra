import Foundation

/// Coarse fallback for the active gym's rank (#291, #363) when the server membership is missing or
/// failed. A gym with no equipment saved means no preference, so nothing is ranked down. Only a
/// known coarse equipment missing at the gym marks a row down; bodyweight and missing/unknown
/// values stay unmarked because their real needs are only known to the Worker (never infer
/// "Ohne Geräte" from them).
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
