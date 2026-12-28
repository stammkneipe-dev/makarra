package dev.stammkneipe.makarra.ui.tracking

import dev.stammkneipe.makarra.data.DeleteSetPayload
import dev.stammkneipe.makarra.data.PatchSetPayload
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Cleared
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionChange
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.SetPatch
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The history editor, iOS `WorkoutEditor`: one write at a time, changed fields only, outbox offline. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class WorkoutEditorViewModelTest {
    @Test
    fun historyWeightAcceptsLocalizedDigitsAndBlankBodyweight() {
        assertEquals(62.5, weightInput("٦٢٫٥"))
        assertEquals(62.5, weightInput("62,5"))
        assertEquals(0.0, weightInput(""))
        assertNull(weightInput("500.01"))
    }

    private val h = Harness()

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private suspend fun editor(session: StrengthSession = workout()): WorkoutEditorViewModel {
        h.api.stored = session
        val model = WorkoutEditorViewModel(h.deps, session.id)
        model.load()
        return model
    }

    @Test
    fun aRepsTapSendsOnlyTheRepsAndTheDetailShowsWhatTheServerStored() =
        runTest {
            val model = editor()
            model.stepReps("t1", 1)

            assertEquals(listOf("t1" to SetPatch(reps = 9)), h.api.setPatches)
            assertEquals(9, firstSet(model).reps)
            assertTrue(model.state.value.changed)
            assertFalse(model.state.value.saving)
        }

    @Test
    fun editsWhileAWriteIsOpenWaitAndReadTheLatestStoredSet() =
        runTest {
            val model = editor()
            val gate = CompletableDeferred<Unit>()
            h.api.duringEdit = { gate.await() }
            model.setWeight("t1", 82.5)
            // Queued behind the open weight write: built from the stored set when its turn comes.
            model.stepReps("t1", 1)
            model.stepReps("t1", 1)
            assertTrue(model.state.value.saving)
            assertEquals(emptyList(), h.api.setPatches)
            h.api.duringEdit = {}
            gate.complete(Unit)

            assertEquals(
                listOf("t1" to SetPatch(weightKg = 82.5), "t1" to SetPatch(reps = 9), "t1" to SetPatch(reps = 10)),
                h.api.setPatches,
            )
            assertEquals(10, firstSet(model).reps)
            assertEquals(82.5, firstSet(model).weightKg)
            assertFalse(model.state.value.saving)
        }

    @Test
    fun anUnchangedValueSendsNothing() =
        runTest {
            val model = editor()
            model.setWeight("t1", 80.0)
            model.setType("t1", SetType.Normal)
            model.stepReps("t1", -100)
            model.stepReps("t1", -100)

            assertEquals(listOf("t1" to SetPatch(reps = 1)), h.api.setPatches)
        }

    @Test
    fun ratingAndRoleArePatchedOnTheirOwn() =
        runTest {
            val model = editor()
            model.stepRpe("t1", 1)
            model.toggleWarmup("t1")

            assertEquals(
                listOf("t1" to SetPatch(rpe = Cleared(1.0)), "t1" to SetPatch(warmup = true)),
                h.api.setPatches,
            )
            val entry =
                h.api.stored
                    ?.exercises
                    ?.first()
            assertEquals(listOf("t1"), entry?.warmupSets?.map { it.id })
            assertEquals(listOf("t2"), entry?.sets?.map { it.id })
        }

    @Test
    fun rpeRunsInHalfStepsFromOne() =
        runTest {
            val model = editor()
            model.stepRpe("t1", 1)
            model.stepRpe("t1", 1)

            assertEquals(
                listOf("t1" to SetPatch(rpe = Cleared(1.0)), "t1" to SetPatch(rpe = Cleared(1.5))),
                h.api.setPatches,
            )
        }

    @Test
    fun aRpeAtOneStepsDownToUnset() =
        runTest {
            val one =
                workout().let { session ->
                    session.copy(
                        exercises =
                            session.exercises.map { entry ->
                                entry.copy(
                                    sets = entry.sets.map { set -> if (set.id == "t1") set.copy(rpe = 1.0) else set },
                                )
                            },
                    )
                }
            val model = editor(one)
            model.stepRpe("t1", -1)

            assertEquals(listOf("t1" to SetPatch(rpe = Cleared<Double?>(null))), h.api.setPatches)
        }

    @Test
    fun offlineAPatchIsQueuedShownAndLaterEditsQueueBehindIt() =
        runTest {
            val model = editor()
            h.api.editReply = { throw offline() }
            model.setWeight("t1", 85.0)
            model.deleteSet("t2")

            val kinds = h.outbox.entries.map { it.kind }
            assertEquals(listOf(OutboxKind.PatchSet, OutboxKind.DeleteSet), kinds)
            val patch = MakarraJson.decodeFromString(PatchSetPayload.serializer(), h.outbox.entries[0].payloadJson)
            assertEquals(PatchSetPayload("s1", "t1", SetPatch(weightKg = 85.0)), patch)
            val delete = MakarraJson.decodeFromString(DeleteSetPayload.serializer(), h.outbox.entries[1].payloadJson)
            assertEquals(DeleteSetPayload("s1", "t2"), delete)
            assertEquals(85.0, firstSet(model).weightKg)
            assertEquals(
                listOf("t1"),
                model.state.value.strength
                    ?.exercises
                    ?.first()
                    ?.sets
                    ?.map { it.id },
            )
            assertTrue(model.state.value.queued)
            assertNull(model.state.value.failure)

            // The delete found the patch queued and flushed first. Back online the same holds: a direct write
            // would overtake the queue, so while rows remain the editor keeps queueing in order.
            h.api.editReply = {}
            model.stepReps("t1", 1)
            assertEquals(2, h.flushes)
            assertEquals(
                OutboxKind.PatchSet,
                h.outbox.entries
                    .last()
                    .kind,
            )
        }

    @Test
    fun offlineAnAddNeedsTheServerAndSaysSo() =
        runTest {
            val model = editor()
            h.api.editReply = { throw offline() }
            model.addSet("e1")

            assertTrue(h.outbox.entries.isEmpty())
            assertTrue(model.state.value.failure != null)
        }

    @Test
    fun addSetCopiesTheLastWorkSetAndAWarmupStartsAtTheBar() =
        runTest {
            val model = editor()
            model.addSet("e1")
            model.addWarmup("e1")

            assertTrue(h.api.calls.contains("addSet e1 warmup=false reps=6 kg=82.5"), h.api.calls.toString())
            assertTrue(h.api.calls.contains("addSet e1 warmup=true reps=10 kg=20.0"), h.api.calls.toString())
            assertEquals(
                3,
                model.state.value.strength
                    ?.exercises
                    ?.first()
                    ?.sets
                    ?.size,
            )
        }

    @Test
    fun dateAndNotesArePatchedAndAFutureDayIsRefused() =
        runTest {
            val model = editor()
            model.setDate(CalendarDate("2026-12-31"))
            model.setNotes("  Push  ")
            model.setNotes("Push")
            model.setDate(CalendarDate("2026-12-06"))
            model.setNotes(" ")

            assertEquals(
                listOf(
                    SessionChange.Notes("Push"),
                    SessionChange.PerformedOn(CalendarDate("2026-12-06")),
                    SessionChange.Notes(null),
                ),
                h.api.sessionChanges,
            )
        }

    @Test
    fun moveAndLinkSendTheWholeOrderInOneRequest() =
        runTest {
            val model = editor()
            assertFalse(model.canMove("e1", ExerciseMove.Up))
            assertTrue(model.canMove("e2", ExerciseMove.Top))
            model.move("e2", ExerciseMove.Top)
            assertEquals(
                listOf("e2", "e1"),
                model.state.value.strength
                    ?.exercises
                    ?.map { it.id },
            )

            assertTrue(model.canLink("e2"))
            model.link("e2")
            assertEquals("A", model.letter("e2"))
            assertEquals("B", model.letter("e1"))
            model.unlink("e1")
            assertNull(model.letter("e2"))

            assertEquals(3, h.api.sessionChanges.size)
            assertTrue(h.api.sessionChanges.all { it is SessionChange.Order })
        }

    @Test
    fun aDeletedWorkoutClosesTheDetailAndOfflineTheDeleteIsQueued() =
        runTest {
            val model = editor()
            h.api.deleteSessionReply = { throw offline() }
            model.delete()

            assertTrue(model.state.value.deleted)
            assertEquals(
                OutboxKind.DeleteSession,
                h.outbox.entries
                    .single()
                    .kind,
            )
        }

    @Test
    fun aRideOpensReadOnly() =
        runTest {
            h.mirror.sessions = listOf(Session.Bike(bike("b1", 45)))
            h.api.editReply = { throw offline() }
            val model = WorkoutEditorViewModel(h.deps, "b1")
            model.load()

            assertEquals(
                "b1",
                model.state.value.session
                    ?.id,
            )
            model.stepReps("t1", 1)
            assertTrue(h.api.setPatches.isEmpty())
        }

    private fun firstSet(model: WorkoutEditorViewModel): SetEntry =
        model.state.value.strength
            ?.exercises
            ?.first()
            ?.sets
            ?.first() ?: throw AssertionError("no set")

    private fun workout(): StrengthSession =
        StrengthSession(
            id = "s1",
            performedOn = CalendarDate("2026-12-07"),
            notes = null,
            exercises =
                listOf(
                    entry("e1", "Bankdrücken", set("t1", 8, 80.0), set("t2", 6, 82.5)),
                    entry("e2", "Rudern", set("t3", 10, 60.0)),
                ),
            createdAt = "2026-12-07T10:00:00Z",
            updatedAt = "2026-12-07T10:00:00Z",
        )

    private fun entry(
        id: String,
        name: String,
        vararg sets: SetEntry,
    ) = SessionExercise(
        id = id,
        exerciseId = id,
        exerciseName = name,
        exerciseNameDe = name,
        exerciseDisplayName = name,
        exerciseMeasure = ExerciseMeasure.Reps,
        position = 1,
        notes = null,
        superset = null,
        warmupSets = emptyList(),
        sets = sets.toList(),
    )

    private fun set(
        id: String,
        reps: Int,
        kg: Double,
    ) = SetEntry(id, 1, reps, kg, null, null, null, false)
}
