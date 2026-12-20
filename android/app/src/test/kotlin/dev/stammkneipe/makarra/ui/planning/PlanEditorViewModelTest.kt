package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.data.CreatePlanPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.exercise
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Training planen" (iOS `PlanSheet`): today, a date, a routine, and the offline outbox. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanEditorViewModelTest {
    private val api = PlanningFakeApi()
    private val outbox = MemoryOutbox()
    private val clock = { Instant.parse("2026-12-08T18:00:00Z") }
    private val deps = PlanningDeps(api, PlanningFakeMirror(api), planningQueue(outbox), clock, { "de" }) {}

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun editing(model: PlanEditorViewModel): PlanSheetStep.Editing = assertIs(model.state.value.step)

    @Test
    fun aDayFromTheWeekStripPrefillsThePlanDate() =
        runTest {
            val model = PlanEditorViewModel(deps, "Training", plannedOn = CalendarDate("2026-12-12"))

            model.chooseEmpty()

            val draft = editing(model).draft
            assertEquals(PlanTiming.Date, draft.timing)
            assertEquals(CalendarDate("2026-12-12"), draft.date)
        }

    @Test
    fun emptyPlanForTodaySendsOnePostAndAsksToStart() =
        runTest {
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseEmpty()
            model.add(exercise("bench").copy(displayName = "Bankdrücken"))
            model.save()

            val body = api.createdPlans.single()
            assertEquals(CalendarDate("2026-12-08"), body.plannedOn)
            assertEquals("Training", body.title)
            assertTrue(body.clientRequestId.startsWith("app-"))
            assertEquals(
                listOf(8, 8, 8),
                body.exercises
                    .single()
                    .sets
                    .map { it.reps },
            )
            assertIs<PlanSheetStep.SavedToday>(model.state.value.step)
        }

    @Test
    fun aChosenDayIsSavedForThatDayWithoutTheStartPrompt() =
        runTest {
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseEmpty()
            model.add(exercise("bench"))
            model.edit { it.copy(timing = PlanTiming.Date, date = CalendarDate("2026-12-11")) }
            model.save()

            assertEquals(CalendarDate("2026-12-11"), api.createdPlans.single().plannedOn)
            assertEquals(PlanSheetStep.Saved, model.state.value.step)
        }

    @Test
    fun withoutExercisesNothingIsSent() =
        runTest {
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseEmpty()
            model.save()

            assertTrue(api.createdPlans.isEmpty())
            assertEquals(false, editing(model).draft.canSave)
        }

    @Test
    fun offlineThePlanIsQueuedWithTheSameBody() =
        runTest {
            api.createPlanReply = { throw ApiFailure.Network(IOException("offline")) }
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseEmpty()
            model.add(exercise("bench"))
            model.save()

            assertEquals(PlanSheetStep.Queued, model.state.value.step)
            val row = outbox.entries.single()
            assertEquals(OutboxKind.CreatePlan, row.kind)
            val queued = MakarraJson.decodeFromString(CreatePlanPayload.serializer(), row.payloadJson).body
            assertEquals(api.createdPlans.single(), queued)
        }

    @Test
    fun aRefusedPlanKeepsTheFormWithTheMessageAndQueuesNothing() =
        runTest {
            api.createPlanReply = { throw conflict("Not a strength exercise.", "exercise_kind") }
            val model = PlanEditorViewModel(deps, "Training")
            model.chooseEmpty()
            model.add(exercise("bench"))
            model.save()

            assertIs<ApiFailure.Conflict>(editing(model).failure)
            assertTrue(outbox.entries.isEmpty())
        }

    @Test
    fun aRoutineTemplateOpensWeeklyAndUpdatesTheTemplate() =
        runTest {
            val routine = template("t1", "Beine", weekdays = listOf(1, 4))
            val model = PlanEditorViewModel(deps, "Training")
            model.choose(routine)
            assertEquals(PlanTiming.Weekly, editing(model).draft.timing)
            model.add(exercise("squat"))
            model.save()

            assertEquals("t1", api.updatedTemplates.single().first)
            assertEquals(
                listOf(1, 4),
                api.updatedTemplates
                    .single()
                    .second.weekdays,
            )
            assertTrue(api.createdPlans.isEmpty())
        }

    @Test
    fun timedAndCardioExercisesGetIosDefaultsAndBikeIsLeftOut() {
        val draft =
            PlanDraft
                .empty("Training", "app-1")
                .add(exercise("plank").copy(measure = ExerciseMeasure.Time))
                .add(exercise("rower").copy(kind = ExerciseKind.Cardio))
                .add(exercise("bike").copy(kind = ExerciseKind.Bike))

        assertEquals(listOf("plank", "rower"), draft.exercises.map { it.exerciseId })
        assertEquals(listOf(30, 30, 30), draft.exercises[0].sets.map { it.durationS })
        assertEquals(listOf(300), draft.exercises[1].sets.map { it.durationS })
        assertNull(draft.exercises[0].sets[0].weightKg)
    }
}
