package dev.stammkneipe.makarra.ui.planning

import androidx.annotation.StringRes
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.DEFAULT_REST_SECONDS
import dev.stammkneipe.makarra.model.DefaultWarmupRules
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.TemplateSet
import dev.stammkneipe.makarra.model.isCardio
import dev.stammkneipe.makarra.model.isTimed

/**
 * The three suggested templates for someone without any (ADR-006), port of iOS `Starters.swift`. They live
 * only in the app and are saved as a template once planned. Every id is a global catalog id from
 * `data/exercises.de.json`; the plank and side bridge are holds in seconds (ADR-016).
 */
enum class Starter(
    @param:StringRes val title: Int,
    val entries: List<StarterEntry>,
) {
    FullBodyA(
        R.string.starter_full_body_a,
        listOf(
            StarterEntry("barbell-bench-press-medium-grip", R.string.starter_ex_bench, sets = 3, reps = 8),
            StarterEntry("bent-over-barbell-row", R.string.starter_ex_row, sets = 3, reps = 8),
            StarterEntry("wide-grip-lat-pulldown", R.string.starter_ex_pulldown, sets = 3, reps = 10),
            StarterEntry("barbell-squat", R.string.starter_ex_squat, sets = 3, reps = 8),
            StarterEntry("side-lateral-raise", R.string.starter_ex_lateral, sets = 3, reps = 12),
            StarterEntry("standing-military-press", R.string.starter_ex_press, sets = 3, reps = 8),
            StarterEntry("plank", R.string.starter_ex_plank, sets = 3, reps = 1, holdS = 30),
        ),
    ),
    UpperBodyB(
        R.string.starter_upper_body_b,
        listOf(
            StarterEntry("incline-dumbbell-press", R.string.starter_ex_incline, sets = 3, reps = 10),
            StarterEntry("seated-cable-rows", R.string.starter_ex_cable_row, sets = 3, reps = 10),
            StarterEntry("reverse-machine-flyes", R.string.starter_ex_reverse_fly, sets = 3, reps = 12),
            StarterEntry("dumbbell-bicep-curl", R.string.starter_ex_curl, sets = 3, reps = 10),
            StarterEntry("seated-triceps-press", R.string.starter_ex_triceps, sets = 3, reps = 10),
            StarterEntry("side-bridge", R.string.starter_ex_side_bridge, sets = 2, reps = 1, holdS = 30),
        ),
    ),
    Legs(
        R.string.starter_legs,
        listOf(
            StarterEntry("barbell-squat", R.string.starter_ex_squat, sets = 3, reps = 8),
            StarterEntry("romanian-deadlift", R.string.starter_ex_rdl, sets = 3, reps = 8),
            StarterEntry("leg-press", R.string.starter_ex_leg_press, sets = 3, reps = 10),
            StarterEntry("lying-leg-curls", R.string.starter_ex_leg_curl, sets = 3, reps = 10),
            StarterEntry("standing-calf-raises", R.string.starter_ex_calf, sets = 3, reps = 12),
        ),
    ),
}

/** One exercise of a [Starter]: [sets] × [reps], or × [holdS] seconds for a hold. */
data class StarterEntry(
    val exerciseId: String,
    @param:StringRes val name: Int,
    val sets: Int,
    val reps: Int,
    val holdS: Int? = null,
)

/** The starter's exercises as template targets, names as the screen resolved them. No weight, 120 s rest. */
fun Starter.exercises(name: (Int) -> String): List<TemplateExercise> =
    entries.mapIndexed { position, entry ->
        val set =
            TemplateSet(
                id = "",
                setNumber = 1,
                reps = entry.reps,
                weightKg = null,
                restSeconds = DEFAULT_REST_SECONDS,
                durationS = entry.holdS,
                distanceM = null,
                level = null,
                warmup = false,
            )
        TemplateExercise(
            id = "",
            exerciseId = entry.exerciseId,
            exerciseName = name(entry.name),
            exerciseNameDe = null,
            exerciseDisplayName = name(entry.name),
            exerciseMeasure = if (entry.holdS == null) ExerciseMeasure.Reps else ExerciseMeasure.Time,
            position = position,
            notes = null,
            superset = null,
            warmupSets = emptyList(),
            sets = List(entry.sets) { set.copy(setNumber = it + 1) },
        )
    }

/**
 * "Letztes Training wiederholen", iOS `PlanDraft.repeating`: every exercise with work sets, its sets as
 * logged (reps, weight, hold, interval), 120 s rest, warm-ups with the ramp rest, superset numbers kept.
 */
fun StrengthSession.asTemplateExercises(): List<TemplateExercise> =
    exercises.filter { it.sets.isNotEmpty() }.mapIndexed { position, entry ->
        val cardio = entry.isCardio

        fun target(
            set: SetEntry,
            index: Int,
            warmup: Boolean,
        ) = TemplateSet(
            id = "",
            setNumber = index + 1,
            reps = set.reps,
            weightKg = if (cardio) null else set.weightKg.takeIf { it > 0.0 },
            restSeconds =
                if (warmup) {
                    DefaultWarmupRules.restSeconds
                } else if (cardio) {
                    0
                } else {
                    DEFAULT_REST_SECONDS
                },
            durationS = set.durationS.takeIf { entry.isTimed || cardio },
            distanceM = set.distanceM.takeIf { cardio },
            level = set.level.takeIf { cardio },
            warmup = warmup,
        )
        TemplateExercise(
            id = "",
            exerciseId = entry.exerciseId,
            exerciseName = entry.exerciseName,
            exerciseNameDe = entry.exerciseNameDe,
            exerciseDisplayName = entry.exerciseDisplayName,
            exerciseMeasure = entry.exerciseMeasure,
            position = position,
            notes = null,
            superset = entry.superset.takeUnless { cardio },
            warmupSets = if (cardio) emptyList() else entry.warmupSets.mapIndexed { i, set -> target(set, i, true) },
            sets = entry.sets.mapIndexed { i, set -> target(set, i, false) },
        )
    }

/** "Bankdrücken · Rudern" under a source row. */
fun StrengthSession.exerciseLine(): String = exercises.joinToString(" · ") { it.exerciseDisplayName }
