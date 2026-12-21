package dev.stammkneipe.makarra.ui.training

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.exercise
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.exercises.LocalGymEquipment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** Issue #276: the swap sheet lists suggestions, searches the catalog, and hands the pick back. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class SwapExerciseUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")
    private val bank = exercise("bank").copy(displayName = "Bankdrücken")
    private val incline = exercise("incline").copy(displayName = "Schrägbank")
    private val row = exercise("row").copy(displayName = "Kabelrudern")
    private val treadmill = exercise("treadmill", kind = ExerciseKind.Cardio).copy(displayName = "Laufband")

    private fun draftOfSets(): WorkoutDraft {
        fun set(
            id: String,
            done: Boolean,
        ) = DraftSet(LocalId(id), 8, 50.0, 90, done, null, false, null)
        return WorkoutDraft(
            clientRequestId = "app-test",
            planId = null,
            title = "Test",
            performedOn = today,
            exercises =
                listOf(
                    DraftExercise(
                        LocalId("e1"),
                        "bank",
                        "Bankdrücken",
                        ExerciseKind.Strength,
                        ExerciseMeasure.Reps,
                        null,
                        listOf(set("s1", true), set("s2", false), set("s3", false)),
                        1,
                    ),
                ),
            rest = RestState.Idle,
            startedAt = clock(),
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )
    }

    @Test
    fun pickingASuggestionKeepsDoneSetsAndMovesTheOpenOnes() {
        val draft = draftOfSets()
        var swapped: WorkoutDraft? = null
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = { swapped = reducer.swapExercise(draft, draft.exercises[0].id, it) }),
                    loadExercises = { listOf(bank, incline, row) },
                    loadSimilar = { listOf(incline) },
                )
            }
        }
        compose.waitForIdle()

        compose.onNode(hasText("Schrägbank") and hasClickAction()).performClick()
        compose.waitForIdle()

        val exercises = swapped?.exercises
        val kept = exercises?.get(0)?.sets
        val moved = exercises?.get(1)?.sets

        assertEquals(2, exercises?.size)
        assertEquals(listOf(true), kept?.map { it.done })
        assertEquals(listOf(false, false), moved?.map { it.done })
        assertEquals("incline", exercises?.get(1)?.exerciseId)
    }

    @Test
    fun theMenuOffersSwap() {
        var swapped = false
        compose.setContent {
            MakarraTheme {
                ExerciseMenu(
                    "Bankdrücken",
                    MenuChoices(canLinkNext = true, inSuperset = false, canSuggestWarmups = true, canSwap = true),
                    MenuActions(
                        linkNext = {},
                        unlink = {},
                        suggestWarmups = {},
                        swap = { swapped = true },
                    ),
                )
            }
        }

        compose.onNodeWithContentDescription("Aktionen für Bankdrücken").performClick()
        compose.onNodeWithText("Übung tauschen").performClick()

        org.junit.Assert.assertTrue(swapped)
    }

    @Test
    fun searchingFallsBackToTheWholeCatalog() {
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = {}),
                    loadExercises = { listOf(bank, incline, row, treadmill) },
                    loadSimilar = { listOf(incline) },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("Rudern")
        compose.waitForIdle()

        compose.onNodeWithText("Kabelrudern").assertIsDisplayed()
        compose.onNodeWithText("Schrägbank").assertDoesNotExist()
    }

    @Test
    fun theSearchOnlyOffersTheSameSetMode() {
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = {}),
                    loadExercises = { listOf(bank, treadmill) },
                    loadSimilar = { emptyList() },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("Lauf")
        compose.waitForIdle()

        compose.onNodeWithText("Laufband").assertDoesNotExist()
    }

    @Test
    fun searchingATimeExerciseOffersAddAsNewInsteadOfASwap() {
        val plank =
            exercise("plank", measure = ExerciseMeasure.Time).copy(
                displayName = "Unterarmstütz",
                name = "Plank",
                nameDe = "Unterarmstütz",
            )
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        var picked: Exercise? = null
        var added: WorkoutDraft? = null
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions =
                        SwapActions(
                            pick = { picked = it },
                            addNew = { added = reducer.addExercise(draft, it) },
                        ),
                    loadExercises = { listOf(bank, plank) },
                    loadSimilar = { emptyList() },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("plank")
        compose.waitForIdle()

        compose.onNodeWithText("Unterarmstütz").assertIsDisplayed()
        compose.onNodeWithText("Zeitübung – als neue Übung hinzufügen").assertIsDisplayed()
        compose.onNode(hasText("Unterarmstütz") and hasClickAction()).performClick()
        compose.waitForIdle()

        assertNull(picked)
        assertEquals(listOf("bank", "plank"), added?.exercises?.map { it.exerciseId })
        assertEquals(draft.exercises[0].sets, added?.exercises?.get(0)?.sets)
        assertEquals(ExerciseMeasure.Reps, added?.exercises?.get(0)?.measure)
        assertEquals(ExerciseMeasure.Time, added?.exercises?.get(1)?.measure)
    }

    @Test
    fun searchingACompatibleExerciseStillSwaps() {
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        var picked: Exercise? = null
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = { picked = it }),
                    loadExercises = { listOf(bank, row) },
                    loadSimilar = { emptyList() },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("Rudern")
        compose.waitForIdle()

        compose.onNode(hasText("Kabelrudern") and hasClickAction()).performClick()
        compose.waitForIdle()

        assertEquals("row", picked?.id)
    }

    @Test
    fun searchingTheEnglishNameFindsTheGermanRow() {
        val plank =
            exercise("plank", measure = ExerciseMeasure.Time).copy(
                displayName = "Unterarmstütz",
                name = "Plank",
                nameDe = "Unterarmstütz",
            )
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), plank)
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = {}),
                    loadExercises = { listOf(plank, bank) },
                    loadSimilar = { emptyList() },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("plank")
        compose.waitForIdle()

        compose.onNodeWithText("Unterarmstütz").assertIsDisplayed()
        compose.onNodeWithText("Bankdrücken").assertDoesNotExist()
    }

    @Test
    fun theSearchKeepsExercisesTheGymLacksButMarksThem() {
        val bell = exercise("bell").copy(displayName = "Kurzhantel-Rudern", equipment = ExerciseEquipment.Dumbbell)
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        compose.setContent {
            MakarraTheme {
                CompositionLocalProvider(LocalGymEquipment provides listOf(ExerciseEquipment.Barbell)) {
                    SwapExerciseContent(
                        exercise = draft.exercises[0],
                        actions = SwapActions(pick = {}),
                        loadExercises = { listOf(bell) },
                        loadSimilar = { emptyList() },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("Rudern")
        compose.waitForIdle()

        compose.onNodeWithText("Kurzhantel-Rudern").assertIsDisplayed()
        compose.onNodeWithText("Gerät nicht im Gym", substring = true).assertIsDisplayed()
    }

    @Test
    fun aSearchWithoutHitsSaysNoExerciseFound() {
        val draft = reducer.addExercise(reducer.free(today, "app-test", "Test", clock()), bank)
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = {}),
                    loadExercises = { listOf(bank) },
                    loadSimilar = { emptyList() },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("Rudern")
        compose.waitForIdle()

        compose.onNodeWithText("Keine Übung gefunden").assertIsDisplayed()
        compose.onNodeWithText("Keine ähnliche Übung. Such im ganzen Katalog.").assertDoesNotExist()
    }
}
