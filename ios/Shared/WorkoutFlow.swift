import Foundation

/// One set as the training flow sees it, free of app types so the watch can share the rules.
struct FlowSet: Equatable, Sendable {
    let done: Bool
    let warmup: Bool
    let cardio: Bool
    let restSeconds: Int
}

struct FlowExercise: Equatable, Sendable {
    let superset: Int?
    let strength: Bool
    let sets: [FlowSet]
}

struct SetPath: Equatable, Sendable {
    let exercise: Int
    let set: Int
}

/// The order of a live workout: which set comes next.
enum WorkoutFlow {
    /// The first open set, exercise by exercise; warm-ups sit in front of the work sets.
    static func nextOpenSet(_ exercises: [FlowExercise]) -> SetPath? {
        for (exerciseIndex, exercise) in exercises.enumerated() {
            if let setIndex = exercise.sets.firstIndex(where: { !$0.done }) {
                return SetPath(exercise: exerciseIndex, set: setIndex)
            }
        }
        return nil
    }
}
