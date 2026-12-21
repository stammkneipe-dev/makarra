package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val SET_JSON =
    """{"id":"s1","set_number":1,"reps":8,"weight_kg":60,"duration_s":null,""" +
        """"distance_m":null,"level":null,"warmup":false}"""

/** Issue #288: the additive fields, their tolerant decode, and the draft edit. */
class SetEffortTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun decode(extra: String): SetEntry = json.decodeFromString(SET_JSON.removeSuffix("}") + extra + "}")

    @Test
    fun aSetFromAnOldServerDecodesAsNormalWithoutRating() {
        val set = json.decodeFromString<SetEntry>(SET_JSON)
        assertEquals(SetType.Normal, set.setType)
        assertNull(set.rpe)
        assertNull(set.rir)
    }

    @Test
    fun anUnknownSetTypeReadsAsNormal() {
        assertEquals(SetType.Normal, decode(""","set_type":"cluster"""").setType)
    }

    @Test
    fun aKnownSetTypeAndRatingsDecode() {
        val set = decode(""","set_type":"drop","rpe":8.5,"rir":2""")
        assertEquals(SetType.Drop, set.setType)
        assertEquals(8.5, set.rpe)
        assertEquals(2, set.rir)
    }

    @Test
    fun theReducerEditsTheEffortOfAnOpenSet() {
        val draft = draftOf(lift(null, work()))
        val set = draft.exercises[0].sets[0]
        val command = WorkoutCommand.EditSetEffort(draft.exercises[0].id, set.id, SetType.Failure, 9.5, 1)
        val result = DefaultWorkoutReducer().reduce(draft, command, Instant.parse("2026-12-02T18:00:00Z"))

        assertEquals(
            SetType.Failure,
            result.draft.exercises[0]
                .sets[0]
                .setType,
        )
        assertEquals(
            9.5,
            result.draft.exercises[0]
                .sets[0]
                .rpe,
        )
        assertEquals(
            1,
            result.draft.exercises[0]
                .sets[0]
                .rir,
        )
    }

    @Test
    fun aDoneSetKeepsItsEffort() {
        val draft = draftOf(lift(null, work(done = true)))
        val set = draft.exercises[0].sets[0]
        val command = WorkoutCommand.EditSetEffort(draft.exercises[0].id, set.id, SetType.Drop, 8.0, 2)
        val result = DefaultWorkoutReducer().reduce(draft, command, Instant.parse("2026-12-02T18:00:00Z"))

        assertEquals(
            SetType.Normal,
            result.draft.exercises[0]
                .sets[0]
                .setType,
        )
        assertNull(
            result.draft.exercises[0]
                .sets[0]
                .rpe,
        )
    }

    @Test
    fun theBodyCarriesTheEffortOfDoneSets() {
        val draft = draftOf(lift(null, work(done = true).copy(setType = SetType.RestPause, rpe = 9.0, rir = 0)))
        val body = DefaultWorkoutReducer().newWorkout(draft) ?: error("no body")
        val set = body.exercises[0].sets[0]

        assertEquals(SetType.RestPause, set.setType)
        assertEquals(9.0, set.rpe)
        assertEquals(0, set.rir)
    }

    @Test
    fun rpeStartsAtOneAndRunsInHalfStepsToTen() {
        assertEquals(1.0, SetEffort.steppedRpe(null, 1))
        assertEquals(1.5, SetEffort.steppedRpe(1.0, 1))
        assertEquals(10.0, SetEffort.steppedRpe(9.5, 1))
        assertEquals(10.0, SetEffort.steppedRpe(10.0, 1))
        assertNull(SetEffort.steppedRpe(null, -1))
    }

    @Test
    fun oneStepBelowTheMinimumClearsRpe() {
        assertNull(SetEffort.steppedRpe(1.0, -1))
        assertEquals(1.0, SetEffort.steppedRpe(1.5, -1))
        assertEquals(9.5, SetEffort.steppedRpe(10.0, -1))
    }
}
