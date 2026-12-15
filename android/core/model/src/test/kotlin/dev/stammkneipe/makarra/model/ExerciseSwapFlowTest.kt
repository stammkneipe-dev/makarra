package dev.stammkneipe.makarra.model

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Issue #276 re-review: a swap inside a superset must leave one contiguous group of the original
 * size, with the same open-set order and the same rest after each round.
 */
class ExerciseSwapFlowTest {
    private val flow = DefaultWatchFlow
    private val reducer = DefaultWorkoutReducer(newId = { LocalId("swap") })
    private val target = catalogExercise()

    /** A superset of [size] members, three work sets each, the first round done. */
    private fun roundOne(size: Int): WorkoutDraft =
        draftOf(
            *List(size) { member ->
                lift(1, work(done = true, rest = 100 + member), work(rest = 110 + member), work(rest = 120 + member))
            }.toTypedArray(),
        )

    /** The open sets in the order the flow asks for them, each with what checking it off starts. */
    private fun steps(start: WorkoutDraft): List<Pair<LocalId, AfterSet>> {
        var draft = start
        val seen = mutableListOf<Pair<LocalId, AfterSet>>()
        while (true) {
            val path = flow.nextOpenSet(draft.exercises) ?: break
            val set = draft.exercises[path.exercise].sets[path.set]
            draft =
                draft.copy(
                    exercises =
                        draft.exercises.mapIndexed { i, exercise ->
                            if (i != path.exercise) {
                                exercise
                            } else {
                                exercise.copy(
                                    sets =
                                        exercise.sets.mapIndexed { j, candidate ->
                                            if (j == path.set) candidate.copy(done = true) else candidate
                                        },
                                )
                            }
                        },
                )
            seen.add(set.id to flow.after(path, draft.exercises))
        }
        return seen
    }

    @Test
    fun swappingAMemberKeepsOneGroupWithTheSameSteps() {
        for (size in 3..4) {
            for (member in listOf(0, 1, size - 1)) {
                val before = roundOne(size)
                val after = reducer.swapExercise(before, before.exercises[member].id, target)
                val groups = flow.blocks(after.exercises).filter { it.size > 1 }
                val why = "size $size member $member"

                assertEquals(1, groups.size, why)
                assertEquals(size, groups.first().size, why)
                assertEquals(size, after.exercises.count { it.superset == 1 }, why)
                assertEquals(steps(before), steps(after), why)
            }
        }
    }

    /** Issue #298: swapping a member back restores its slot, so rounds and rest are the original ones. */
    @Test
    fun swappingBackRestoresThePositionInTheGroup() {
        for (size in 3..4) {
            for (member in listOf(0, 1, size - 1)) {
                val before = roundOne(size)
                val swapped = reducer.swapExercise(before, before.exercises[member].id, target)
                val moved = swapped.exercises.first { it.replacesExerciseId == before.exercises[member].exerciseId }
                val back = reducer.swapExercise(swapped, moved.id, catalogExercise(id = "ex"))
                val why = "size $size member $member"

                assertEquals(before.exercises.map { it.id }, back.exercises.map { it.id }, why)
                assertEquals(size, back.exercises.count { it.superset == 1 }, why)
                assertEquals(steps(before), steps(back), why)
            }
        }
    }
}
