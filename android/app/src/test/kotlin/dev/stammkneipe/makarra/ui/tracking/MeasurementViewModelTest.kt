package dev.stammkneipe.makarra.ui.tracking

import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.NewMeasurement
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

/** #287 acceptance on [MeasurementViewModel] with the in-memory measurement API. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class MeasurementViewModelTest {
    private val h = Harness()
    private val today = CalendarDate("2026-12-08")

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model() = MeasurementViewModel(h.measurements, { today }, {})

    @Test
    fun loadFillsTheListAndTheTrend() =
        runTest {
            val row = newMeasurement("m1", NewMeasurement(today, "waist", 84.5, null))
            h.measurements.entriesReply = { listOf(row) }
            val model = model()

            model.load()

            val state = model.state.value
            assertEquals(Load.Ready(listOf(row)), state.entries)
            assertEquals("waist", state.trend?.kind)
        }

    @Test
    fun selectKindAsksTheNewKind() =
        runTest {
            val model = model()

            model.selectKind("chest")

            assertEquals("chest", model.state.value.kind)
            assertEquals(
                "chest",
                model.state.value.trend
                    ?.kind,
            )
        }

    @Test
    fun submitRejectsOutOfRangeWithoutACall() =
        runTest {
            val model = model()
            model.open(null)
            model.change { it.copy(value = "0") }

            model.submit()

            assertEquals(emptyList(), h.measurements.calls)
            assertIs<FormStatus.Invalid>(
                model.state.value.sheet
                    ?.status,
            )
        }

    @Test
    fun submitAcceptsACommaAndCloses() =
        runTest {
            val model = model()
            model.open(null)
            model.change { it.copy(value = "84,5") }

            model.submit()

            assertEquals("createMeasurement", h.measurements.calls.first())
            assertEquals(
                84.5,
                h.measurements.created
                    .single()
                    .valueCm,
            )
            assertNull(model.state.value.sheet)
        }

    @Test
    fun conflictKeepsTheSheetWithTheTakenHint() =
        runTest {
            h.measurements.createReply = { throw conflict("measured_on_taken", "m-old") }
            val model = model()
            model.open(null)
            model.change { it.copy(value = "84") }

            model.submit()

            assertEquals(
                FormStatus.Invalid(R.string.measurement_taken),
                model.state.value.sheet
                    ?.status,
            )
        }
}
