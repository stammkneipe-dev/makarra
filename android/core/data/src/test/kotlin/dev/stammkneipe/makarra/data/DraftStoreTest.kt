package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CardioInterval
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.SetBaseline
import dev.stammkneipe.makarra.model.Stopwatch
import dev.stammkneipe.makarra.model.WorkoutDraft
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class DraftStoreTest {
    private val db = inMemoryDatabase()
    private val store = RoomDraftStore(db)

    @After
    fun close() = db.close()

    @Test
    fun emptyStoreLoadsNull() =
        runTest {
            assertNull(store.load())
        }

    @Test
    fun draftWithDoneSetAndRunningRestRoundTrips() =
        runTest {
            val rest = RestState.Running(endsAt = Instant.parse("2026-12-08T18:01:30Z"), totalSeconds = 90)
            val draft = draft(rest)

            store.save(draft)

            assertEquals(draft, store.load())
        }

    @Test
    fun saveNullDeletesTheDraft() =
        runTest {
            store.save(draft(rest = RestState.Idle))

            store.save(null)

            assertNull(store.load())
        }

    @Test
    fun secondSaveReplacesTheFirst() =
        runTest {
            store.save(draft(rest = RestState.Idle))
            val later = draft(rest = RestState.Idle).copy(title = "Push B")

            store.save(later)

            assertEquals(later, store.load())
        }

    @Test
    fun stopwatchAndCardioSetRoundTrip() =
        runTest {
            val setId = LocalId("set-2")
            val exerciseId = LocalId("ex-1")
            val base = draft(rest = RestState.Idle)
            val cardio = DraftSet(setId, 0, null, 60, false, CardioInterval(600, 8, 2000), false, null)
            val draft =
                base.copy(
                    exercises = listOf(base.exercises.single().copy(sets = base.exercises.single().sets + cardio)),
                    stopwatch = Stopwatch(exerciseId, setId, Instant.parse("2026-12-08T18:05:00Z"), 600, false),
                    recorder = HealthRecorder.Watch,
                )

            store.save(draft)

            assertEquals(draft, store.load())
        }

    @Test
    fun undecodableDraftThrowsAndKeepsTheRow() =
        runTest {
            db.drafts().put(DraftRow(DRAFT_ROW_ID, """{"from":"a future version"}"""))

            assertFailsWith<IllegalStateException> { store.load() }
            assertNotNull(db.drafts().get())
        }

    private fun draft(rest: RestState): WorkoutDraft =
        WorkoutDraft(
            clientRequestId = "app-0d6c6f1e-2f4b-4b8e-9d0e-3c1d2f5a6b7c",
            planId = "plan-1",
            title = "Push A",
            performedOn = CalendarDate("2026-12-08"),
            exercises =
                listOf(
                    DraftExercise(
                        id = LocalId("ex-1"),
                        exerciseId = "bench-press",
                        name = "Bankdrücken",
                        kind = ExerciseKind.Strength,
                        measure = ExerciseMeasure.Reps,
                        notes = null,
                        sets =
                            listOf(
                                DraftSet(
                                    id = LocalId("set-1"),
                                    reps = 8,
                                    weightKg = 62.5,
                                    restSeconds = 90,
                                    done = true,
                                    cardio = null,
                                    warmup = false,
                                    holdSeconds = null,
                                    baseline = SetBaseline(reps = 8, weightKg = 60.0),
                                ),
                            ),
                        superset = null,
                    ),
                ),
            rest = rest,
            startedAt = Instant.parse("2026-12-08T18:00:00Z"),
            recorder = HealthRecorder.Phone,
            stopwatch = null,
        )
}
