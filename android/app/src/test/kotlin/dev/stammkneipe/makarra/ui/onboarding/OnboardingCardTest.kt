package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.stammkneipe.makarra.ui.Dark
import dev.stammkneipe.makarra.ui.Light
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.program
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/** The plan card shows the server's program; selected chips carry the brand fill. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingCardTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(
        programs: List<dev.stammkneipe.makarra.model.Program>?,
        start: OnboardingStep = OnboardingStep.Plan,
        dark: Boolean = false,
    ) = compose.setContent {
        MakarraTheme(darkTheme = dark) {
            OnboardingFlow(OnboardingInputs(programs, null), OnboardingCallbacks({}, {}, {}, {}), start = start)
        }
    }

    @Test
    fun planCardShowsDisplayTitleWeeksAndDescription() {
        val server =
            program("ganzkoerper-einsteiger-2", title = "Full Body Beginner 2×")
                .copy(title = "raw", sessionsPerWeek = 2, weeks = 8, displayDescription = "Zwei im Wechsel.")
        show(listOf(program("gzclp"), server))
        compose.onNodeWithText("Full Body Beginner 2×").assertIsDisplayed()
        compose.onNodeWithText("2× pro Woche · 8 Wochen").assertIsDisplayed()
        compose.onNodeWithText("Zwei im Wechsel.").assertIsDisplayed()
        compose.onNodeWithText("raw").assertDoesNotExist()
    }

    @Test
    fun loadingShowsAPlaceholder() {
        show(null)
        compose.onNodeWithContentDescription("Plan wird geladen").assertIsDisplayed()
        compose.onNodeWithText("Plan ansehen").assertDoesNotExist()
    }

    @Test
    fun noBuiltinShowsOnlyLater() {
        show(listOf(program("own", builtin = false)))
        compose.onNodeWithText("Plan ansehen").assertDoesNotExist()
        compose.onNodeWithText("Später entscheiden").assertIsDisplayed()
    }

    private fun assertSelectedChipIsBrand(dark: Boolean) {
        show(null, OnboardingStep.Frequency, dark)
        val pixels = compose.onNodeWithText("2×").captureToImage().toPixelMap()
        val brand = (if (dark) Dark.kraftFill else Light.kraftFill).toArgb()
        val found = (0 until pixels.width).any { x -> pixels[x, pixels.height / 2].toArgb() == brand }
        assertTrue(found, "selected chip has no kraftFill pixel")
        val other = compose.onNodeWithText("3×").captureToImage().toPixelMap()
        assertTrue((0 until other.width).none { x -> other[x, other.height / 2].toArgb() == brand })
    }

    @Test
    fun selectedChipUsesBrandFillLight() = assertSelectedChipIsBrand(dark = false)

    @Test
    fun selectedChipUsesBrandFillDark() = assertSelectedChipIsBrand(dark = true)
}
