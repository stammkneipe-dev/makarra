package dev.stammkneipe.makarra.ui.training

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The how-to button in the live workout opens the exercise's instructions without catalog actions. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class ExerciseInfoUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")
    private val bank =
        exercise("bank").copy(
            displayName = "Bankdrücken",
            instructions = listOf("Lege dich flach auf die Bank."),
            displayInstructions = listOf("Lege dich flach auf die Bank."),
            imageCount = 0,
        )

    @Test
    fun liveExerciseInfoOpensTheInstructions() {
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        val model =
            LiveWorkoutViewModel(
                MemoryDraftStore(draft),
                reducer,
                clock,
                RecordingEffects(),
                object : TrainingPrefs {
                    override suspend fun suggestWarmups() = true

                    override suspend fun setSuggestWarmups(on: Boolean) = Unit

                    override suspend fun keepScreenOn() = false

                    override suspend fun setKeepScreenOn(on: Boolean) = Unit
                },
            )
        compose.setContent {
            MakarraTheme {
                KraftScreen(
                    model,
                    today = { today },
                    onAddExercise = {},
                    sources = ExerciseSources(info = { id -> bank.takeIf { it.id == id } }),
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Ausführung Bankdrücken").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("1. Lege dich flach auf die Bank.").assertExists()
        compose.onNodeWithText("Einstellungen").assertDoesNotExist()
    }
}
