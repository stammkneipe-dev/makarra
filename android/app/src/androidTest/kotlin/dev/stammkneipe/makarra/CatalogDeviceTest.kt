package dev.stammkneipe.makarra

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.model.PlateColorKey
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.exercises.EditorKind
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsScreen
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsState
import dev.stammkneipe.makarra.ui.exercises.OwnExerciseEditor
import dev.stammkneipe.makarra.ui.exercises.OwnExerciseEditorState
import dev.stammkneipe.makarra.ui.exercises.SettingRow
import dev.stammkneipe.makarra.ui.exercises.SettingsActions
import dev.stammkneipe.makarra.ui.exercises.SettingsStatus
import dev.stammkneipe.makarra.ui.settings.PlatesSettingsItem
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class CatalogDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun text(id: Int) = compose.onNodeWithText(context.getString(id))

    private fun largeText(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme(content = content)
            }
        }
    }

    @Test
    fun changingKindRevalidatesWithoutDroppingNameOrNotes() {
        val saved = mutableListOf<OwnExerciseEditorState>()
        largeText {
            var state by remember {
                mutableStateOf(OwnExerciseEditorState.create().copy(name = "Intervals", notes = "Easy"))
            }
            OwnExerciseEditor(state, onChange = { state = it(state) }, onSave = { saved += state }, onBack = {})
        }
        val save = compose.onNodeWithContentDescription(context.getString(R.string.catalog_save))
        save.assertIsNotEnabled()
        text(R.string.catalog_kind_cardio).performScrollTo().performClick()
        text(R.string.catalog_muscle_choose).assertDoesNotExist()
        save.assertIsEnabled().assertHeightIsAtLeast(Dash.touchTarget).performClick()
        val exercise = saved.single()
        assertEquals(EditorKind.Cardio, exercise.kind)
        assertEquals("Intervals", exercise.name)
        assertEquals("Easy", exercise.notes)
    }

    @Test
    fun machineEditsAndRemovalUseStableKeysAfterStacking() {
        val rows = listOf(SettingRow(7, "Seat", "4"), SettingRow(13, "Backrest", "5"))
        val edited = mutableListOf<SettingRow>()
        val removed = mutableListOf<Int>()
        largeText {
            MachineSettingsScreen(
                title = "Leg press",
                state = MachineSettingsState(rows, SettingsStatus.Editing),
                actions =
                    SettingsActions(
                        onAdd = {},
                        onChange = { key, label, value -> edited += SettingRow(key, label, value) },
                        onRemove = { removed += it },
                        onSave = {},
                    ),
                onBack = {},
            )
        }
        compose.onNode(hasSetTextAction() and hasText("5")).performScrollTo().performTextReplacement("9")
        compose
            .onNodeWithContentDescription("· Seat", substring = true)
            .performScrollTo()
            .assertHeightIsAtLeast(Dash.touchTarget)
            .performClick()
        assertEquals(SettingRow(13, "Backrest", "9"), edited.last())
        assertEquals(listOf(7), removed)
    }

    @Test
    fun changingOnePlateColorPreservesTheOtherSettingsUntilSave() {
        val profile = Profile("Alex", 182, 3, null, barWeightKg = 15.0, enabledPlatesKg = listOf(25.0, 5.0))
        val saved = mutableListOf<PlateSettings>()
        largeText {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PlatesSettingsItem(profile, saved = false, onSave = { saved += it })
            }
        }
        val red =
            context.getString(
                R.string.settings_plate_color_for,
                "25",
                context.getString(R.string.plate_color_red),
            )
        compose
            .onNodeWithContentDescription(red)
            .performScrollTo()
            .assertHeightIsAtLeast(Dash.touchTarget)
            .performClick()
        text(R.string.plate_color_purple).performScrollTo().performClick()
        assertEquals(emptyList(), saved)
        text(R.string.settings_save).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(profile.plateSettings().withColor(25.0, PlateColorKey.Purple), saved.single())
    }
}
