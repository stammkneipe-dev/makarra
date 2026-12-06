package dev.stammkneipe.makarra.model

sealed interface ProgressionRule {
    data object None : ProgressionRule

    data class Linear(
        val incrementKg: Double,
        val deloadAfter: Int,
        val deloadPercent: Double,
    ) : ProgressionRule

    data class Double(
        val repMin: Int,
        val repMax: Int,
        val incrementKg: Double,
        val deloadAfter: Int,
        val deloadPercent: Double,
    ) : ProgressionRule
}

data class ProgramWarmupSet(
    val reps: Int,
    val weightKg: Double?,
    val restSeconds: Int,
)

data class ProgramExercise(
    val id: String,
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val position: Int,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val main: Boolean,
    val progression: ProgressionRule,
    val warmupSets: List<ProgramWarmupSet>,
    val notes: String?,
    val superset: Int?,
)

data class ProgramWorkout(
    val id: String,
    val position: Int,
    val title: String,
    val displayTitle: String,
    val exercises: List<ProgramExercise>,
)

data class Program(
    val id: String,
    val builtin: Boolean,
    val clientRequestId: String?,
    val title: String,
    val description: String?,
    val experience: ProgramExperience,
    val equipment: ProgramEquipment,
    val sessionsPerWeek: Int,
    val weeks: Int,
    val deloadWeek: Int?,
    val deloadLoadPercent: Double,
    val displayTitle: String,
    val displayDescription: String?,
    val nextProgramId: String?,
    val workouts: List<ProgramWorkout>,
    val createdAt: String,
    val updatedAt: String,
)

data class ProgramRunExercise(
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val sets: Int,
    val reps: Int,
    val restSeconds: Int,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val main: Boolean,
    val progression: ProgressionRule,
    val warmupSets: List<ProgramWarmupSet>,
    val startWeightKg: Double?,
    val weightKg: Double?,
    val lastLiftedKg: Double?,
    val failStreak: Int,
)

data class NextProgramWorkout(
    val number: Int,
    val week: Int,
    val workoutTitle: String,
    val deload: Boolean,
    val planId: String?,
    val plannedOn: CalendarDate?,
)

data class ProgramLiftResult(
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val startWeightKg: Double?,
    val lastLiftedKg: Double?,
    val gainedKg: Double?,
)

data class ProgramSummary(
    val sessionsDone: Int,
    val volumeKg: Double,
    val lifts: List<ProgramLiftResult>,
)

data class RunWorkout(
    val title: String,
    val exerciseIds: List<String>,
    val supersets: List<Int?>,
)

data class ProgramRun(
    val id: String,
    val clientRequestId: String?,
    val programId: String?,
    val title: String,
    val status: ProgramRunStatus,
    val weekdays: List<Weekday>,
    val progressive: Boolean,
    val sessionsPerWeek: Int,
    val weeks: Int,
    val deloadWeek: Int?,
    val sessionsDone: Int,
    val sessionsTotal: Int,
    val startedOn: CalendarDate,
    val finishedOn: CalendarDate?,
    val next: NextProgramWorkout?,
    val workouts: List<RunWorkout>,
    val exercises: List<ProgramRunExercise>,
    val summary: ProgramSummary?,
    val createdAt: String,
    val updatedAt: String,
)
