package dev.stammkneipe.makarra.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.WorkoutCategory
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.program
import dev.stammkneipe.makarra.ui.programs.ProgramListActions
import dev.stammkneipe.makarra.ui.programs.ProgramListScreen
import dev.stammkneipe.makarra.ui.programs.ProgramListState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The program list sections and "Meine Ausstattung" as composed, in German. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h2000dp")
class HomeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val programs =
        listOf(
            program("gzclp", title = "GZCLP")
                .copy(categories = listOf(WorkoutCategory.Gym), requires = listOf(ExerciseEquipment.Barbell)),
            program("zuhause-ganzkoerper-1", title = "Zuhause 1×", equipment = ProgramEquipment.Home)
                .copy(categories = listOf(WorkoutCategory.Home), requires = emptyList()),
        )

    private val none =
        object : ProgramListActions {
            override fun open(program: dev.stammkneipe.makarra.model.Program) = Unit

            override fun delete(program: dev.stammkneipe.makarra.model.Program) = Unit

            override fun compose() = Unit

            override fun dismissFailure() = Unit

            override fun back() = Unit
        }

    @Test
    fun bodyweightOnlyShowsTheHomeSectionAndCountsTheRest() {
        compose.setContent {
            MakarraTheme {
                CompositionLocalProvider(LocalHomeEquipment provides HomeEquipment.Bodyweight) {
                    ProgramListScreen(ProgramListState(programs = Load.Ready(programs)), false, none)
                }
            }
        }
        compose.onNodeWithText("Zuhause").assertExists()
        compose.onNodeWithText("Zuhause 1×").assertExists()
        compose.onNodeWithText("Ohne Geräte", substring = true).assertExists()
        compose.onNodeWithText("GZCLP").assertDoesNotExist()
        compose.onNodeWithText("1 Pläne passen nicht zu deiner Ausstattung.").assertExists()
    }

    @Test
    fun equipmentChipsToggle() {
        var saved = HomeEquipment()
        compose.setContent {
            MakarraTheme {
                var value by remember { mutableStateOf(HomeEquipment()) }
                EquipmentSection(value) {
                    value = it
                    saved = it
                }
            }
        }
        compose
            .onNodeWithText("Studio")
            .assertIsOn()
            .performClick()
            .assertIsOff()
        compose.onNodeWithText("Nur Körpergewicht").assertExists()
        compose.onNodeWithText("Band").performClick().assertIsOn()
        assertEquals(HomeEquipment(gym = false, items = setOf(HomeItem.Band)), saved)
    }
}
