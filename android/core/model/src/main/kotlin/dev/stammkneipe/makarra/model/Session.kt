package dev.stammkneipe.makarra.model

data class SetEntry(
    val id: String,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

data class SessionExercise(
    val id: String,
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val exerciseMeasure: ExerciseMeasure,
    val position: Int,
    val notes: String?,
    val superset: Int?,
    val warmupSets: List<SetEntry>,
    val sets: List<SetEntry>,
)

data class StrengthSession(
    val id: String,
    val clientRequestId: String?,
    val performedOn: CalendarDate,
    val notes: String?,
    val exercises: List<SessionExercise>,
    val createdAt: String,
    val updatedAt: String,
)

data class BikeSession(
    val id: String,
    val clientRequestId: String?,
    val performedOn: CalendarDate,
    val notes: String?,
    val durationMin: Int,
    val distanceKm: Double?,
    val kcal: Int?,
    val createdAt: String,
    val updatedAt: String,
)

data class SwimSession(
    val id: String,
    val clientRequestId: String?,
    val performedOn: CalendarDate,
    val notes: String?,
    val durationMin: Int,
    val distanceM: Int?,
    val poolLengthM: Int?,
    val kcal: Int?,
    val createdAt: String,
    val updatedAt: String,
)

sealed interface Session {
    val id: String
    val clientRequestId: String?
    val performedOn: CalendarDate
    val type: WorkoutType

    data class Strength(
        val session: StrengthSession,
    ) : Session {
        override val id: String
            get() = session.id
        override val clientRequestId: String?
            get() = session.clientRequestId
        override val performedOn: CalendarDate
            get() = session.performedOn
        override val type: WorkoutType
            get() = WorkoutType.Strength
    }

    data class Bike(
        val session: BikeSession,
    ) : Session {
        override val id: String
            get() = session.id
        override val clientRequestId: String?
            get() = session.clientRequestId
        override val performedOn: CalendarDate
            get() = session.performedOn
        override val type: WorkoutType
            get() = WorkoutType.Bike
    }

    data class Swim(
        val session: SwimSession,
    ) : Session {
        override val id: String
            get() = session.id
        override val clientRequestId: String?
            get() = session.clientRequestId
        override val performedOn: CalendarDate
            get() = session.performedOn
        override val type: WorkoutType
            get() = WorkoutType.Swim
    }
}

data class NewSet(
    val reps: Int,
    val weightKg: Double,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

data class NewSessionExercise(
    val exerciseId: String,
    val notes: String?,
    val superset: Int?,
    val warmupSets: List<NewSet>,
    val sets: List<NewSet>,
)

/** Body of `POST /api/sessions` for a strength workout. Bike and swim use [NewBikeSession] and [NewSwimSession]. */
data class NewStrengthSession(
    val clientRequestId: String,
    val performedOn: CalendarDate,
    val notes: String?,
    val exercises: List<NewSessionExercise>,
)

data class NewBikeSession(
    val clientRequestId: String,
    val performedOn: CalendarDate,
    val notes: String?,
    val durationMin: Int,
    val distanceKm: Double?,
    val kcal: Int?,
)

data class NewSwimSession(
    val clientRequestId: String,
    val performedOn: CalendarDate,
    val notes: String?,
    val durationMin: Int,
    val distanceM: Int?,
    val poolLengthM: Int?,
    val kcal: Int?,
)
