package dev.stammkneipe.makarra.ui.tracking

import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.data.DeleteSessionPayload
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.ui.planning.Load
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #162 acceptance on the ViewModels with a fake API. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class HistoryBikeSwimTest {
    private val h = Harness()
    private val today = CalendarDate("2026-12-08")

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun bikeRetryAfterNetworkErrorReusesTheSameClientRequestId() =
        runTest {
            val model = BikeViewModel(h.api, today, h.mirror::refreshSessions)
            h.api.bikeReply = { throw offline() }
            model.edit { it.copy(minutes = "60", km = "21,5") }

            model.submit()
            assertIs<FormStatus.Failed>(model.state.value.status)
            h.api.bikeReply = { Idempotent(bike("b1", it.durationMin), replayed = true) }
            model.submit()

            assertEquals(2, h.api.bikes.size)
            assertEquals(h.api.bikes[0].clientRequestId, h.api.bikes[1].clientRequestId)
            assertTrue(
                h.api.bikes[0]
                    .clientRequestId
                    .startsWith("app-"),
            )
            assertEquals(21.5, h.api.bikes[1].distanceKm)
            // A replay is success: the sheet closes and the mirror is refreshed.
            assertEquals(FormStatus.Saved, model.state.value.status)
            assertEquals(1, h.mirror.refreshes)
        }

    @Test
    fun twoSheetsGetTwoIds() {
        val first = BikeViewModel(h.api, today).state.value.requestId
        val second = BikeViewModel(h.api, today).state.value.requestId
        assertTrue(first != second)
    }

    @Test
    fun invalidMinutesNeverHitTheApi() =
        runTest {
            listOf("0", "601", "", "abc", "-5", "12.5").forEach { minutes ->
                val bike = BikeViewModel(h.api, today)
                bike.edit { it.copy(minutes = minutes) }
                bike.submit()
                assertEquals(FormStatus.Invalid(R.string.tracking_invalid_minutes), bike.state.value.status)
                val swim = SwimViewModel(h.api, today)
                swim.edit { it.copy(minutes = minutes) }
                swim.submit()
                assertIs<FormStatus.Invalid>(swim.state.value.status)
            }
            assertEquals(emptyList(), h.api.calls)
        }

    @Test
    fun minutesAtTheBoundsAreSent() {
        assertEquals(1, minutes("1"))
        assertEquals(600, minutes("600"))
        assertNull(minutes("601"))
        assertNull(minutes("0"))
    }

    @Test
    fun swimPoolIs25Or50OrNullNeverZero() =
        runTest {
            SwimPool.entries.forEach { pool ->
                val model = SwimViewModel(h.api, today)
                model.edit { it.copy(minutes = "40", meters = "1500", pool = pool) }
                model.submit()
            }
            assertEquals(listOf(25, 50, null), h.api.swims.map { it.poolLengthM })
            assertTrue(h.api.swims.none { it.poolLengthM == 0 })
            val json = MakarraJson.encodeToString(NewSwimSession.serializer(), h.api.swims[2])
            assertTrue(json.contains(""""pool_length_m":null"""), json)
        }

    @Test
    fun badOptionalFieldsDoNotPost() =
        runTest {
            val model = BikeViewModel(h.api, today)
            model.edit { it.copy(km = "501") }
            model.submit()
            assertIs<FormStatus.Invalid>(model.state.value.status)
            model.edit { it.copy(km = "", kcal = "x") }
            model.submit()
            assertIs<FormStatus.Invalid>(model.state.value.status)
            assertEquals(emptyList(), h.api.calls)
        }

    @Test
    fun historyAsksForEveryTypeWithSwimsAndTheSwimChipKeepsIncludeSwim() =
        runTest {
            h.api.sessionsReply = { listOf(Session.Bike(bike("b1")), Session.Swim(swim("s1"))) }
            val model = HistoryViewModel(h.deps)

            model.load()
            model.select(WorkoutType.Swim)
            model.select(WorkoutType.Strength)
            model.select(WorkoutType.Bike)

            assertEquals(
                listOf(
                    "sessions type=null includeSwim=true limit=50 before=null",
                    "sessions type=Swim includeSwim=true limit=50 before=null",
                    "sessions type=Strength includeSwim=true limit=50 before=null",
                    "sessions type=Bike includeSwim=true limit=50 before=null",
                ),
                h.api.calls,
            )
        }

    @Test
    fun historyOfflineShowsTheMirrorFilteredByTheChip() =
        runTest {
            h.mirror.sessions = listOf(Session.Bike(bike("b1")), Session.Swim(swim("s1")))
            h.api.sessionsReply = { throw offline() }
            val model = HistoryViewModel(h.deps, WorkoutType.Swim)

            model.load()

            val rows = assertIs<Load.Ready<List<Session>>>(model.state.value.sessions).value
            assertEquals(listOf("s1"), rows.map { it.id })
            assertTrue(model.state.value.offline)
        }

    @Test
    fun deleteCallsDeleteSessionAndOfflineQueuesIt() =
        runTest {
            h.api.sessionsReply = { listOf(Session.Bike(bike("b1")), Session.Bike(bike("b2"))) }
            val model = HistoryViewModel(h.deps)
            model.load()

            model.remove(Session.Bike(bike("b1")))
            assertTrue("deleteSession b1" in h.api.calls)

            h.api.deleteSessionReply = { throw offline() }
            model.remove(Session.Bike(bike("b2")))

            val queued = h.outbox.entries.single()
            assertEquals(OutboxKind.DeleteSession, queued.kind)
            assertEquals("b2", MakarraJson.decodeFromString(DeleteSessionPayload.serializer(), queued.payloadJson).id)
            assertEquals(emptyList(), assertIs<Load.Ready<List<Session>>>(model.state.value.sessions).value)

            // The next read hides the queued delete even if the server still lists it.
            model.load()
            val rows = assertIs<Load.Ready<List<Session>>>(model.state.value.sessions).value
            assertEquals(listOf("b1"), rows.map { it.id })
        }

    @Test
    fun aDeleteTheServerRefusesIsShownNotQueued() =
        runTest {
            h.api.deleteSessionReply = { throw conflict("x", null) }
            val model = HistoryViewModel(h.deps)
            model.remove(Session.Bike(bike("b1")))
            assertIs<ApiFailure.Conflict>(model.state.value.failure)
            assertEquals(emptyList(), h.outbox.entries)
        }
}
