package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.data.DeletePlanPayload
import dev.stammkneipe.makarra.data.DeleteSessionPayload
import dev.stammkneipe.makarra.data.OutboxFlusher
import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateWrite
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
import kotlin.test.assertNotNull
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
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, clock)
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
    fun loadOfADisplayedWeekKeepsAPlanBeyondSixDays() =
        runTest {
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, TestClock())
            api.plansReply = { listOf(plan("far", "2026-12-24")) }

            model.load(PlanRange(CalendarDate("2026-12-21"), CalendarDate("2026-12-27")))

            assertEquals("plans 2026-12-21 2026-12-27", api.calls.first())
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans)
            assertEquals(listOf("far"), plans.value.map { it.id })
            assertEquals(PlanRange(CalendarDate("2026-12-21"), CalendarDate("2026-12-27")), model.state.value.range)
        }

    @Test
    fun theMirrorOfTheDisplayedWeekSurvivesAnOfflineLoad() =
        runTest {
            // A past week the server cannot refresh: the mirror of exactly that week stays visible.
            val mirror =
                object : PlanningMirror {
                    override suspend fun refreshPlans(
                        from: CalendarDate,
                        to: CalendarDate,
                    ): Unit = throw ApiFailure.Network(IOException("offline"))

                    override suspend fun plans(): List<Plan> = listOf(plan("past", "2026-11-30"))

                    override suspend fun refreshTemplates() = Unit

                    override suspend fun templates() = emptyList<Template>()
                }
            val model = PlanListViewModel(api, mirror, planningQueue(MemoryOutbox()) {}, TestClock())

            model.load(PlanRange(CalendarDate("2026-11-30"), CalendarDate("2026-12-06")))

            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans)
            assertEquals(listOf("past"), plans.value.map { it.id })
            assertTrue(model.state.value.offline)
        }

    @Test
    fun skipSendsSkippedAndDeleteCallsDeletePlan() =
        runTest {
            api.plansReply = { listOf(plan("p1", "2026-12-08"), plan("p2", "2026-12-09")) }
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, TestClock())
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
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, TestClock())
            model.load()
            val routine = assertIs<Load.Ready<List<Template>>>(model.state.value.templates)

            model.setPaused(routine.value.single(), paused = true)

            val (id, write) = api.updatedTemplates.single()
            assertEquals("t1", id)
            assertTrue(write.paused)
            assertEquals(listOf(1, 4), write.weekdays)
        }

    @Test
    fun offlineSkipDeleteAndPauseAreQueuedShownAfterARestartAndReplayed() =
        runTest {
            api.plansReply = { listOf(plan("p1", "2026-12-08"), plan("p2", "2026-12-08")) }
            api.templatesReply = { listOf(template("t1", "Beine", weekdays = listOf(1, 4))) }
            val outbox = MemoryOutbox()
            val offlineFailure = ApiFailure.Network(IOException("offline"))
            val failing =
                object : MakarraApi by api {
                    override suspend fun updatePlanStatus(
                        id: String,
                        status: PlanStatus,
                        sessionId: String?,
                        swappedExerciseIds: List<String>,
                    ) = throw offlineFailure

                    override suspend fun deletePlan(id: String) = throw offlineFailure

                    override suspend fun updateTemplate(
                        id: String,
                        body: TemplateWrite,
                    ) = throw offlineFailure
                }
            val mirror = PlanningFakeMirror(failing)
            val model = PlanListViewModel(failing, mirror, planningQueue(outbox) {}, TestClock())
            model.load()
            val routine = assertIs<Load.Ready<List<Template>>>(model.state.value.templates).value.single()

            model.skip("p1")
            model.delete("p2")
            model.setPaused(routine, paused = true)

            assertNull(model.state.value.failure)
            assertEquals(
                listOf(OutboxKind.PatchPlan, OutboxKind.DeletePlan, OutboxKind.PatchTemplate),
                outbox.entries.map { it.kind },
            )
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value
            assertEquals(listOf("p1"), plans.map { it.id })
            assertEquals(PlanStatus.Skipped, plans.single().status)
            assertTrue(assertIs<Load.Ready<List<Template>>>(model.state.value.templates).value.single().paused)

            // A restart reads the same durable queue over the offline mirror.
            api.plansReply = { throw offlineFailure }
            api.templatesReply = { throw offlineFailure }
            val restarted = PlanListViewModel(failing, mirror, planningQueue(outbox) {}, TestClock())
            restarted.load()

            val restartedPlans = assertIs<Load.Ready<List<Plan>>>(restarted.state.value.plans).value
            assertEquals(listOf("p1"), restartedPlans.map { it.id })
            assertEquals(PlanStatus.Skipped, restartedPlans.single().status)
            assertTrue(assertIs<Load.Ready<List<Template>>>(restarted.state.value.templates).value.single().paused)
            assertEquals(3, outbox.entries.size)

            // Reconnect: the next load flushes the queue, then reads the server's rows.
            api.plansReply = { listOf(plan("p1", "2026-12-08", PlanStatus.Skipped)) }
            api.templatesReply = { listOf(template("t1", "Beine", paused = true, weekdays = listOf(1, 4))) }
            val online =
                PlanListViewModel(
                    api,
                    mirror,
                    planningQueue(outbox) { OutboxFlusher(outbox, api) {}.flush() },
                    TestClock(),
                )
            online.load()

            assertEquals(emptyList(), outbox.entries)
            assertEquals(listOf("p1" to PlanStatus.Skipped), api.statusPatches)
            assertTrue("deletePlan p2" in api.calls)
            assertTrue(
                api.updatedTemplates
                    .single()
                    .second.paused,
            )
        }

    @Test
    fun aRefusedSkipShowsTheFailureAndQueuesNothing() =
        runTest {
            api.plansReply = { listOf(plan("p1", "2026-12-08")) }
            val outbox = MemoryOutbox()
            val refusing =
                object : MakarraApi by api {
                    override suspend fun updatePlanStatus(
                        id: String,
                        status: PlanStatus,
                        sessionId: String?,
                        swappedExerciseIds: List<String>,
                    ) = throw conflict("Already done.", "conflict")
                }
            val model = PlanListViewModel(refusing, PlanningFakeMirror(refusing), planningQueue(outbox) {}, TestClock())
            model.load()

            model.skip("p1")

            assertIs<ApiFailure.Conflict>(model.state.value.failure)
            assertTrue(outbox.entries.isEmpty())
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value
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
            val list = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, TestClock())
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
            val model =
                PlanListViewModel(
                    api,
                    mirror,
                    planningQueue(MemoryOutbox()) {},
                    TestClock(Instant.parse("2026-12-09T08:00:00Z")),
                )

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
            val model =
                PlanListViewModel(
                    api,
                    mirror,
                    planningQueue(MemoryOutbox()) {},
                    TestClock(Instant.parse("2026-12-09T08:00:00Z")),
                )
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
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(MemoryOutbox()) {}, TestClock())

            model.load()

            assertIs<Load.Failed>(model.state.value.plans)
            assertFalse(model.state.value.offline)
        }

    @Test
    fun perSetEditingChangesOnlyThatSet() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bench"))

        model.changeSetTarget(0, 1, 2)
        assertEquals(
            listOf(10, 12, 10),
            model.state.value.exercises
                .single()
                .sets
                .map { it.reps },
        )

        model.changeSetWeight(0, 2, 1)
        assertEquals(
            listOf(null, null, 1.0),
            model.state.value.exercises
                .single()
                .sets
                .map { it.weightKg },
        )

        model.addSet(0)
        assertEquals(
            4,
            model.state.value.exercises
                .single()
                .sets.size,
        )
        model.removeSet(0, 0)
        assertEquals(
            listOf(12, 10, 10),
            model.state.value.exercises
                .single()
                .sets
                .map { it.reps },
        )
        // The last work set cannot be removed.
        model.removeSet(0, 0)
        model.removeSet(0, 0)
        model.removeSet(0, 0)
        assertEquals(
            1,
            model.state.value.exercises
                .single()
                .sets.size,
        )
    }

    @Test
    fun warmupSetsAreAddedEditedAndRemovedPerSet() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bench"))

        model.addSet(0, warmup = true)
        model.addSet(0, warmup = true)
        var current =
            model.state.value.exercises
                .single()
        assertEquals(2, current.warmupSets.size)
        assertTrue(current.warmupSets.all { it.warmup })
        assertTrue(current.canWarmup)

        model.changeSetTarget(0, 0, -3, warmup = true)
        model.changeSetWeight(0, 1, 1, warmup = true)
        current =
            model.state.value.exercises
                .single()
        assertEquals(listOf(7, 10), current.warmupSets.map { it.reps })
        assertEquals(listOf(null, 1.0), current.warmupSets.map { it.weightKg })
        // Warm-up edits never touch the work sets.
        assertEquals(listOf(10, 10, 10), current.sets.map { it.reps })

        model.removeSet(0, 0, warmup = true)
        assertEquals(
            1,
            model.state.value.exercises
                .single()
                .warmupSets.size,
        )
    }

    @Test
    fun aTimedExerciseGetsNoWarmups() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bench"))
        model.edit { state ->
            state.copy(
                exercises = state.exercises.map { e -> e.copy(sets = e.sets.map { it.copy(durationS = 60) }) },
            )
        }

        model.addSet(0, warmup = true)

        val current =
            model.state.value.exercises
                .single()
        assertTrue(current.warmupSets.isEmpty())
        assertFalse(current.canWarmup)
    }

    @Test
    fun supersetLinksWithNextAndUnlinks() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        model.addExercise(exercise("bench"))
        model.addExercise(exercise("row"))

        model.linkWithNext(0)
        var numbers =
            model.state.value.exercises
                .map { it.superset }
        assertEquals(1, numbers.distinct().size)
        assertEquals(numbers[0], numbers[1])
        assertNotNull(numbers[0])

        model.unlink(0)
        numbers =
            model.state.value.exercises
                .map { it.superset }
        assertEquals(listOf(null, null), numbers)

        // The last exercise has nothing to link with.
        model.linkWithNext(1)
        assertEquals(
            listOf(null, null),
            model.state.value.exercises
                .map { it.superset },
        )
    }

    @Test
    fun aSupersetOverFourIsRefused() {
        val model = TemplateEditorViewModel(TemplateEditorState.create(), api)
        repeat(5) { model.addExercise(exercise("e$it")) }

        model.linkWithNext(0)
        model.linkWithNext(1)
        model.linkWithNext(2)
        // Four linked; linking the fifth would join a run over the server's cap and is refused.
        model.linkWithNext(3)
        assertEquals(
            4,
            model.state.value.exercises
                .count { it.superset != null },
        )
        assertEquals(
            listOf(1, 1, 1, 1, null),
            model.state.value.exercises
                .map { it.superset },
        )
    }

    @Test
    fun exerciseCountIsHiddenWhenAPlanHasNoExercises() {
        assertEquals(1, plan("p1", "2026-12-09").exerciseCountOrNull())
        assertNull(plan("p0", "2026-12-09").copy(exercises = emptyList()).exerciseCountOrNull())
    }

    @Test
    fun aNewerOnlinePauseIsNotRevertedByAnOlderQueuedSnapshot() =
        runTest {
            val outbox = MemoryOutbox()
            val api = PlanningFakeApi()
            var blocked = true
            val gated =
                object : MakarraApi by api {
                    override suspend fun deleteSession(id: String) {
                        if (blocked) throw ApiFailure.Network(IOException("offline"))
                    }
                }
            var t1Paused = false
            var t2Paused = false
            api.templatesReply = {
                listOf(
                    template("t1", "Beine", paused = t1Paused, weekdays = listOf(1)),
                    template("t2", "Push", paused = t2Paused, weekdays = listOf(2)),
                )
            }
            api.updateTemplateReply = { id, write ->
                when (id) {
                    "t1" -> t1Paused = write.paused
                    "t2" -> t2Paused = write.paused
                }
                template(id, write.title, paused = write.paused, weekdays = write.weekdays)
            }
            val flusher = OutboxFlusher(outbox, gated) {}
            outbox.enqueue(
                queued(
                    "1",
                    OutboxKind.DeleteSession,
                    encodeOutboxPayload(DeleteSessionPayload.serializer(), DeleteSessionPayload("s0")),
                    1,
                ),
            )
            outbox.enqueue(queuedPause("2", template("t1", "Beine", weekdays = listOf(1)), 2))
            outbox.enqueue(queuedPause("3", template("t2", "Push", weekdays = listOf(2)), 3))
            val model =
                PlanListViewModel(
                    gated,
                    PlanningFakeMirror(gated),
                    planningQueue(outbox) { flusher.flush() },
                    TestClock(),
                )
            model.load()
            val shown =
                assertIs<Load.Ready<List<Template>>>(model.state.value.templates)
                    .value
                    .first { it.id == "t1" }
            assertTrue(shown.paused)

            // The user resumes the routine online while the older pause snapshot is still queued.
            model.setPaused(shown, paused = false)
            assertFalse(t1Paused)

            blocked = false
            flusher.flush()
            model.load()

            val saved = assertIs<Load.Ready<List<Template>>>(model.state.value.templates).value
            assertFalse(saved.first { it.id == "t1" }.paused, "the newer online resume must win")
            assertTrue(saved.first { it.id == "t2" }.paused, "the unrelated queued pause stays")
        }

    @Test
    fun aSuccessfulFlushDoesNotResurrectADeletedPlanWhenTheRefreshFails() =
        runTest {
            val outbox = MemoryOutbox()
            val api = PlanningFakeApi()
            api.plansReply = { throw ApiFailure.Network(IOException("offline")) }
            val mirror =
                PlanningFakeMirror(api).apply {
                    plans = listOf(plan("p1", "2026-12-08"), plan("p2", "2026-12-08"))
                }
            outbox.enqueue(
                queued(
                    "1",
                    OutboxKind.DeletePlan,
                    encodeOutboxPayload(DeletePlanPayload.serializer(), DeletePlanPayload("p2")),
                    1,
                ),
            )
            val flusher = OutboxFlusher(outbox, api) {}
            val model =
                PlanListViewModel(api, mirror, planningQueue(outbox) { flusher.flush() }, TestClock())

            model.load()

            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value
            assertEquals(listOf("p1"), plans.map { it.id })
        }

    @Test
    fun aParkedDeleteIsNotShownAsAppliedWhenTheRefreshFails() =
        runTest {
            val outbox = MemoryOutbox()
            val api = PlanningFakeApi()
            api.plansReply = { throw ApiFailure.Network(IOException("offline")) }
            val mirror =
                PlanningFakeMirror(api).apply {
                    plans = listOf(plan("p1", "2026-12-08"), plan("p2", "2026-12-08"))
                }
            val refused =
                object : MakarraApi by api {
                    override suspend fun deletePlan(id: String) =
                        throw ApiFailure.Forbidden(ErrorBody(ErrorCode.Forbidden, "nope", details = null))
                }
            outbox.enqueue(
                queued(
                    "1",
                    OutboxKind.DeletePlan,
                    encodeOutboxPayload(DeletePlanPayload.serializer(), DeletePlanPayload("p2")),
                    1,
                ),
            )
            val flusher = OutboxFlusher(outbox, refused) {}
            val model =
                PlanListViewModel(refused, mirror, planningQueue(outbox) { flusher.flush() }, TestClock())

            model.load()

            assertEquals(1, outbox.parked().size)
            val plans = assertIs<Load.Ready<List<Plan>>>(model.state.value.plans).value
            assertEquals(listOf("p1", "p2"), plans.map { it.id })
        }

    @Test
    fun aStaleSkipDoesNotCancelAQueuedDelete() =
        runTest {
            val outbox = MemoryOutbox()
            val api = PlanningFakeApi()
            api.plansReply = { listOf(plan("p1", "2026-12-08")) }
            val model =
                PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(outbox) {}, TestClock())
            model.load()
            outbox.enqueue(
                queued(
                    "1",
                    OutboxKind.DeletePlan,
                    encodeOutboxPayload(DeletePlanPayload.serializer(), DeletePlanPayload("p1")),
                    1,
                ),
            )

            model.skip("p1")

            assertTrue(
                outbox.pending().any { it.kind == OutboxKind.DeletePlan },
                "a stale card's skip must not cancel the queued delete",
            )
        }

    private fun queuedPause(
        id: String,
        template: Template,
        seconds: Long,
    ): OutboxEntry {
        val write = template.toWrite().copy(paused = true)
        val payload = PatchTemplatePayload.of(template.id, write)
        return queued(
            id,
            OutboxKind.PatchTemplate,
            encodeOutboxPayload(PatchTemplatePayload.serializer(), payload),
            seconds,
        )
    }

    private fun queued(
        id: String,
        kind: OutboxKind,
        payloadJson: String,
        seconds: Long,
    ) = OutboxEntry(
        LocalId(id),
        kind,
        payloadJson,
        Instant.parse("2026-12-08T18:00:00Z").plusSeconds(seconds),
        attempts = 0,
    )
}
