package dev.stammkneipe.makarra.ui.planning
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.PlanExercise
import dev.stammkneipe.makarra.model.PlanOrigin
import dev.stammkneipe.makarra.model.PlanSet
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.SeriesChange
import dev.stammkneipe.makarra.model.SeriesConflict
import dev.stammkneipe.makarra.model.SeriesEntry
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure rules of plan edits: which days a move may pick, which scopes an edit offers. */
class PlanEditModelsTest {
    private val today = CalendarDate("2026-12-09") // Wednesday

    @Test
    fun moveOffersTheRestOfTheUnitsWeekFromToday() {
        val days = moveTargets(plan("p1", "2026-12-08"), today)
        assertEquals(listOf("2026-12-09", "2026-12-10", "2026-12-11", "2026-12-12", "2026-12-13"), days.map { it.iso })
    }

    @Test
    fun moveOffersNothingForAWeekThatIsOver() {
        assertTrue(moveTargets(plan("p1", "2026-12-01"), today).isEmpty())
    }

    @Test
    fun moveOffersTheWholeFutureWeek() {
        val days = moveTargets(plan("p1", "2026-12-15"), today)
        assertEquals("2026-12-14", days.first().iso)
        assertEquals("2026-12-20", days.last().iso)
        assertEquals(7, days.size)
    }

    @Test
    fun theSameSeriesBlocksATargetDayButAnotherSeriesDoesNot() {
        val unit = plan("p1", "2026-12-08", programRunId = "r1")
        val other = plan("p2", "2026-12-09", programRunId = "r1")
        val stranger = plan("p3", "2026-12-10", programRunId = "r2")
        val single = plan("p4", "2026-12-10")
        val week = listOf(unit, other, stranger, single)

        assertEquals(other, sameSeriesOn(CalendarDate("2026-12-09"), unit, week))
        assertNull(sameSeriesOn(CalendarDate("2026-12-10"), unit, week))
        assertNull(sameSeriesOn(CalendarDate("2026-12-10"), single, week))
    }

    @Test
    fun aDoneUnitDoesNotBlockTheDay() {
        val unit = plan("p1", "2026-12-08", programRunId = "r1")
        val done = plan("p2", "2026-12-09", programRunId = "r1", status = PlanStatus.Done)
        assertNull(sameSeriesOn(CalendarDate("2026-12-09"), unit, listOf(unit, done)))
    }

    @Test
    fun scopesGrowWithTheWeekTheRoutineAndTheProgram() {
        val week = CalendarDate("2026-12-09")
        val program = plan("p1", "2026-12-09", programRunId = "r1")
        assertEquals(listOf(EditScope.Unit, EditScope.Week, EditScope.ProgramPosition), editScopes(program, week))
        val routine =
            plan("p2", "2026-12-09").copy(
                origin = PlanOrigin.Routine("t1", CalendarDate("2026-12-09"), 3, moved = false),
            )
        assertEquals(listOf(EditScope.Unit, EditScope.Week, EditScope.Routine), editScopes(routine, week))
        val later = plan("p3", "2026-12-16")
        assertEquals(listOf(EditScope.Unit), editScopes(later, week))
    }

    @Test
    fun editingOneExerciseKeepsOtherHeterogeneousSetsAndSupersets() {
        val first =
            PlanExercise(
                id = "pe-1",
                exerciseId = "bench",
                exerciseName = "Bench press",
                exerciseNameDe = "Bankdrücken",
                exerciseDisplayName = "Bankdrücken",
                position = 0,
                notes = null,
                superset = 1,
                warmupSets = emptyList(),
                sets =
                    listOf(
                        PlanSet("s1", 1, 5, 80.0, 120, null, null, null, false),
                        PlanSet("s2", 2, 3, 90.0, 180, null, null, null, false),
                    ),
            )
        val second =
            PlanExercise(
                id = "pe-2",
                exerciseId = "row",
                exerciseName = "Row",
                exerciseNameDe = "Rudern",
                exerciseDisplayName = "Rudern",
                position = 1,
                notes = null,
                superset = 1,
                warmupSets = emptyList(),
                sets =
                    listOf(
                        PlanSet("s3", 1, 8, 60.0, 90, null, null, null, false),
                        PlanSet("s4", 2, 12, 40.0, 60, null, null, null, false),
                        PlanSet("s5", 3, 6, 70.0, 150, null, null, null, false),
                    ),
            )
        val draft = PlanDraft.of(PlanSource.FromStarter, "Push", listOf(first.asEditable(), second.asEditable()))

        val edited = draft.weight(0, 1).sets(0, 1)

        val other = edited.exercises[1]
        assertEquals(listOf(8, 12, 6), other.sets.map { it.reps })
        assertEquals(listOf(60.0, 40.0, 70.0), other.sets.map { it.weightKg })
        assertEquals(listOf(90, 60, 150), other.sets.map { it.restSeconds })
        assertEquals(listOf(1, 1), edited.exercises.map { it.superset })
        val firstReps = edited.exercises[0].sets.map { it.reps }
        assertEquals(listOf(5, 3), firstReps.take(2))
    }

