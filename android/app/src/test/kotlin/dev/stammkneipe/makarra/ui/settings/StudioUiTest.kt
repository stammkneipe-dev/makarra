package dev.stammkneipe.makarra.ui.settings

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.defaultRanges
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Call
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class StudioUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val nord = Gym("north", "Nord", emptyList(), true, "2026-01-01", listOf(EquipmentId.Cable))
    private val home = Gym("home", "Zuhause", emptyList(), false, "2026-02-01")

    @Test
    fun editingDoesNotSwitchGymsAndShortcutsFollowTheSelection() {
        val api = GymFakeApi().apply { gyms = listOf(nord, home) }
        val store = GymStore(api) { error("signed out") }
        val routes = mutableListOf<String>()
        compose.setContent {
            MakarraTheme { StudioListScreen(store, { routes += it }) {} }
        }
        compose.onNodeWithContentDescription("Zuhause bearbeiten").performClick()
        compose.onNodeWithText("Verfügbare Gewichte").performClick()
        assertTrue(api.writes.isEmpty())
        compose.onNodeWithText("Zuhause").performClick()
        compose.onNodeWithText("Ausstattung").performClick()
        compose.runOnIdle {
            assertEquals(listOf("activate home"), api.writes)
            assertEquals(listOf("studio/gym/home", "studio/gym/north/weights", "studio/gym/home/equipment"), routes)
        }
    }

    @Test
    fun filteredEquipmentKeepsOtherGroupsAndAFailedSaveKeepsTheDraft() {
        var exited = false
        var attempted = emptyList<EquipmentId>()
        compose.setContent {
            MakarraTheme {
                StudioEquipmentScreen(
                    initial = listOf(EquipmentId.Dumbbells),
                    onSave = {
                        attempted = it
                        Call.Err(ApiFailure.Unavailable(null))
                    },
                    onBack = { exited = true },
                )
            }
        }
        compose.onNodeWithText("Speichern").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("presse")
        compose.onNodeWithText("Alle").assertDoesNotExist()
        compose.onNodeWithText("Beinpresse").performClick()
        compose.onNodeWithText("Speichern").performClick()
        compose.onNodeWithText("Beinpresse").assertIsOn()
        compose.onNodeWithText("Der Server ist nicht erreichbar.", substring = true).assertExists()
        assertEquals(listOf(EquipmentId.Dumbbells, EquipmentId.LegPress), attempted)
        assertFalse(exited)
    }

    @Test
    fun noWeightEquipmentOffersSetupInsteadOfAnEmptySave() {
        var opened = false
        compose.setContent {
            MakarraTheme {
                StudioWeightsScreen(home, emptyList(), { error("unexpected write") }, { opened = true }) {}
            }
        }
        compose.onNodeWithText("Speichern").assertDoesNotExist()
        compose.onNodeWithText("Ausstattung").performClick()
        assertTrue(opened)
    }

    @Test
    fun acceptingSuggestedWeightsIsExplicitAndPreservesHiddenRows() {
        val hidden = GymWeights(EquipmentId.Dumbbells, "curl", EquipmentId.Dumbbells.defaultRanges())
        val gym = nord.copy(weights = listOf(hidden))
        var sent = emptyList<GymWeights>()
        compose.setContent {
            MakarraTheme {
                StudioWeightsScreen(
                    gym,
                    emptyList(),
                    onSave = {
                        sent = it
                        Call.Ok(Unit)
                    },
                    onEquipment = {},
                    onBack = {},
                )
            }
        }
        compose.onNodeWithText("Speichern").assertIsNotEnabled()
        compose.onNodeWithText("Übernehmen").performClick()
        compose.onNodeWithText("Vorschlag:", substring = true).assertDoesNotExist()
        assertTrue(sent.isEmpty())
        compose.onNodeWithText("Speichern").performClick()
        compose.runOnIdle {
            assertEquals(listOf(hidden, GymWeights(EquipmentId.Cable, null, EquipmentId.Cable.defaultRanges())), sent)
        }
    }

    @Test
    fun cancellingDeleteLeavesTheGymAlone() {
        val api = GymFakeApi().apply { gyms = listOf(nord) }
        val store = GymStore(api) { error("signed out") }
        compose.setContent {
            MakarraTheme { StudioDetailScreen(nord, store, {}) { error("unexpected navigation") } }
        }
        compose.onNodeWithText("Löschen").performScrollTo().performClick()
        compose.onNodeWithText("„Nord“ löschen?").assertExists()
        compose.onNodeWithText("Abbrechen").performClick()
        compose.runOnIdle { assertTrue(api.writes.isEmpty()) }
    }
}
