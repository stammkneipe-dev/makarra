package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CardioInterval
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class MirrorRepositoryTest {
    private val db = inMemoryDatabase()
    private val api = FakeApi()
    private val mirror = MirrorRepository(db, api, locale = { "de" })

    @After
    fun close() = db.close()

    @Test
    fun emptyMirrorReadsEmpty() =
        runTest {
            assertEquals(emptyList(), mirror.exercises())
            assertNull(mirror.profile())
        }

    @Test
    fun refreshReplacesExercisesInServerOrderAndKeepsTheDraft() =
        runTest {
            val drafts = RoomDraftStore(db)
            val draft = openDraft()
            drafts.save(draft)
            api.exercisesReply = { listOf(Rows.exercise("squat"), Rows.exercise("bench")) }
            mirror.refreshExercises()

            val second = listOf(Rows.exercise("row"), Rows.exercise("bench", name = "Incline Bench"))
            api.exercisesReply = { second }
            mirror.refreshExercises()

            assertEquals(second, mirror.exercises())
            assertEquals(draft, drafts.load())
            assertEquals(listOf("de", "de"), api.locales)
        }

    @Test
    fun refreshKeepsTheOutbox() =
        runTest {
            val outbox = RoomOutbox(db)
            val entry = OutboxEntry(LocalId("o1"), OutboxKind.DeleteSession, """{"id":"s9"}""", Instant.EPOCH, 0)
            outbox.enqueue(entry)
            api.exercisesReply = { listOf(Rows.exercise("squat")) }

            mirror.refreshExercises()

            assertEquals(listOf(entry), outbox.pending())
        }

    @Test
    fun failedGetLeavesThePreviousRows() =
        runTest {
            api.profileReply = { Rows.profile("Henry") }
            api.templatesReply = { listOf(Rows.template("t1")) }
            mirror.refreshProfile()
            mirror.refreshTemplates()
            api.profileReply = { throw ApiFailure.Network(IOException("offline")) }
            api.templatesReply = { throw ApiFailure.Unavailable(retryAfterSeconds = 30) }

            assertFailsWith<ApiFailure.Network> { mirror.refreshProfile() }
            assertFailsWith<ApiFailure.Unavailable> { mirror.refreshTemplates() }

            assertEquals(Rows.profile("Henry"), mirror.profile())
            assertEquals(listOf(Rows.template("t1")), mirror.templates())
        }

    @Test
    fun endurancePlansRefreshAsksForTheRangeAndReplaces() =
        runTest {
            api.endurancePlansReply = { listOf(Rows.endurancePlan("e1")) }
            mirror.refreshEndurance(CalendarDate("2026-12-08"), CalendarDate("2026-12-14"))
            api.endurancePlansReply = { listOf(Rows.endurancePlan("e2")) }

            mirror.refreshEndurance(CalendarDate("2026-12-15"), CalendarDate("2026-12-21"))

            assertEquals(listOf(Rows.endurancePlan("e2")), mirror.endurancePlans())
            assertEquals(
                listOf("endurancePlans 2026-12-08..2026-12-14", "endurancePlans 2026-12-15..2026-12-21"),
                api.calls,
            )
        }

    @Test
    fun refreshToAnEmptyListEmptiesTheTable() =
        runTest {
            api.bodyweightReply = { listOf(Rows.bodyweight("w1")) }
            mirror.refreshBodyweight()
            api.bodyweightReply = { emptyList() }

            mirror.refreshBodyweight()

            assertEquals(emptyList(), mirror.bodyweight())
        }

    @Test
    fun sessionsOfEveryTypeRoundTripThroughTheMirror() =
        runTest {
            api.sessionsReply = { Rows.sessions }

            mirror.refreshSessions()

            assertEquals(Rows.sessions, mirror.sessions())
            assertEquals(listOf("sessions type=null includeSwim=true limit=100 before=null"), api.calls)
        }

    @Test
    fun plansRefreshAsksForTheRangeAndReplaces() =
        runTest {
            api.plansReply = { listOf(Rows.plan("p1"), Rows.plan("p2")) }
            mirror.refreshPlans(CalendarDate("2026-12-01"), CalendarDate("2026-12-07"))
            api.plansReply = { listOf(Rows.plan("p3")) }

            mirror.refreshPlans(CalendarDate("2026-12-08"), CalendarDate("2026-12-14"))

            assertEquals(listOf(Rows.plan("p3")), mirror.plans())
            assertEquals(listOf("plans 2026-12-01..2026-12-07", "plans 2026-12-08..2026-12-14"), api.calls)
        }

    @Test
    fun profileRefreshReplacesTheOneRow() =
        runTest {
            api.profileReply = { Rows.profile("Henry") }
            mirror.refreshProfile()
            api.profileReply = { Rows.profile("Henry S.") }

            mirror.refreshProfile()

            assertEquals(Rows.profile("Henry S."), mirror.profile())
        }

    private fun openDraft() =
        WorkoutDraft(
            clientRequestId = "app-open",
            planId = null,
            title = "Cardio",
            performedOn = CalendarDate("2026-12-08"),
            exercises =
                listOf(
                    DraftExercise(
                        id = LocalId("e"),
                        exerciseId = "rower",
                        name = "Rower",
                        kind = ExerciseKind.Cardio,
                        measure = ExerciseMeasure.Reps,
                        notes = null,
                        sets =
                            listOf(
                                DraftSet(
                                    LocalId("s"),
                                    0,
                                    null,
                                    60,
                                    true,
                                    CardioInterval(300, 5, null),
                                    false,
                                    null,
                                ),
                            ),
                        superset = null,
                    ),
                ),
            rest = RestState.Idle,
            startedAt = Instant.parse("2026-12-08T18:00:00Z"),
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )
}
