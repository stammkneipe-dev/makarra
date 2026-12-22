package dev.stammkneipe.makarra.maestro

import dev.stammkneipe.makarra.model.NewPlan
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.TemplateWrite

/** Maps a create/edit body's template-shaped exercises onto stored plan rows for the fake API. */
internal fun List<TemplateExercise>.mapToPlanExercises(prefix: String): List<PlanExercise> =
    mapIndexed { index, exercise ->
        PlanExercise(
            id = "$prefix-ex-${index + 1}",
            exerciseId = exercise.exerciseId,
            exerciseName = exercise.exerciseName,
            exerciseNameDe = exercise.exerciseNameDe,
            exerciseDisplayName = exercise.exerciseDisplayName,
            exerciseMeasure = exercise.exerciseMeasure,
            position = index,
            notes = exercise.notes,
            superset = exercise.superset,
            warmupSets = exercise.warmupSets.mapIndexed { i, set -> set.toPlanSet("$prefix-w-${index + 1}-${i + 1}") },
            sets = exercise.sets.mapIndexed { i, set -> set.toPlanSet("$prefix-s-${index + 1}-${i + 1}") },
        )
    }

private fun TemplateSet.toPlanSet(id: String): PlanSet =
    PlanSet(
        id = id,
        setNumber = setNumber,
        reps = reps,
        weightKg = weightKg,
        restSeconds = restSeconds,
        durationS = durationS,
        distanceM = distanceM,
        level = level,
        warmup = warmup,
    )

internal fun newPlanFrom(
    body: NewPlan,
    id: String,
): Plan =
    Plan(
        id = id,
        clientRequestId = body.clientRequestId,
        plannedOn = body.plannedOn,
        title = body.title,
        notes = body.notes,
        status = PlanStatus.Planned,
        sessionId = null,
        exercises = body.exercises.mapToPlanExercises(id),
        createdAt = "2026-12-08T18:00:00Z",
        updatedAt = "2026-12-08T18:00:00Z",
    )

internal fun newTemplateFrom(
    body: TemplateWrite,
    id: String,
): Template =
    Template(
        id = id,
        clientRequestId = body.clientRequestId,
        title = body.title,
        notes = body.notes,
        weekdays = body.weekdays,
        weights = body.weights,
        paused = body.paused,
        exercises = body.exercises.mapIndexed { index, exercise -> exercise.withIds(id, index) },
        createdAt = "2026-12-08T18:00:00Z",
        updatedAt = "2026-12-08T18:00:00Z",
    )

private fun TemplateExercise.withIds(
    templateId: String,
    index: Int,
): TemplateExercise =
    copy(
        id = "$templateId-ex-${index + 1}",
        position = index,
        warmupSets = warmupSets.mapIndexed { i, set -> set.copy(id = "$templateId-w-${index + 1}-${i + 1}") },
        sets = sets.mapIndexed { i, set -> set.copy(id = "$templateId-s-${index + 1}-${i + 1}") },
    )
