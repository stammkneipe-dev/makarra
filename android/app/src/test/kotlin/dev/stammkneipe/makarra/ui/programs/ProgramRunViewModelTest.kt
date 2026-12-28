package dev.stammkneipe.makarra.ui.programs

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramLiftResult
import dev.stammkneipe.makarra.model.ProgramRunPatch
import dev.stammkneipe.makarra.model.ProgramRunStatus
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import dev.stammkneipe.makarra.ui.planning.PlanningFakeMirror
import dev.stammkneipe.makarra.ui.planning.conflict
import dev.stammkneipe.makarra.ui.planning.program
import dev.stammkneipe.makarra.ui.planning.run
import dev.stammkneipe.makarra.ui.planning.template
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Run management like iOS `ProgramModel`: days, growing weights, end, dismiss, repeat, delete, compose. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class ProgramRunViewModelTest {
    private val api = PlanningFakeApi()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private suspend fun loaded(): ProgramListViewModel {
        api.currentRunReply = { run("r1") }
        return ProgramListViewModel(api, { "de" }).also { it.load() }
    }

    @Test
    fun changingDaysPatchesTheRunAndShowsTheAnswer() =
        runTest {
            val model = loaded()
            model.update(ProgramRunPatch.ChangeDays(listOf(2, 4, 6)))

            assertEquals("r1" to ProgramRunPatch.ChangeDays(listOf(2, 4, 6)), api.runPatches.single())
            assertEquals(
                listOf(2, 4, 6),
                model.state.value.run
                    ?.weekdays,
            )
        }

    @Test
    fun endingTheRunClearsTheCard() =
        runTest {
            val model = loaded()
            model.update(ProgramRunPatch.End)

            assertEquals(ProgramRunPatch.End, api.runPatches.single().second)
            assertNull(model.state.value.run)
            assertTrue(model.state.value.runLoaded)
        }

    @Test
    fun aFailedPatchKeepsTheRunAndShowsTheFailure() =
        runTest {
            val model = loaded()
            api.updateRunReply = { _, _ -> throw conflict("nope", "x") }
            model.update(ProgramRunPatch.SetProgressive(false))

            assertTrue(
                model.state.value.run
                    ?.progressive == true,
            )
            assertIs<ApiFailure.Conflict>(model.state.value.failure)
        }

    @Test
    fun daysAreNoneOrExactlyTheSessionsPerWeek() {
        val form = ProgramDaysForm.of(run("r1"))
        assertTrue(form.valid)
        assertFalse(form.toggle(2).valid)
        assertEquals(emptyList(), form.copy(fixed = false).chosen)
        assertTrue(form.copy(fixed = false).valid)
    }

    @Test
    fun repeatSendsRepeatOfWithTheEndWeightsAndAsksBeforeReplace() =
        runTest {
            val finished = run("r1").copy(status = ProgramRunStatus.Completed, next = null)
            api.currentRunReply = { finished }
            val model = ProgramListViewModel(api, { "de" }).also { it.load() }
            api.repeatReply = { throw conflict("Another run is active.", "active_run", "r0") }

            model.openRepeat(Locale.GERMAN)
            model.sendRepeat()

            assertIs<RepeatState.NeedsReplace>(model.state.value.repeat)
            assertFalse(api.repeatedRuns.single().replace)
            assertEquals("r1", api.repeatedRuns.single().repeatOf)

            api.repeatReply = { Idempotent(run("r2"), false) }
            model.confirmRepeatReplace()

            assertTrue(api.repeatedRuns[1].replace)
            assertEquals(api.repeatedRuns[0].clientRequestId, api.repeatedRuns[1].clientRequestId)
            assertEquals(RepeatState.Closed, model.state.value.repeat)
            assertEquals(
                "r2",
                model.state.value.run
                    ?.id,
            )
        }

    @Test
    fun deletingAnOwnProgramRemovesItFromTheList() =
        runTest {
            api.programsReply = { listOf(program("gzclp"), program("own-1", builtin = false, title = "Mein Plan")) }
            val model = ProgramListViewModel(api, { "de" }).also { it.load() }

            model.delete(
                model.state.value.own
                    .single(),
            )

            assertTrue("deleteProgram own-1" in api.calls)
            val programs = assertIs<Load.Ready<List<Program>>>(model.state.value.programs)
            assertEquals(listOf("gzclp"), programs.value.map { it.id })
        }

    @Test
    fun aBuiltinProgramIsNeverDeleted() =
        runTest {
            api.programsReply = { listOf(program("gzclp")) }
            val model = ProgramListViewModel(api, { "de" }).also { it.load() }
            model.delete(program("gzclp"))
            assertFalse(api.calls.any { it.startsWith("deleteProgram") })
        }

    @Test
    fun composerSendsTemplatesInOrderOnce() =
        runTest {
            val model = ProgramComposerViewModel(api, PlanningFakeMirror(api))
            val a = template("t1", "A")
            val b = template("t2", "B")
            model.edit {
                it
                    .copy(title = " Mein Plan ")
                    .add(a)
                    .add(b)
                    .move(1, -1)
                    .weeks(-4)
            }
            model.edit { it.copy(hasDeload = true) }
            model.save()

            val body = api.createdPrograms.single()
            assertEquals("Mein Plan", body.title)
            assertEquals(listOf("t2", "t1"), body.workouts.map { it.templateId })
            assertEquals(4, body.weeks)
            assertEquals(4, body.deloadWeek)
            assertEquals(
                "own-new",
                model.state.value.created
                    ?.id,
            )
        }

    @Test
    fun liftLineMatchesIos() {
        val lift = ProgramLiftResult("squat", "Squat", null, "Kniebeuge", 60.0, 97.5, 37.5)
        assertEquals("60 → 97,5 kg (+37,5 kg)", ProgramNumbers.lift(lift, Locale.GERMAN))
        assertEquals("1,2", ProgramNumbers.tonnes(1_234.0, Locale.GERMAN))
        assertNull(ProgramNumbers.lift(lift.copy(lastLiftedKg = null), Locale.GERMAN))
    }
}
