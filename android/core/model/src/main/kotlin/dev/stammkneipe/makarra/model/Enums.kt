package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `strength` and `cardio` belong in a strength session. `bike` is a session of its own. */
@Serializable
enum class ExerciseKind {
    @SerialName("strength")
    Strength,

    @SerialName("bike")
    Bike,

    @SerialName("cardio")
    Cardio,
}

/**
 * How a strength exercise counts a set. A missing value from an old server means [Reps].
 * Read through [ExerciseMeasureSerializer], so an unknown value also means [Reps].
 */
@Serializable(with = ExerciseMeasureSerializer::class)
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

@Serializable
enum class WorkoutType {
    @SerialName("strength")
    Strength,

    @SerialName("bike")
    Bike,

    @SerialName("swim")
    Swim,
}

@Serializable
enum class PlanStatus {
    @SerialName("planned")
    Planned,

    @SerialName("done")
    Done,

    @SerialName("skipped")
    Skipped,
}

@Serializable
enum class TemplateWeights {
    @SerialName("progressive")
    Progressive,

    @SerialName("fixed")
    Fixed,
}

@Serializable
enum class ProgramExperience {
    @SerialName("beginner")
    Beginner,

    @SerialName("intermediate")
    Intermediate,
}

@Serializable
enum class ProgramEquipment {
    @SerialName("gym")
    Gym,

    @SerialName("dumbbells")
    Dumbbells,

    /** Bodyweight only (ADR-037). An app without this value skips such a program in a list. */
    @SerialName("home")
    Home,
}

@Serializable
enum class ProgramRunStatus {
    @SerialName("active")
    Active,

    @SerialName("completed")
    Completed,

    @SerialName("ended")
    Ended,
}

@Serializable
enum class Tier {
    @SerialName("none")
    None,

    @SerialName("plus")
    Plus,

    @SerialName("premium")
    Premium,

    @SerialName("vip")
    Vip,
}

@Serializable
enum class ApiTokenKind {
    @SerialName("talos")
    Talos,

    @SerialName("legacy")
    Legacy,
}

@Serializable
enum class ErrorCode {
    @SerialName("unauthorized")
    Unauthorized,

    @SerialName("forbidden")
    Forbidden,

    @SerialName("validation")
    Validation,

    @SerialName("not_found")
    NotFound,

    @SerialName("conflict")
    Conflict,

    @SerialName("internal")
    Internal,

    /** 426: this build is below the platform's minimum; update, keep the session (ADR-027). */
    @SerialName("client_outdated")
    ClientOutdated,
}

@Serializable
enum class MuscleRole {
    @SerialName("primary")
    Primary,

    @SerialName("secondary")
    Secondary,
}

/** ADR-011. Unknown values from the server are dropped, not stored. */
@Serializable
enum class Muscle {
    @SerialName("chest")
    Chest,

    @SerialName("back")
    Back,

    @SerialName("shoulders")
    Shoulders,

    @SerialName("biceps")
    Biceps,

    @SerialName("triceps")
    Triceps,

    @SerialName("forearms")
    Forearms,

    @SerialName("quads")
    Quads,

    @SerialName("hamstrings")
    Hamstrings,

    @SerialName("glutes")
    Glutes,

    @SerialName("calves")
    Calves,

    @SerialName("abs")
    Abs,
    ;

    /** The wire id, also the query value of `GET /api/session-proposal`. */
    val wire: String
        get() =
            when (this) {
                Chest -> "chest"
                Back -> "back"
                Shoulders -> "shoulders"
                Biceps -> "biceps"
                Triceps -> "triceps"
                Forearms -> "forearms"
                Quads -> "quads"
                Hamstrings -> "hamstrings"
                Glutes -> "glutes"
                Calves -> "calves"
                Abs -> "abs"
            }
}

/** Own exercises only. Unknown values from the server become null through [UnknownEquipmentAsNull]. */
@Serializable
enum class ExerciseEquipment {
    @SerialName("barbell")
    Barbell,

    @SerialName("dumbbell")
    Dumbbell,

    @SerialName("kettlebell")
    Kettlebell,

    @SerialName("cable")
    Cable,

    @SerialName("machine")
    Machine,

    @SerialName("bodyweight")
    Bodyweight,

    @SerialName("band")
    Band,

    @SerialName("other")
    Other,
}

/** Who runs the live sensor session. The phone still writes Health Connect after a successful POST. */
@Serializable
enum class HealthRecorder {
    @SerialName("off")
    Off,

    @SerialName("phone")
    Phone,

    @SerialName("watch")
    Watch,
}
