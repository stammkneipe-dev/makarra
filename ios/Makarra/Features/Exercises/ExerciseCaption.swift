import Foundation

/// The detail line under an exercise name: "Brust · Maschine". The muscle comes from `muscles`
/// (ADR-011), else from the coarse group of an older row.
enum ExerciseCaption {
    static func text<Row: ExerciseRow>(_ exercise: Row) -> String {
        let muscle = exercise.primaryMuscle.map { String(localized: $0.label) } ?? MuscleGroupLabel.german(exercise.muscleGroup)
        guard let equipment = exercise.equipment else { return muscle }
        return String(localized: "\(muscle) · \(String(localized: equipment.label))")
    }
}
