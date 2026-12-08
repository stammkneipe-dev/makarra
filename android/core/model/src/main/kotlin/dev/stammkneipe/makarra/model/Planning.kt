package dev.stammkneipe.makarra.model

data class PlanSet(
    val id: String,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double?,
    val restSeconds: Int,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

data class PlanExercise(
    val id: String,
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val exerciseMeasure: ExerciseMeasure,
    val position: Int,
    val notes: String?,
    val superset: Int?,
    val warmupSets: List<PlanSet>,
    val sets: List<PlanSet>,
)

data class Plan(
    val id: String,
    val clientRequestId: String?,
    val plannedOn: CalendarDate,
    val title: String,
    val notes: String?,
    val status: PlanStatus,
    val sessionId: String?,
    val exercises: List<PlanExercise>,
    val createdAt: String,
    val updatedAt: String,
    val programRunId: String?,
    val programSession: Int?,
)

data class TemplateSet(
    val id: String,
    val setNumber: Int,
    val reps: Int,
    val weightKg: Double?,
    val restSeconds: Int,
    val durationS: Int?,
    val distanceM: Int?,
    val level: Int?,
    val warmup: Boolean,
)

data class TemplateExercise(
    val id: String,
    val exerciseId: String,
    val exerciseName: String,
    val exerciseNameDe: String?,
    val exerciseDisplayName: String,
    val exerciseMeasure: ExerciseMeasure,
    val position: Int,
    val notes: String?,
    val superset: Int?,
    val warmupSets: List<TemplateSet>,
    val sets: List<TemplateSet>,
)

/** ISO weekday: 1 is Monday, 7 is Sunday. */
typealias Weekday = Int

data class Template(
    val id: String,
    val clientRequestId: String?,
    val title: String,
    val notes: String?,
    val weekdays: List<Weekday>,
    val weights: TemplateWeights,
    val paused: Boolean,
    val exercises: List<TemplateExercise>,
    val createdAt: String,
    val updatedAt: String,
)
