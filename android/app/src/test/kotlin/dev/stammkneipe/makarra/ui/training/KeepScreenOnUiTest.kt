package dev.stammkneipe.makarra.ui.training

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.RecordingEffects
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.settings.SettingsActions
import dev.stammkneipe.makarra.ui.settings.SettingsScreen
import dev.stammkneipe.makarra.ui.settings.SettingsState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Issue #373: the keep-screen-on switch is one setting in two places, the live options menu (iOS placement)
 * and Einstellungen. Both are switches for TalkBack, and the menu entry still reads at a 200% font scale.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class KeepScreenOnUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val reducer = DefaultWorkoutReducer()
    private val clock: () -> Instant = { Instant.parse("2026-12-08T18:00:00Z") }
    private val today = CalendarDate("2026-12-08")

    private fun model(prefs: MemoryTrainingPrefs = MemoryTrainingPrefs()) =
        LiveWorkoutViewModel(
            MemoryDraftStore(reducer.free(today, "app-test", "Test", clock())),
            reducer,
            clock,
            RecordingEffects(),
            prefs,
        )

    @Test
    fun theLiveRowTogglesTheSetting() {
        val prefs = MemoryTrainingPrefs()
        val model = model(prefs)
        compose.setContent { MakarraTheme { KraftScreen(model, today = { today }, onAddExercise = {}) } }

        // iOS LiveTrainingView: the switch sits in the top-leading "Trainingsoptionen" menu.
        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()
        compose.onNode(hasText("Bildschirm im Training an lassen") and isToggleable()).assertIsOff().performClick()
        compose.waitForIdle()

        assertTrue(prefs.keepScreenOn)
        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()
        compose.onNode(hasText("Bildschirm im Training an lassen") and isToggleable()).assertIsOn()
    }

    @Test
    fun theLiveRowReadsAtATwoHundredPercentFont() {
        val model = model()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                MakarraTheme { KraftScreen(model, today = { today }, onAddExercise = {}) }
            }
        }

        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()
        compose
            .onNode(hasText("Bildschirm im Training an lassen") and isToggleable())
            .assertIsDisplayed()
            .assertIsOff()
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Trainingsoptionen").performClick()
        compose.onNode(hasText("Bildschirm im Training an lassen") and isToggleable()).assertIsOn()
    }

    @Test
    fun theSettingsRowShowsTheStateAndToggles() {
        var changed: Boolean? = null
        val state =
            SettingsState(
                profile = Load.Ready(Profile("Demo", 182, 3, null)),
                tokens = Load.Ready(emptyList()),
                keepScreenOn = true,
            )
        compose.setContent {
            MakarraTheme {
                SettingsScreen(
                    state,
                    object : SettingsActions {
                        override fun saveProfile(
                            original: Profile,
                            displayName: String,
                            heightText: String,
                            target: Int,
                        ) = Unit

                        override fun warmups(on: Boolean) = Unit

                        override fun keepScreenOn(on: Boolean) {
                            changed = on
                        }

                        override fun reminder(on: Boolean) = Unit

                        override fun revoke(id: String) = Unit

                        override fun createToken() = Unit

                        override fun export() = Unit

                        override fun redeem(code: String) = Unit

                        override fun delete() = Unit

                        override fun dismiss() = Unit
                    },
                )
            }
        }

        compose.onNodeWithText("Bildschirm im Training an lassen").assertIsOn().performClick()

        assertEquals(false, changed)
    }
}

/** The device-only switches in memory; #373 starts off. */
private class MemoryTrainingPrefs : TrainingPrefs {
    var keepScreenOn = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT

    override suspend fun suggestWarmups() = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT

    override suspend fun setSuggestWarmups(on: Boolean) = Unit

    override suspend fun keepScreenOn() = keepScreenOn

    override suspend fun setKeepScreenOn(on: Boolean) {
        keepScreenOn = on
    }
}
