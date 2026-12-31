package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseFilters
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class CatalogJournalTest {
    @get:Rule
    val compose = createComposeRule()

    private val bench = exercise("bench", "Bankdrücken").copy(equipmentFree = false)
    private val paused = exercise("paused", "Bankdrücken mit Pause", userId = "me").copy(equipmentFree = false)
    private val home = exercise("home", "Liegestütze", userId = "me").copy(equipmentFree = true)
    private val catalog = ExerciseListState("", listOf(bench, paused, home), refreshing = false)
    private val opened = mutableListOf<Exercise>()
    private var retries = 0
    private var creates = 0

    private fun show(initial: ExerciseListState) {
        compose.setContent {
            var state by remember { mutableStateOf(initial) }
            MakarraTheme {
                ExerciseListScreen(
                    state,
                    ExerciseListActions(
                        onQuery = { state = state.copy(query = it) },
                        onRefresh = { retries++ },
                        onOpen = { opened += it },
                        onNew = { creates++ },
                        onFiltersChange = { state = state.copy(filters = it) },
                        onClearFilters = { state = state.copy(filters = ExerciseFilters()) },
                    ),
                    onBack = {},
                )
            }
        }
    }

    @Test
    fun ownTabKeepsSearchAndOpensTheOriginalExercise() {
        show(catalog)
        compose.onNode(hasSetTextAction()).performTextInput("bank")
        compose.onNodeWithText("Alle · 2").assertIsSelected()
        compose.onNodeWithText("Eigene · 1").performClick()
        compose.onNodeWithText("Bankdrücken").assertDoesNotExist()
        compose.onNodeWithText("Bankdrücken mit Pause").performClick()
        assertEquals(listOf(paused), opened)
        compose.onNodeWithContentDescription("Suche löschen").performClick()
        compose.onNodeWithText("Eigene · 2").assertIsSelected()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
    }

    @Test
    fun filterResetKeepsOwnershipAndQuery() {
        show(catalog.copy(query = "bank", filters = ExerciseFilters(equipment = setOf(ExerciseEquipment.Bodyweight))))
        compose.onNodeWithText("Eigene · 0").performClick()
        compose.onNodeWithText("Keine Übung passt zu den Filtern").assertIsDisplayed()
        compose.onNodeWithText("Filter zurücksetzen").performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("bank")
        compose.onNodeWithText("Eigene · 1").assertIsSelected()
        compose.onNodeWithText("Bankdrücken mit Pause").assertIsDisplayed()
        compose.onNodeWithText("Bankdrücken").assertDoesNotExist()
    }

    @Test
    fun noOwnExercisesOffersCreationWithoutLosingCatalogAccess() {
        show(catalog.copy(exercises = listOf(bench)))
        compose.onNodeWithText("Eigene · 0").performClick()
        compose.onNodeWithText("Noch keine eigenen Übungen").assertIsDisplayed()
        compose.onNodeWithContentDescription("Eigene Übung").performClick()
        assertEquals(1, creates)
        compose.onNodeWithText("Alle · 1").performClick()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
    }

    @Test
    fun unavailableServerKeepsCachedExercisesAndRetry() {
        show(catalog.copy(failure = CatalogFailure.Offline))
        compose.onNodeWithText("Erneut versuchen").performClick()
        compose.onNodeWithText("Bankdrücken").performClick()
        assertEquals(1, retries)
        assertEquals(listOf(bench), opened)
    }

    @Test
    fun uncachedFailureIsNotAnEmptySearchOrAnOldCache() {
        show(catalog.copy(exercises = emptyList(), failure = CatalogFailure.Offline))
        compose.onNodeWithText("Keine Übung gefunden").assertDoesNotExist()
        compose.onNodeWithText("Katalog aktualisieren", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Erneut versuchen").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun initialRefreshDoesNotAnnounceNoResults() {
        show(catalog.copy(exercises = emptyList(), refreshing = true))
        compose.onNodeWithText("Wird geladen").assertIsDisplayed()
        compose.onNodeWithText("Keine Übung gefunden").assertDoesNotExist()
    }

    @Test
    fun onlyOwnExercisesExposeEditAndMachineSettingsKeepTheirTarget() {
        val edited = mutableListOf<Exercise>()
        compose.setContent {
            MakarraTheme {
                var current by remember { mutableStateOf(bench) }
                ExerciseDetailScreen(
                    ExerciseDetailState.Shown(current),
                    onBack = { current = paused },
                    onEdit = { edited += it },
                    onSettings = { opened += it },
                )
            }
        }
        compose.onNodeWithText("Bearbeiten").assertDoesNotExist()
        compose.onNodeWithText("Maschineneinstellungen").performClick()
        compose.onNodeWithContentDescription("Zurück").performClick()
        compose.onNodeWithText("Bearbeiten").performClick()
        assertEquals(listOf(bench), opened)
        assertEquals(listOf(paused), edited)
    }

    @Test
    fun videoOpensTheTrimmedLinkOnlyOnRequest() {
        val links = mutableListOf<String>()
        val handler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    links += uri
                }
            }
        val state = ExerciseDetailState.Shown(bench.copy(videoUrl = " https://example.invalid/demo "))
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                MakarraTheme { ExerciseDetailScreen(state, onBack = {}) }
            }
        }
        compose.onNodeWithText("Maschineneinstellungen").assertDoesNotExist()
        assertEquals(emptyList(), links)
        compose.onNodeWithText("Video ansehen").performClick()
        assertEquals(listOf("https://example.invalid/demo"), links)
    }

    @Test
    fun videoPreviewShowsOnlyItsHostAndKeepsInstructionsIfOpeningFails() {
        val handler =
            object : UriHandler {
                override fun openUri(uri: String): Unit = throw IllegalArgumentException("No handler")
            }
        val state = ExerciseDetailState.Shown(bench.copy(videoUrl = "https://demo.example.invalid/watch?token=sample"))
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                MakarraTheme { ExerciseDetailScreen(state, onBack = {}) }
            }
        }
        compose.onNodeWithText("demo.example.invalid").assertIsDisplayed()
        compose.onNodeWithText("token=", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Video ansehen").performClick()
        compose.onNodeWithText("Das hat nicht geklappt.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("1. Hinsetzen.").assertIsDisplayed()
    }
}
