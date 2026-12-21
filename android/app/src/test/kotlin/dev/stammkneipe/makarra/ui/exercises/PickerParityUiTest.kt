package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** iOS ExercisePicker "„x“ als eigene Übung anlegen" and ExerciseDetailView "Video ansehen". */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class PickerParityUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = CatalogFakeApi()
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MakarraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val deps = CatalogDeps(MirrorRepository(db, api) { "de" }, api) {}
    private val catalog = listOf(exercise("bench", "Bankdrücken"), exercise("row", "Kabelrudern"))

    @After
    fun close() = db.close()

    private fun showPicker(onPick: (Exercise) -> Unit) {
        compose.setContent { MakarraTheme { ExercisePicker(catalog, onPick, create = deps) } }
    }

    @Test
    fun anExactHitOffersNoCreateRow() {
        showPicker {}
        compose.onNode(hasSetTextAction()).performTextInput("bankdrücken")
        compose.onNodeWithText("„bankdrücken“ als eigene Übung anlegen").assertDoesNotExist()
    }

    @Test
    fun anEnglishNameIsAnExactHitInAGermanApp() {
        val plank = exercise("plank", "Unterarmstütz").copy(name = "Plank", nameDe = "Unterarmstütz")
        compose.setContent { MakarraTheme { ExercisePicker(listOf(plank), {}, create = deps) } }

        compose.onNode(hasSetTextAction()).performTextInput("plank")

        compose.onNodeWithText("Unterarmstütz").assertIsDisplayed()
        compose.onNodeWithText("„plank“ als eigene Übung anlegen").assertDoesNotExist()
    }

    @Test
    fun aPartialHitOffersCreateAsTheLastRow() {
        showPicker {}
        compose.onNode(hasSetTextAction()).performTextInput("Bank")
        val hit = compose.onNodeWithText("Bankdrücken").fetchSemanticsNode().boundsInRoot
        val create =
            compose
                .onNodeWithText("„Bank“ als eigene Übung anlegen")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        kotlin.test.assertTrue(create.top >= hit.bottom)
    }

    @Test
    fun noHitCreatesTheExerciseWithTheQueryAndPicksIt() {
        val created = exercise("own-1", "Beinpresse", userId = "u1")
        api.createReply = { created }
        // The mirror refresh after a save is best effort; offline it is skipped and the pick still happens.
        api.exercisesReply = { throw ApiFailure.Network(java.io.IOException("offline")) }
        var picked: Exercise? = null
        showPicker { picked = it }

        compose.onNode(hasSetTextAction()).performTextInput("Beinpresse")
        compose.onNodeWithText("Keine Übung gefunden").assertIsDisplayed()
        compose.onNodeWithText("„Beinpresse“ als eigene Übung anlegen").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Bitte wählen").performClick()
        compose.onNodeWithText(Muscle.Quads.germanForTest()).performClick()
        compose.onNodeWithText("Sichern").performClick()
        compose.waitUntil(5_000) { picked != null }

        assertEquals(created, picked)
        assertEquals(listOf("createExercise Beinpresse"), api.calls.filter { it.startsWith("create") })
    }

    @Test
    fun theDetailOffersTheVideoOnlyForAWebLink() {
        val withVideo = exercise("bench", "Bankdrücken").copy(videoUrl = "https://example.com/bench")
        compose.setContent { MakarraTheme { ExerciseDetailScreen(ExerciseDetailState.Shown(withVideo), {}) } }
        compose.onNodeWithText("Video ansehen").assertIsDisplayed()
        assertNull(withVideo.copy(videoUrl = " ").watchableVideo())
        assertNull(withVideo.copy(videoUrl = "bench.mp4").watchableVideo())
    }
}

private fun Muscle.germanForTest(): String =
    when (this) {
        Muscle.Quads -> "Quadrizeps"
        else -> name
    }
