package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.Session
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** PLAN.md section 6 and #148 step 2: what the server adds later must not fail the document. */
class UnknownEnumTest {
    @Test
    fun anExerciseOfAnUnknownKindIsDropped() {
        val json = """{"exercises":[${Fixtures.exercise("bench")},${Fixtures.exercise("hover", kind = "future")}]}"""
        val list = MakarraJson.decodeFromString(ExerciseList.serializer(), json).exercises
        assertEquals(listOf("bench"), list.map { it.id })
    }

    @Test
    fun oneBadRowDoesNotFailTheList() {
        val broken = """{"id":"broken","kind":"strength"}"""
        val json = """{"exercises":[$broken,${Fixtures.exercise("bench")}]}"""
        val list = MakarraJson.decodeFromString(ExerciseList.serializer(), json).exercises
        assertEquals(listOf("bench"), list.map { it.id })
    }

    @Test
    fun unknownEquipmentBecomesNull() {
        val exercise = MakarraJson.decodeFromString(Exercise.serializer(), Fixtures.exercise("own", equipment = "trx"))
        assertNull(exercise.equipment)
    }

    @Test
    fun knownEquipmentStays() {
        val exercise = MakarraJson.decodeFromString(Exercise.serializer(), Fixtures.exercise("own", equipment = "band"))
        assertEquals(ExerciseEquipment.Band, exercise.equipment)
    }

    @Test
    fun missingMeasureMeansReps() {
        val exercise = MakarraJson.decodeFromString(Exercise.serializer(), Fixtures.exercise("old", measure = null))
        assertEquals(ExerciseMeasure.Reps, exercise.measure)
    }

    /** OpenAPI exercise_measure: "New values may appear; treat unknown as reps." */
    @Test
    fun unknownMeasureMeansReps() {
        val json = Fixtures.exercise("new", measure = "distance")
        val exercise = MakarraJson.decodeFromString(Exercise.serializer(), json)
        assertEquals(ExerciseMeasure.Reps, exercise.measure)
    }

    /** ADR-011: unknown muscles are dropped, the exercise stays. */
    @Test
    fun anUnknownMuscleIsDropped() {
        val exercise = MakarraJson.decodeFromString(Exercise.serializer(), Fixtures.exercise("bench"))
        assertEquals(listOf(Muscle.Chest), exercise.muscles.map { it.muscle })
    }

    @Test
    fun aSessionOfAnUnknownTypeIsDropped() {
        val rowing = Fixtures.bikeSession.replace(""""type":"bike"""", """"type":"row"""")
        val json = """{"sessions":[${Fixtures.strengthSession},$rowing,${Fixtures.swimSession}]}"""
        val sessions = MakarraJson.decodeFromString(SessionList.serializer(), json).sessions
        assertEquals(listOf("s1", "w1"), sessions.map(Session::id))
    }
}
