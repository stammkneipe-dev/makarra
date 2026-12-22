package dev.stammkneipe.makarra.ui.exercises

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseMuscle
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** Host-side Robolectric screenshots for PR review; not a device or store capture. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w411dp-h891dp")
class CatalogFilterScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val bench =
        exercise("bench", "Bankdrücken").copy(
            equipment = ExerciseEquipment.Barbell,
            equipmentFree = false,
            muscleGroup = "chest",
            muscles = listOf(ExerciseMuscle(Muscle.Chest, MuscleRole.Primary)),
        )
    private val curl =
        exercise("curl", "Kurzhantel-Curl").copy(
            equipment = ExerciseEquipment.Dumbbell,
            equipmentFree = false,
            muscleGroup = "biceps",
            muscles = listOf(ExerciseMuscle(Muscle.Biceps, MuscleRole.Primary)),
        )
    private val pushup =
        exercise("pushup", "Liegestütze").copy(
            equipment = ExerciseEquipment.Bodyweight,
            equipmentFree = true,
            muscleGroup = "chest",
            muscles = listOf(ExerciseMuscle(Muscle.Chest, MuscleRole.Primary)),
        )
    private val studio =
        Gym(
            id = "g1",
            name = "Studio",
            equipment = listOf(ExerciseEquipment.Barbell, ExerciseEquipment.Dumbbell),
            active = true,
            createdAt = "2026-12-15T10:00:00Z",
        )
    private val home =
        Gym(
            id = "g2",
            name = "Zuhause",
            equipment = listOf(ExerciseEquipment.Dumbbell),
            active = false,
            createdAt = "2026-12-15T10:00:00Z",
        )

    private fun shoot(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/catalog-filters")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun show() {
        val scope =
            GymScopeState(
                active = true,
                onlyMine = true,
                toggle = {},
                selection = GymSelection(gyms = listOf(studio, home), activeGymId = "g1"),
            )
        compose.setContent {
            MakarraTheme {
                CompositionLocalProvider(
                    LocalGymEquipment provides listOf(ExerciseEquipment.Barbell, ExerciseEquipment.Dumbbell),
                    LocalGymScope provides scope,
                ) {
                    ExercisePicker(listOf(bench, curl, pushup), onPick = {})
                }
            }
        }
        compose.onNodeWithText("Ohne Geräte").performClick()
        compose.onNodeWithText("Muskelgruppe").performClick()
        compose.onNodeWithText("Brust").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("ü")
        compose.waitForIdle()
    }

    @Test
    fun pickerFiltersLight() {
        show()
        shoot("picker-filters-light.png")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-night")
    fun pickerFiltersDark() {
        show()
        shoot("picker-filters-dark.png")
    }
}
