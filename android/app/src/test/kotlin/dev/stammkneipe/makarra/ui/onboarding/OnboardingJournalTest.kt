package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.ai.JournalCoachApi
import dev.stammkneipe.makarra.ui.ai.LocalAiApi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class OnboardingJournalTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = JournalCoachApi().apply { consent = false }
    private var requests = 0
    private var programs by mutableStateOf<List<Program>?>(emptyList())
    private var result: OnboardingResult? = null

    private fun show(
        start: OnboardingStep,
        scale: Float = 1f,
    ) = compose.setContent {
        CompositionLocalProvider(
            LocalAiApi provides api,
            LocalDensity provides Density(LocalDensity.current.density, scale),
        ) {
            MakarraTheme {
                OnboardingFlow(
                    OnboardingInputs(programs, HealthAccess.NotGranted),
                    OnboardingCallbacks(
                        requestHealth = { requests++ },
                        skip = { error("Unexpected skip") },
                        finish = { result = it },
                        finishCoach = { error("Unexpected coach finish") },
                    ),
                    start,
                )
            }
        }
    }

    @Test
    fun coachIsFirstAndOpeningTheDisclosureDoesNotGrantConsentOrStartAChat() {
        show(OnboardingStep.PlanChoice)
        val coach = compose.onNodeWithText("Mit KI-Coach planen").assertHeightIsAtLeast(Dash.largeTarget)
        val self = compose.onNodeWithText("Selbst planen")
        assertTrue(coach.getUnclippedBoundsInRoot().bottom < self.getUnclippedBoundsInRoot().top)
        coach.performClick()
        compose.onNodeWithText("Datenschutz").assertIsDisplayed()
        compose.onNodeWithText("Gesundheitsdaten", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Schließen").performClick()
        self.performClick()
        compose.onNodeWithText("Wie oft pro Woche?").assertIsDisplayed()
        assertFalse(api.consent)
        assertTrue(api.messages.isEmpty())
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp")
    fun largePrimerKeepsTheDisclosureAndAllowsContinuingAfterDenialWithoutAskingAgain() {
        show(OnboardingStep.Health, scale = 1.6f)
        compose.onNodeWithText("Überspringen").assertDoesNotExist()
        compose.onNodeWithText("Was Makarra schreibt").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Was Makarra liest").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Keine Schritte", substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(0, requests)
        val next = compose.onNodeWithText("Weiter")
        next.performScrollTo().performClick()
        compose.onNodeWithText("Nicht verbunden", substring = true).assertIsDisplayed()
        next.performScrollTo().performClick()
        compose.onNodeWithText("Wie willst du planen?").assertIsDisplayed()
        assertEquals(1, requests)
    }

    @Test
    fun missingSuggestionIsDistinctFromLoadingAndLaterStillFinishes() {
        programs = null
        show(OnboardingStep.Plan)
        compose.onNodeWithContentDescription("Plan wird geladen").assertIsDisplayed()
        compose.onNodeWithText("Später entscheiden").assertIsDisplayed()
        programs = emptyList()
        compose.onNodeWithContentDescription("Plan wird geladen").assertDoesNotExist()
        compose.onNodeWithText("kein Planvorschlag", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Plan ansehen").assertDoesNotExist()
        compose.onNodeWithText("Später entscheiden").performClick()
        assertEquals(OnboardingResult(Frequency.Two, null, Equipment.Gym), result)
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w320dp-h640dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun largeArabicRangeReadsInNumericOrderAndSelectionsSurviveBack() {
        show(OnboardingStep.Frequency, scale = 1.6f)
        val range = compose.onNodeWithText("5–6×")
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        range
            .assert(radio)
            .assertWidthIsAtLeast(Dash.touchTarget)
            .assertHeightIsAtLeast(Dash.touchTarget)
        val layouts = mutableListOf<TextLayoutResult>()
        range.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val line = layouts.single()
        assertEquals(1, line.lineCount)
        assertTrue(line.getBoundingBox(0).left < line.getBoundingBox(2).left)
        range.performClick().assertIsSelected()
        compose.onNodeWithText("2×").assertIsNotSelected()
        val next = compose.onNodeWithText("متابعة")
        next.performScrollTo().performClick()
        val experience = compose.onNodeWithText("أكثر من سنة")
        val equipment = compose.onNodeWithText("في المنزل بدون معدات")
        experience.assert(radio).performScrollTo().performClick()
        equipment.assert(radio).performScrollTo().performClick()
        compose.onNodeWithContentDescription("رجوع").performClick()
        compose.onNodeWithText("كم مرة في الأسبوع؟").assertIsDisplayed()
        range.assertIsSelected()
        next.performScrollTo().performClick()
        experience.assertIsSelected()
        equipment.assertIsSelected()
        next.performScrollTo().performClick()
        compose.onNodeWithText("القرار لاحقًا").performScrollTo().performClick()
        assertEquals(OnboardingResult(Frequency.FiveToSix, null, Equipment.Home), result)
    }
}
