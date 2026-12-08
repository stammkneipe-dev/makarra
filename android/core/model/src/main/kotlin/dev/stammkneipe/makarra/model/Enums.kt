package dev.stammkneipe.makarra.model

/** `strength` and `cardio` belong in a strength session. `bike` is a session of its own. */
enum class ExerciseKind {
    Strength,
    Bike,
    Cardio,
}

/** How a strength exercise counts a set. A missing value from an old server means [Reps]. */
enum class ExerciseMeasure {
    Reps,
    Time,
}

/** Derived by [SetRules.setKindOf]. Not a JSON field. */
enum class SetKind {
    Strength,
    Time,
    Cardio,
}

enum class WorkoutType {
    Strength,
    Bike,
    Swim,
}

enum class PlanStatus {
    Planned,
    Done,
    Skipped,
}

enum class TemplateWeights {
    Progressive,
    Fixed,
}

enum class ProgramExperience {
    Beginner,
    Intermediate,
}

enum class ProgramEquipment {
    Gym,
    Dumbbells,
}

enum class ProgramRunStatus {
    Active,
    Completed,
    Ended,
}

enum class Tier {
    None,
    Plus,
    Premium,
    Vip,
}

enum class ApiTokenKind {
    Talos,
    Legacy,
}

enum class ErrorCode {
    Unauthorized,
    Forbidden,
    Validation,
    NotFound,
    Conflict,
    Internal,
}

enum class MuscleRole {
    Primary,
    Secondary,
}

/** ADR-011. Unknown values from the server are dropped, not stored. */
enum class Muscle {
    Chest,
    Back,
    Shoulders,
    Biceps,
    Triceps,
    Forearms,
    Quads,
    Hamstrings,
    Glutes,
    Calves,
    Abs,
}

/** Own exercises only. Unknown values from the server become null. */
enum class ExerciseEquipment {
    Barbell,
    Dumbbell,
    Kettlebell,
    Cable,
    Machine,
    Bodyweight,
    Band,
    Other,
}

/** Who runs the live sensor session. The phone still writes Health Connect after a successful POST. */
enum class HealthRecorder {
    Off,
    Phone,
    Watch,
}
