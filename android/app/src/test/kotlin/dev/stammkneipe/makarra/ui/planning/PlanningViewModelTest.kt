package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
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

/** #160 acceptance on the ViewModels with a fake API. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanningViewModelTest {
    private val api = PlanningFakeApi()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun loadAsksForBerlinTodayThroughSixDays() =
        runTest {
            // 23:30 UTC on the 8th is already the 9th in Berlin.
            val clock = TestClock(Instant.parse("2026-12-08T23:30:00Z"))
            val model = PlanListViewModel(api, PlanningFakeMirror(api), clock)
            api.plansReply = { listOf(plan("b", "2026-12-11"), plan("a", "2026-12-09", programRunId = "r1")) }

            model.load()

            assertEquals("plans 2026-12-09 2026-12-15", api.calls.first())
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans)
            assertEquals(listOf("a", "b"), plans.value.map { it.id })
            assertEquals(
                "2026-12-09",
                model.state.value.today
                    ?.iso,
            )
        }

    @Test
    fun skipSendsSkippedAndDeleteCallsDeletePlan() =
        runTest {
            api.plansReply = { listOf(plan("p1", "2026-12-08"), plan("p2", "2026-12-09")) }
            val model = PlanListViewModel(api, PlanningFakeMirror(api), TestClock())
            model.load()

            model.skip("p1")
            model.delete("p2")

            assertEquals(listOf("p1" to PlanStatus.Skipped), api.statusPatches)
            assertTrue("deletePlan p2" in api.calls)
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value
            assertEquals(listOf("p1"), plans.map { it.id })
            assertEquals(PlanStatus.Skipped, plans.single().status)
        }

    @Test
    fun pauseGoesThroughUpdateTemplate() =
        runTest {
            api.templatesReply = { listOf(template("t1", "Beine", weekdays = listOf(1, 4))) }
            val model = PlanListViewModel(api, PlanningFakeMirror(api), TestClock())
            model.load()
            val routine = assertIs<Load.Ready<List<Template>>>(model.state.value.templates)

            model.setPaused(routine.value.single(), paused = true)

            val (id, write) = api.updatedTemplates.single()
            assertEquals("t1", id)
            assertTrue(write.paused)
            assertEquals(listOf(1, 4), write.weekdays)
        }

    @Test
    fun aFailedSkipKeepsTheListAndShowsTheFailure() =
        runTest {
            api.plansReply = { listOf(plan("p1", "2026-12-08")) }
            val failing =
                object : MakarraApi by api {
                    override suspend fun updatePlanStatus(
                        id: String,
                        status: PlanStatus,
                        sessionId: String?,
                    ) = throw ApiFailure.Network(IOException("offline"))
                }
            val offline = PlanListViewModel(failing, PlanningFakeMirror(failing), TestClock())
            offline.load()

            offline.skip("p1")

            assertIs<ApiFailure.Network>(offline.state.value.failure)
            val plans = assertIs<Load.Ready<List<Plan>>>(offline.state.value.plans).value
            assertEquals(PlanStatus.Planned, plans.single().status)
        }

    @Test
    fun createSendsOneRequestIdAndARetryReusesIt() =
        runTest {
            var first = true
            api.createTemplateReply = { write ->
                if (first) {
                    first = false
                    throw ApiFailure.Network(IOException("lost"))
                }
                Idempotent(template("t1", write.title), replayed = true)
            }
            val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
            model.edit { it.copy(title = "Push") }
            model.addExercise(exercise("bench"))

            model.save()
            assertIs<TemplateStatus.Failed>(model.state.value.status)
            model.save()

            val sent = api.createdTemplates.map { it.clientRequestId }
            assertEquals(2, sent.size)
            assertEquals(1, sent.toSet().size)
            assertTrue(sent.first().startsWith("app-"))
            assertIs<TemplateStatus.Saved>(model.state.value.status)
        }

    @Test
    fun aReplayedCreateShowsOneTemplateAfterTheListReloads() =
        runTest {
            api.createTemplateReply = { Idempotent(template("t1", it.title), replayed = true) }
            val editor = TemplateEditorViewModel(TemplateEditorState.create(), api)
            editor.edit { it.copy(title = "Push") }
            editor.addExercise(exercise("bench"))
            editor.save()
            editor.save()

            api.templatesReply = { listOf(template("t1", "Push")) }
            val list = PlanListViewModel(api, PlanningFakeMirror(api), TestClock())
            list.load()

            val templates = assertIs<Load.Ready<List<Template>>>(list.state.value.templates)
            assertEquals(listOf("t1"), templates.value.map { it.id })
        }

    @Test
    fun updateReusesTheTemplateIdAndCreatesNothing() =
        runTest {
            val model = TemplateEditorViewModel(TemplateEditorState.edit(template("t7", "Zug")), api)
            model.edit { it.copy(title = "Zug B") }
            model.addExercise(exercise("row"))

            model.save()

            assertEquals(listOf("updateTemplate t7"), api.calls)
            assertTrue(api.createdTemplates.isEmpty())
            assertEquals(
                "Zug B",
                api.updatedTemplates
                    .single()
                    .second.title,
            )
        }

    @Test
    fun weekdayChipsOnlyAllowOneToSeven() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        listOf(0, 8, -1, 3, 7, 1, 3).forEach(model::toggleWeekday)

        assertEquals(setOf(1, 7), model.state.value.weekdays)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), Weekdays.all)
    }

    @Test
    fun emptyWeekdaysIsATemplateNotARoutine() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.edit { it.copy(title = "Push") }
        model.addExercise(exercise("bench"))

        assertEquals(
            emptyList(),
            model.state.value.write
                ?.weekdays,
        )
    }

    @Test
    fun anExerciseKindConflictKeepsTheEditorOpenWithTheServerMessage() =
        runTest {
            api.createTemplateReply = { throw conflict("Bike exercises are sessions.", "exercise_kind", "bike") }
            val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
            model.edit { it.copy(title = "Rad") }
            model.addExercise(exercise("bench"))

            model.save()

            val failed = assertIs<TemplateStatus.Failed>(model.state.value.status)
            assertEquals("Bike exercises are sessions.", failed.failure.message)
            assertEquals("Rad", model.state.value.title)
            assertEquals(1, model.state.value.exercises.size)
        }

    @Test
    fun weightMovesInOneKiloStepsAndBelowTheFirstIsBodyweight() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bench"))

        fun weights() =
            model.state.value.exercises
                .single()
                .sets
                .map { it.weightKg }

        model.changeWeight(0, 1)
        model.changeWeight(0, 1)
        assertEquals(listOf(2.0, 2.0, 2.0), weights())

        model.changeWeight(0, -2)
        assertEquals(listOf(null, null, null), weights())
    }

    @Test
    fun aBikeExerciseIsNotAdded() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bike", ExerciseKind.Bike))

        assertTrue(
            model.state.value.exercises
                .isEmpty(),
        )
        assertNull(model.state.value.write)
    }

    @Test
    fun offlineShowsTheMirrorWithAHintNotAnError() =
        runTest {
            val mirror = PlanningFakeMirror(api)
            mirror.plans = listOf(plan("old", "2026-12-08"), plan("p1", "2026-12-10"), plan("p0", "2026-12-09"))
            mirror.templates = listOf(template("t1", "Beine"))
            api.plansReply = { throw ApiFailure.Network(IOException("offline")) }
            api.templatesReply = { throw ApiFailure.Unavailable(retryAfterSeconds = 30) }
            val model = PlanListViewModel(api, mirror, TestClock(Instant.parse("2026-12-09T08:00:00Z")))

            model.load()

            val state = model.state.value
            assertTrue(state.offline)
            // Yesterday's mirrored plan is outside today…+6 and stays hidden; the rest is sorted.
            assertEquals(listOf("p0", "p1"), assertIs<Load.Ready<List<Plan>>>(state.plans).value.map { it.id })
            assertEquals(listOf("t1"), assertIs<Load.Ready<List<Template>>>(state.templates).value.map { it.id })
        }

    @Test
    fun theMirrorShowsBeforeTheServerAnswers() =
        runTest {
            val mirror = PlanningFakeMirror(api)
            mirror.plans = listOf(plan("cached", "2026-12-09"))
            val model = PlanListViewModel(api, mirror, TestClock(Instant.parse("2026-12-09T08:00:00Z")))
            var shownWhileLoading: Load<List<Plan>>? = null
            api.plansReply = {
                shownWhileLoading = model.state.value.plans
                listOf(plan("fresh", "2026-12-09"))
            }

            model.load()

            assertEquals(listOf("cached"), assertIs<Load.Ready<List<Plan>>>(shownWhileLoading).value.map { it.id })
            assertEquals(listOf("fresh"), assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value.map { it.id })
            assertEquals(listOf("fresh"), mirror.plans.map { it.id })
            assertFalse(model.state.value.offline)
        }

    @Test
    fun aServerErrorThatIsNotOfflineIsShown() =
        runTest {
            api.plansReply = { throw conflict("Nope.", "other") }
            val model = PlanListViewModel(api, PlanningFakeMirror(api), TestClock())

            model.load()

            assertIs<Load.Failed>(model.state.value.plans)
            assertFalse(model.state.value.offline)
        }
}