    @Test
    fun routinesWithDaysPlanWhilePausedOnesDoNot() {
        val active = template("t1", "Beine", weekdays = listOf(1, 4))
        val paused = template("t2", "Push", weekdays = listOf(2), paused = true)
        val noDays = template("t3", "Baukasten")
        assertEquals(listOf(active), listOf(active, paused, noDays).planningRoutines())
    }
}

/** The three edit sheets on the ViewModel: a move, a series' days, a unit edit. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanEditViewModelTest {
    private val api = PlanningFakeApi()
    private val deps =
        PlanningDeps(
            api,
            PlanningFakeMirror(api),
            planningQueue(MemoryOutbox()) {},
            TestClock(),
            { "de" },
        ) {}
    private var reloads = 0
    private val model = PlanEditViewModel(deps) { reloads++ }
    private val editing =
        PlanEditing(
            version = 1,
            start = true,
            cancel = true,
            move = true,
            editExercises = true,
            seriesPreview = true,
            seriesApply = true,
            revision = "updated_at",
            weekScope = true,
        )

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun aMoveSendsTheNewDateAndThePlansRevision() =
        runTest {
            val unit = plan("p1", "2026-12-08")
            model.openMove(unit, CalendarDate("2026-12-08"))
            model.chooseMoveDate(CalendarDate("2026-12-09"))
            model.checkMoveTarget(emptyList())

            model.confirmMove()

            assertEquals(listOf("p1" to CalendarDate("2026-12-09")), api.movedPlans)
            assertEquals(1, reloads)
            assertNull(model.state.value.move)
        }

    @Test
    fun aBlockedDayIsNotSent() =
        runTest {
            val unit = plan("p1", "2026-12-08", programRunId = "r1")
            val sameSeries = plan("p2", "2026-12-09", programRunId = "r1")
            model.openMove(unit, CalendarDate("2026-12-08"))
            model.chooseMoveDate(CalendarDate("2026-12-09"))
            model.checkMoveTarget(listOf(unit, sameSeries))

            model.confirmMove()

            assertTrue(api.movedPlans.isEmpty())
            assertNotNull(
                model.state.value.move
                    ?.blocked,
            )
        }

    @Test
    fun aRefusedMoveKeepsTheSheetAndShowsTheServerMessage() =
        runTest {
            api.movePlanReply = { _, _ ->
                throw ApiFailure.Conflict(ErrorBody(ErrorCode.Conflict, "Already planned.", null))
            }
            model.openMove(plan("p1", "2026-12-08"), CalendarDate("2026-12-08"))
            model.chooseMoveDate(CalendarDate("2026-12-09"))
            model.confirmMove()

            assertIs<ApiFailure.Conflict>(model.state.value.failure)
            assertNotNull(model.state.value.move)
            // A conflict reloads the list behind the sheet instead of overwriting the server's state.
            assertEquals(1, reloads)
        }

    @Test
    fun adjustingPreviewsThenAppliesUnderTheSameRevision() =
        runTest {
            api.previewReply = { request ->
                preview(
                    request,
                    revision = "rev-9",
                    entries =
                        listOf(
                            SeriesEntry(
                                "p1",
                                "move",
                                "weekday_changed",
                                CalendarDate("2026-12-16"),
                                CalendarDate("2026-12-17"),
                                3,
                                4,
                                "Ganzkörper B",
                            ),
                        ),
                )
            }
            model.openAdjust(listOf(SeriesRef.Program(run("r1"))), editing)
            model.toggleAdjustDay(2)
            model.toggleAdjustDay(1)

            model.previewAdjust()
            val change = assertIs<SeriesChange.Weekdays>(api.previewRequests.last().change)
            assertEquals(listOf(2, 3, 5), change.weekdays)
            assertEquals(
                "rev-9",
                model.state.value.adjust
                    ?.shown
                    ?.preview
                    ?.revision,
            )

            model.applyAdjust()
            assertEquals("rev-9", api.applyRequests.last().revision)
            assertEquals(1, reloads)
        }

    @Test
    fun aWeekOnlyChangeSendsTheCurrentMondayAsWeekStart() =
        runTest {
            model.openAdjust(listOf(SeriesRef.Program(run("r1"))), editing)
            model.setAdjustScope(SeriesScope.Week)
            model.toggleAdjustDay(2)

            model.previewAdjust()

            assertEquals(CalendarDate("2026-12-07"), api.previewRequests.last().weekStart)
        }

    @Test
    fun aPermanentChangeSendsNoWeekStart() =
        runTest {
            model.openAdjust(listOf(SeriesRef.Program(run("r1"))), editing)
            model.toggleAdjustDay(2)

            model.previewAdjust()

            assertNull(api.previewRequests.last().weekStart)
        }

    @Test
    fun aConflictBlocksApply() =
        runTest {
            api.previewReply = { request ->
                preview(
                    request,
                    conflicts =
                        listOf(
                            SeriesConflict("p1", "target_occupied", CalendarDate("2026-12-15"), "p9"),
                        ),
                )
            }
            model.openAdjust(listOf(SeriesRef.Program(run("r1"))), editing)
            model.toggleAdjustDay(2)
            model.previewAdjust()

            model.applyAdjust()

            assertTrue(api.applyRequests.isEmpty())
            assertTrue(
                model.state.value.adjust
                    ?.shown
                    ?.preview
                    ?.blocked == true,
            )
        }

    @Test
    fun anOldServerAdjustsDirectly() =
        runTest {
            val routine = SeriesRef.Routine(template("t1", "Beine", weekdays = listOf(1, 4)))
            model.openAdjust(listOf(routine), editing.copy(seriesPreview = false))
            model.toggleAdjustDay(1)

            model.saveAdjustDirect()

            assertEquals(
                listOf(4),
                api.updatedTemplates
                    .last()
                    .second.weekdays,
            )
            assertEquals(1, reloads)
        }

    @Test
    fun aUnitOnlyEditPatchesThePlan() =
        runTest {
            model.openUnit(plan("p1", "2026-12-09"), CalendarDate("2026-12-09"), editing)
            model.editUnit { it.sets(0, 1) }

            model.saveUnit()

            assertEquals("p1", api.editedPlans.last().first)
            assertEquals(
                2,
                api.editedPlans
                    .last()
                    .second
                    .first()
                    .sets.size,
            )
            assertEquals(1, reloads)
            assertNull(model.state.value.unit)
        }

    @Test
    fun aWeekScopePreviewsTheSeriesWithWeekStartThenApplies() =
        runTest {
            val program = plan("p1", "2026-12-09", programRunId = "r1")
            model.openUnit(program, CalendarDate("2026-12-09"), editing)
            model.editUnit { it.sets(0, 1) }
            model.chooseScope(EditScope.Week)

            model.saveUnit()
            assertEquals(CalendarDate("2026-12-07"), api.previewRequests.last().weekStart)
            assertTrue(api.editedPlans.isEmpty())

            model.applyUnitSeries()
            assertEquals(1, reloads)
        }

    @Test
    fun aWeekScopeIsNotOfferedWithoutTheCapability() =
        runTest {
            val unit = plan("p1", "2026-12-09", programRunId = "r1")
            model.openUnit(unit, CalendarDate("2026-12-09"), editing.copy(weekScope = false))

            assertEquals(
                listOf(EditScope.Unit, EditScope.ProgramPosition),
                model.state.value.unit
                    ?.scopes,
            )
        }
}
