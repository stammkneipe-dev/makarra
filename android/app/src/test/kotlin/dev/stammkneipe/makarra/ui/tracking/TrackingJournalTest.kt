package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.compose.rememberNavController
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewMeasurement
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class TrackingJournalTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = CalendarDate("2026-12-08")
    private val h = Harness()

    @Test
    @Config(qualifiers = "ar-w360dp-h800dp")
    fun arabicChoicesAtLargeTextExposeEveryPageAndOneSelection() {
        compose.setContent {
            val density = Density(LocalDensity.current.density, fontScale = 1.6f)
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides LayoutDirection.Rtl) {
                MakarraTheme {
                    var current by remember { mutableStateOf(TrackerPage.Weight) }
                    TrackingChoices(TrackerPage.entries, current, TrackerPage::title) { current = it }
                }
            }
        }
        compose.onNodeWithText("الوزن").assertIsSelected()
        compose.onNodeWithText("القياسات").assertIsDisplayed()
        compose.onNodeWithText("الدراجة").assertIsDisplayed()
        compose
            .onNodeWithText("السباحة")
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("الوزن").assertIsNotSelected()
    }

    @Test
    fun swimWeekCountsOpenWaterWithoutDistanceAndExcludesLastSunday() {
        val sessions =
            listOf(
                Session.Swim(swim("pool")),
                Session.Swim(swim("lake").copy(distanceM = null, poolLengthM = null)),
                Session.Swim(swim("old", "2026-12-06")),
            )
        compose.setContent { MakarraTheme { WeekMetrics(sessions, CalendarDate("2026-12-07"), cycling = false) } }
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("80 min").assertIsDisplayed()
        compose.onNodeWithText("1500 m").assertIsDisplayed()
    }

    @Test
    fun openWaterClearsPoolLengthWithoutLosingDistance() {
        val model = SwimViewModel(h.api, today)
        compose.setContent {
            MakarraTheme {
                val state by model.state.collectAsState()
                SwimSheet(state, today, model::edit, model::submit) {}
            }
        }
        compose.onNodeWithText("25 m").assertIsSelected()
        compose.onNodeWithText("Strecke in Metern (optional)").performTextReplacement("1750")
        compose
            .onNodeWithText("Freiwasser")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        compose.onNodeWithText("25 m").assertIsNotSelected()
        val request =
            assertIs<Parsed.Ok<NewSwimSession>>(
                model.state.value.form
                    .toBody("swim"),
            )
        assertNull(request.value.poolLengthM)
        assertEquals(1750, request.value.distanceM)
    }

    @Test
    fun invalidRideKeepsTheEnteredDistanceAndCanBeCorrected() {
        val model = BikeViewModel(h.api, today)
        compose.setContent {
            MakarraTheme {
                val state by model.state.collectAsState()
                BikeSheet(state, today, model::edit, model::submit) {}
            }
        }
        compose.onNodeWithText("Strecke in km (optional)").performTextReplacement("23,5")
        compose.onNodeWithText("Dauer in Minuten").performTextReplacement("0")
        compose.onNodeWithText("Sichern").performClick()
        compose.onNodeWithText("Dauer von 1 bis 600 Minuten.").assertIsDisplayed()
        assertTrue(h.api.bikes.isEmpty())
        compose.onNodeWithText("Dauer in Minuten").performScrollTo().performTextReplacement("50")
        compose.onNodeWithText("Dauer von 1 bis 600 Minuten.").assertDoesNotExist()
        val request =
            assertIs<Parsed.Ok<NewBikeSession>>(
                model.state.value.form
                    .toBody("ride"),
            )
        assertEquals(50, request.value.durationMin)
        assertEquals(23.5, request.value.distanceKm)
    }

    @Test
    fun staleTrendNeverAppearsUnderANewKindButUnknownEntriesStayEditable() {
        val model = MeasurementViewModel(h.measurements, { today }, {})
        val entry = newMeasurement("future", NewMeasurement(today, "ankle", 23.4, null))
        val state =
            MeasurementState(
                kind = "chest",
                trend = measurementTrend("waist"),
                entries = Load.Ready(listOf(entry)),
            )
        compose.setContent {
            MakarraTheme {
                LazyColumn { measurementPage(state, measurementActions(model)) }
            }
        }
        compose.onNodeWithText("Brust").assertIsDisplayed()
        compose.onNodeWithText("84,5 cm").assertDoesNotExist()
        compose.onNodeWithText("ankle", substring = true).assertIsDisplayed().performClick()
        assertEquals(
            "future",
            model.state.value.sheet
                ?.editing,
        )
        assertEquals(
            "ankle",
            model.state.value.sheet
                ?.kind,
        )
        assertEquals(
            today,
            model.state.value.sheet
                ?.date,
        )
    }

    @Test
    fun measurementEditRetainsKindAndDayWhileTyping() {
        val model = MeasurementViewModel(h.measurements, { today }, {})
        val row = newMeasurement("arm", NewMeasurement(CalendarDate("2026-11-18"), "arm_left", 32.5, null))
        model.open(row)
        compose.setContent {
            MakarraTheme {
                val state by model.state.collectAsState()
                state.sheet?.let { MeasurementSheet(it, today, model::change, model::submit, model::closeSheet) }
            }
        }
        compose.onNodeWithText("Oberarm links").assertIsDisplayed()
        compose.onNodeWithText("Körperteil").assertDoesNotExist()
        compose.onNodeWithText("Maß (cm)").performTextReplacement("33,1")
        val edited = model.state.value.sheet
        assertEquals(row.id, edited?.editing)
        assertEquals(row.kind, edited?.kind)
        assertEquals(row.measuredOn, edited?.date)
        assertEquals("33,1", edited?.value)
    }

    @Test
    fun offlineWeighInLogOpensTheSelectedEntryWithoutATrend() {
        val model = WeightViewModel(h.deps)
        val rows = listOf(weighIn("new", today.iso, 82.4), weighIn("old", "2026-10-12", 83.1))
        val state = WeightState(offline = true, entries = Load.Ready(rows))
        compose.setContent { MakarraTheme { LazyColumn { weightPage(state, weightActions(model)) } } }
        compose.onNodeWithText("Offline. Die Liste zeigt den letzten Stand.").assertIsDisplayed()
        compose.onNodeWithText("83,1 kg").performClick()
        assertEquals(
            "old",
            model.state.value.sheet
                ?.editing,
        )
        assertEquals(
            rows.last().measuredOn,
            model.state.value.sheet
                ?.date,
        )
    }

    @Test
    fun emptyWeighInLogShowsTheActionWithoutAnEmptyChart() {
        val model = WeightViewModel(h.deps)
        val state = WeightState(trend(emptyList()), Load.Ready(emptyList()))
        compose.setContent { MakarraTheme { LazyColumn { weightPage(state, weightActions(model)) } } }
        compose.onNodeWithContentDescription("Gewichtsverlauf, 0 Wiegungen").assertDoesNotExist()
        compose.onNodeWithText("Wiegen").performClick()
        assertEquals(WeightForm(h.deps.today()), model.state.value.sheet)
    }

    @Test
    fun journalShowsTheRecordedRideAndKeepsTheHistorySummaryInOrder() {
        val session = Session.Bike(bike("ride").copy(kcal = 350))
        compose.setContent {
            MakarraTheme {
                Text(sessionSummary(session))
            }
        }
        compose.onNodeWithText("45 min · 20,0 km · 350 kcal").assertIsDisplayed()
    }

    @Test
    fun swimDetailsKeepOpenWaterAndOmitPaceWithoutDistance() {
        val session = swim("lake").copy(distanceM = null, poolLengthM = null, notes = "See")
        compose.setContent { MakarraTheme { SwimCard(session) } }
        compose.onNodeWithText("40 min").assertIsDisplayed()
        compose.onNodeWithText("Freiwasser").assertIsDisplayed()
        compose.onNodeWithText("Pace").assertDoesNotExist()
        compose.onNodeWithText("See").assertIsDisplayed()
    }

    @Test
    fun leavingAnOlderMeasurementRestoresTheSamePartOfTheLog() {
        h.measurements.entriesReply = {
            (1..28)
                .map { day ->
                    val date = CalendarDate("2026-11-${day.toString().padStart(2, '0')}")
                    newMeasurement("m$day", NewMeasurement(date, "waist", 80.0 + day, null))
                }.reversed()
        }
        compose.setContent {
            MakarraTheme {
                TrackingStart(rememberNavController(), h.deps, TrackingBody(h.measurements), embedded = true)
            }
        }
        compose.onNodeWithText("Maße").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("81,0 cm"))
        compose.onNodeWithText("81,0 cm").performClick()
        compose.onNodeWithText("Messung").assertIsDisplayed()
        compose.onNodeWithContentDescription("Zurück").performClick()
        compose.onNodeWithText("81,0 cm").assertIsDisplayed()
    }

    @Test
    fun queuedFormKeepsItsValueAndAnnouncesThePendingWrite() {
        val form = WeightForm(today, kg = "82,5", status = FormStatus.Queued)
        compose.setContent { MakarraTheme { WeightSheet(form, today, {}, {}, {}) } }
        compose.onNodeWithText("82,5").assertIsDisplayed()
        compose.onNodeWithText("Offline gespeichert.", substring = true).assertIsDisplayed()
    }
}
