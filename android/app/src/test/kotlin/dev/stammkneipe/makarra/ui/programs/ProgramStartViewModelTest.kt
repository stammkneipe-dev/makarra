package dev.stammkneipe.makarra.ui.programs

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import dev.stammkneipe.makarra.ui.planning.conflict
import dev.stammkneipe.makarra.ui.planning.plan
import dev.stammkneipe.makarra.ui.planning.program
import dev.stammkneipe.makarra.ui.planning.run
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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #161 acceptance: the start flow, the active run, and today's workout with a fake API. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class ProgramStartViewModelTest {
    private val api = PlanningFakeApi()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun firstStartSendsReplaceFalseWithANewRequestId() =
        runTest {
            val model = ProgramStartViewModel(api)

            val outcome = model.start("gzclp", listOf(5, 1, 3), progressive = true, replace = false)

            assertIs<StartOutcome.Started>(outcome)
            val body = api.startedRuns.single()
            assertFalse(body.replace)
            assertTrue(body.clientRequestId.startsWith("app-"))
            assertEquals(listOf(1, 3, 5), body.weekdays)
        }

    @Test
    fun activeRunAsksAndSendsNothingUntilConfirm() =
        runTest {
            api.startReply = { body ->
                if (body.replace) {
                    Idempotent(run("r2"), false)
                } else {
                    throw conflict("Another run is active.", "active_run", "r0")
                }
            }
            val model = ProgramStartViewModel(api)
            model.toggleDay(1)
            model.toggleDay(4)

            model.begin("gzclp")
            assertEquals(StartState.Done(StartOutcome.NeedsReplace("r0")), model.state.value)
            assertEquals(1, api.startedRuns.size)

            // Dismissing the dialog sends nothing, and a stray confirm then does nothing either.
            model.dismiss()
            model.confirmReplace()
            assertEquals(1, api.startedRuns.size)

            model.begin("gzclp")
            model.confirmReplace()

            assertEquals(listOf(false, false, true), api.startedRuns.map { it.replace })
            assertEquals(
                1,
                api.startedRuns
                    .map { it.clientRequestId }
                    .toSet()
                    .size,
            )
            assertEquals(listOf(1, 4), api.startedRuns.last().weekdays)
            val done = assertIs<StartState.Done>(model.state.value)
            assertEquals("r2", assertIs<StartOutcome.Started>(done.outcome).run.id)
        }

    @Test
    fun anotherConflictOrAFailureIsFailedNotNeedsReplace() =
        runTest {
            api.startReply = { throw conflict("Program is archived.", "archived") }
            val model = ProgramStartViewModel(api)
            assertIs<StartOutcome.Failed>(model.start("gzclp", listOf(1), progressive = true, replace = false))

            api.startReply = { throw ApiFailure.Network(IOException("offline")) }
            val offline = model.start("gzclp", listOf(1), progressive = true, replace = false)
            assertIs<ApiFailure.Network>(assertIs<StartOutcome.Failed>(offline).failure)
            // A lost answer may have started the run: the retry is a replay with the same id.
            assertEquals(
                1,
                api.startedRuns
                    .map { it.clientRequestId }
                    .toSet()
                    .size,
            )
        }

    @Test
    fun startNeedsAtLeastOneWeekday() {
        val model = ProgramStartViewModel(api)
        model.begin("gzclp")
        model.toggleDay(9)
        model.begin("gzclp")

        assertTrue(api.startedRuns.isEmpty())
        assertEquals(StartState.Idle, model.state.value)
    }

    @Test
    fun noCurrentRunIsTheListNotAnError() =
        runTest {
            api.programsReply = { listOf(program("gzclp")) }
            val model = ProgramListViewModel(api, { "es" })

            model.load()

            assertNull(model.state.value.run)
            assertIs<Load.Ready<*>>(model.state.value.programs)
            assertEquals(listOf("programs es", "currentProgramRun"), api.calls)
        }

    @Test
    fun todaysWorkoutAsksForTheNextPlanThenStartsIt() =
        runTest {
            api.currentRunReply = { run("r1") }
            api.nextPlanReply = { plan("p9", "2026-12-09", programRunId = it) }
            val model = ProgramListViewModel(api, { "de" })
            model.load()
            val started = mutableListOf<Plan>()

            model.todaysWorkout { started += it }

            assertTrue("nextProgramPlan r1" in api.calls)
            assertEquals("r1", started.single().programRunId)
        }

    @Test
    fun noNextSessionSendsNothing() =
        runTest {
            api.currentRunReply = { run("r1", next = null) }
            val model = ProgramListViewModel(api, { "de" })
            model.load()

            model.todaysWorkout { throw AssertionError("started") }

            assertFalse(api.calls.any { it.startsWith("nextProgramPlan") })
        }

    @Test
    fun aBuiltinProgramIsNotEditable() =
        runTest {
            val builtin = ProgramDetailViewModel("gzclp", api, { "de" })
            builtin.load()
            builtin.editTitle("Mein GZCLP")
            builtin.save()
            assertFalse(builtin.state.value.editable)
            assertFalse(api.calls.any { it.startsWith("updateProgram") })

            api.programReply = { program(it, builtin = false, title = "Eigener") }
            val own = ProgramDetailViewModel("own-1", api, { "de" })
            own.load()
            own.editTitle("Eigener B")
            own.save()
            assertTrue(own.state.value.editable)
            assertTrue("updateProgram own-1" in api.calls)
        }
}
