package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.model.ExerciseBlocks
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.FlowEntry
import dev.stammkneipe.makarra.model.TemplateExercise
import dev.stammkneipe.makarra.model.flowEntries

/** Whether [move] would change the order of exercise [index]. */
fun TemplateEditorState.canMove(
    index: Int,
    move: ExerciseMove,
): Boolean = ExerciseBlocks.moved(exercises.flowEntries(), index, move) != null

/** Ordering sees a timed exercise like a cardio one: it never joins a superset here. */
internal fun List<TemplateExercise>.flowEntries(): List<FlowEntry> =
    map { exercise -> FlowEntry(exercise.superset, cardio = exercise.cannotSuperset()) }
