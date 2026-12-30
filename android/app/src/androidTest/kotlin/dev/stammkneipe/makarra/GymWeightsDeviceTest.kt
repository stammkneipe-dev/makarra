package dev.stammkneipe.makarra

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.WeightRange
import dev.stammkneipe.makarra.model.defaultRanges
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.settings.StudioWeightsScreen
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class GymWeightsDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun invalidInputBlocksApplyAndRemovingARangeKeepsTheEditedOne() {
        val entry = GymWeights(EquipmentId.Dumbbells, null, EquipmentId.Dumbbells.defaultRanges())
        val gym = Gym("home", "Home", emptyList(), true, "2026-01-01", listOf(entry.equipment), listOf(entry))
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
        compose.onNodeWithText(context.getString(R.string.gym_eq_dumbbells)).performClick()
        val remove = context.getString(R.string.gym_remove_range, 2)
        compose.onNodeWithContentDescription(remove).performScrollTo().performClick()
        val step = compose.onNode(hasSetTextAction() and hasText(context.getString(R.string.gym_range_step)))
        step.performTextReplacement("")
        compose.onNodeWithText(context.getString(R.string.plan_apply)).assertIsNotEnabled()
        step.performTextReplacement("0,5")
        compose.onNodeWithText(context.getString(R.string.plan_apply)).performClick()
        compose.onNodeWithText(context.getString(R.string.settings_save)).performClick()
        compose.runOnIdle { assertEquals(listOf(WeightRange(1.0, 10.0, 0.5)), sent.single().ranges) }
    }
}
