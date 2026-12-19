package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.data.DeleteTemplatePayload
import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Template editor and source parity with iOS: delete, rest, reorder, starters, repeat last workout. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class TemplateParityTest {
    private val api = PlanningFakeApi()
    private val outbox = MemoryOutbox()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private suspend fun list(): PlanListViewModel {
        api.templatesReply = { listOf(template("t1", "Beine", weekdays = listOf(1)), template("t2", "Push")) }
        val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(outbox), TestClock())
        model.load()
        return model
    }

    private fun shown(model: PlanListViewModel): List<String> =
        assertIs<Load.Ready<List<Template>>>(model.state.value.templates).value.map { it.id }

    @Test
    fun deleteTemplateCallsTheRouteAndTheRowLeaves() =
        runTest {
            val model = list()
            val pause = PatchTemplatePayload.of("t1", template("t1", "Beine").toWrite().copy(paused = true))
            outbox.enqueue(
                OutboxEntry(
                    LocalId("old"),
                    OutboxKind.PatchTemplate,
                    encodeOutboxPayload(PatchTemplatePayload.serializer(), pause),
                    Instant.EPOCH,
                    0,
                ),
            )
            model.deleteTemplate(template("t1", "Beine"))

            assertTrue(api.calls.contains("deleteTemplate t1"))
            assertEquals(listOf("t2"), shown(model))
            // The stale pause of the deleted routine is superseded by the delete, never sent after it.
            assertEquals(listOf(OutboxKind.DeleteTemplate), outbox.entries.map { it.kind })
        }

    @Test
    fun offlineTheDeleteIsQueuedAndTheRowStaysHiddenAfterAReload() =
        runTest {
            val model = list()
            api.deleteTemplateReply = { throw ApiFailure.Network(IOException("offline")) }
            model.deleteTemplate(template("t2", "Push"))

            val row = outbox.entries.single()
            assertEquals(OutboxKind.DeleteTemplate, row.kind)
            val payload = MakarraJson.decodeFromString(DeleteTemplatePayload.serializer(), row.payloadJson)
            assertEquals(DeleteTemplatePayload("t2"), payload)
            assertEquals(listOf("t1"), shown(model))
            assertNull(model.state.value.failure)
            model.load()
            assertEquals(listOf("t1"), shown(model))
        }

    @Test
    fun restMovesIn15SecondStepsWithinTheServerRange() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bench"))
        model.changeRest(0, 2)
        assertEquals(
            listOf(150, 150, 150),
            model.state.value.exercises[0]
                .sets
                .map { it.restSeconds },
        )
        repeat(100) { model.changeRest(0, -1) }
        assertEquals(
            0,
            model.state.value.exercises[0]
                .sets[0]
                .restSeconds,
        )
        repeat(100) { model.changeRest(0, 1) }
        assertEquals(
            900,
            model.state.value.exercises[0]
                .sets[0]
                .restSeconds,
        )
    }

    @Test
    fun aSupersetMovesAsOneBlock() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        listOf("a", "b", "c").forEach { model.addExercise(exercise(it)) }
        model.linkWithNext(0)
        val state = model.state.value
        assertFalse(state.canMove(0, ExerciseMove.Up))
        assertTrue(state.canMove(2, ExerciseMove.Top))

        model.move(2, ExerciseMove.Top)
        val moved = model.state.value.exercises
        assertEquals(listOf("c", "a", "b"), moved.map { it.exerciseId })
        assertEquals(listOf(0, 1, 2), moved.map { it.position })
        assertNull(moved[0].superset)
        assertEquals(moved[1].superset, moved[2].superset)
    }

    @Test
    fun startersShowOnlyWithoutTemplatesAndSaveTheTemplateBeforeThePlan() =
        runTest {
            val model = PlanEditorViewModel(deps(), "Training")
            model.loadTemplates()
            assertTrue(model.state.value.showsStarters)

            val exercises = Starter.FullBodyA.exercises { "x" }
            assertEquals(7, exercises.size)
            assertEquals(listOf(30, 30, 30), exercises.last().sets.map { it.durationS })
            assertEquals(ExerciseMeasure.Time, exercises.last().exerciseMeasure)
            model.chooseStarter("Ganzkörper A", exercises)
            model.save()

            val creates = api.calls.filter { it.startsWith("create") }
            assertEquals(listOf("createTemplate", "createPlan 2026-12-08"), creates)
            assertEquals("Ganzkörper A", api.createdTemplates.single().title)
            assertEquals(emptyList(), api.createdTemplates.single().weekdays)
        }

    @Test
    fun repeatLastWorkoutTakesTheLoggedSetsAndItsNotesAsTitle() =
        runTest {
            api.templatesReply = { listOf(template("t1", "Push")) }
            api.sessionsReply = { listOf(Session.Strength(lastWorkout())) }
            val model = PlanEditorViewModel(deps(), "Training")
            model.loadTemplates()
            assertFalse(model.state.value.showsStarters)
            val last = model.state.value.lastWorkout ?: throw AssertionError("no last workout")

            model.repeat(last, "Letztes Training")
            val draft = assertIs<PlanSheetStep.Editing>(model.state.value.step).draft
            assertEquals("Oberkörper", draft.title)
            assertEquals(listOf("bench"), draft.exercises.map { it.exerciseId })
            assertEquals(listOf(8, 6), draft.exercises[0].sets.map { it.reps })
            assertEquals(listOf(80.0, null), draft.exercises[0].sets.map { it.weightKg })
            assertEquals(listOf(120, 120), draft.exercises[0].sets.map { it.restSeconds })
            assertEquals(listOf(60), draft.exercises[0].warmupSets.map { it.restSeconds })
        }

    private val now = Instant.parse("2026-12-08T18:00:00Z")

    private fun deps() = PlanningDeps(api, PlanningFakeMirror(api), planningQueue(outbox), { now }, { "de" }) {}

    private fun lastWorkout() =
        StrengthSession(
            id = "s1",
            performedOn = CalendarDate("2026-12-07"),
            notes = "Oberkörper",
            exercises =
                listOf(
                    SessionExercise(
                        "e1",
                        "bench",
                        "Bench",
                        "Bankdrücken",
                        "Bankdrücken",
                        ExerciseMeasure.Reps,
                        1,
                        null,
                        null,
                        warmupSets = listOf(SetEntry("w1", 1, 10, 20.0, null, null, null, true)),
                        sets =
                            listOf(
                                SetEntry("t1", 1, 8, 80.0, null, null, null, false),
                                SetEntry("t2", 2, 6, 0.0, null, null, null, false),
                            ),
                    ),
                    SessionExercise(
                        "e2",
                        "row",
                        "Row",
                        "Rudern",
                        "Rudern",
                        ExerciseMeasure.Reps,
                        2,
                        null,
                        null,
                        warmupSets = emptyList(),
                        sets = emptyList(),
                    ),
                ),
            createdAt = "2026-12-07T10:00:00Z",
            updatedAt = "2026-12-07T10:00:00Z",
        )
}
