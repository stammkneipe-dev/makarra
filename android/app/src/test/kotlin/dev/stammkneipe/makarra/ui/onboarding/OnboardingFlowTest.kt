package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.program
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Walks the intro: welcome, Health, the plan choice, then the self path to the suggested plan. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class OnboardingFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun next() = compose.onNodeWithText("Weiter").performScrollTo().performClick()

    private fun assertHeading(title: String) =
        compose
            .onNode(
                heading.and(
                    androidx.compose.ui.test
                        .hasText(title),
                ),
            ).assertIsDisplayed()

    @Test
    fun walksTheFlowAndOpensTheSuggestedPlan() {
        var requested = 0
        var result: OnboardingResult? = null
        var access by mutableStateOf<HealthAccess?>(HealthAccess.NotGranted)
        val programs = listOf(program("gzclp"), program("push-pull-beine-3", title = "PPL 3×"))
        compose.setContent {
            MakarraTheme {
                OnboardingFlow(
                    OnboardingInputs(programs, access),
                    OnboardingCallbacks(
                        requestHealth = {
                            requested += 1
                            access = HealthAccess.Granted(HealthPermissions.writable, emptySet())
                        },
                        skip = {},
                        finish = { result = it },
                        finishCoach = {},
                    ),
                )
            }
        }
        assertHeading("Willkommen bei Makarra")
        val coach = compose.onNodeWithText("Der KI-Coach", substring = true).assertIsDisplayed()
        val journal = compose.onNodeWithText("Makarra ist dein Trainingsbuch", substring = true)
        assertTrue(coach.getUnclippedBoundsInRoot().top < journal.getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Überspringen").assertIsDisplayed()
        next()
        assertHeading("Health Connect")
        compose.onNodeWithText("Überspringen").assertDoesNotExist()
        next()
        assertEquals(1, requested)
        compose.onNodeWithText("Verbunden", substring = true).assertIsDisplayed()
        next()
        assertHeading("Wie willst du planen?")
        compose.onNodeWithText("Selbst planen").performScrollTo().performClick()
        assertHeading("Wie oft pro Woche?")
        compose.onNodeWithText("3×").performClick()
        next()
        assertHeading("Erfahrung und Geräte")
        compose.onNodeWithText("Über ein Jahr").performClick()
        next()
        assertHeading("Dein Plan")
        compose.onNodeWithText("PPL 3×").assertIsDisplayed()
        compose.onNodeWithText("Plan ansehen").performScrollTo().performClick()
        assertEquals(OnboardingResult(Frequency.Three, "push-pull-beine-3"), result)
    }

    @Test
    fun withoutHealthConnectTheStepExplainsAndContinuesToThePlanChoice() {
        var requested = false
        compose.setContent {
            MakarraTheme {
                OnboardingFlow(
                    OnboardingInputs(emptyList(), HealthAccess.Unavailable),
                    OnboardingCallbacks({ requested = true }, {}, {}, {}),
                    start = OnboardingStep.Health,
                )
            }
        }
        compose.onNodeWithText("nicht verfügbar", substring = true).assertIsDisplayed()
        next()
        assertTrue(!requested)
        compose.onNodeWithText("Wie willst du planen?").assertIsDisplayed()
    }

    @Test
    fun withoutACoachTheChoiceFallsBackToSelfPlanning() {
        var result: OnboardingResult? = null
        compose.setContent {
            MakarraTheme {
                OnboardingFlow(
                    OnboardingInputs(emptyList(), HealthAccess.Unavailable),
                    OnboardingCallbacks({}, {}, { result = it }, {}),
                    start = OnboardingStep.PlanChoice,
                )
            }
        }
        compose.onNodeWithText("Wie willst du planen?").assertIsDisplayed()
        compose.onNodeWithText("nicht erreichbar", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Selbst planen").performClick()
        compose.onNodeWithText("Wie oft pro Woche?").assertIsDisplayed()
    }

    @Test
    fun healthStepWaitsForTheAccessReadBeforeOfferingTheSheet() {
        var requested = false
        var access by mutableStateOf<HealthAccess?>(null)
        compose.setContent {
            MakarraTheme {
                OnboardingFlow(
                    OnboardingInputs(emptyList(), access),
                    OnboardingCallbacks({ requested = true }, {}, {}, {}),
                    start = OnboardingStep.Health,
                )
            }
        }
        compose.onNodeWithContentDescription("Health Connect wird geprüft").assertIsDisplayed()
        compose.onNodeWithText("Weiter").assertDoesNotExist()
        access = HealthAccess.Unavailable
        compose.onNodeWithText("nicht verfügbar", substring = true).assertIsDisplayed()
        next()
        assertTrue(!requested)
    }

    @Test
    fun skipLeavesFromTheFirstStep() {
        var skipped = false
        compose.setContent {
            MakarraTheme {
                OnboardingFlow(OnboardingInputs(null, null), OnboardingCallbacks({}, { skipped = true }, {}, {}))
            }
        }
        compose.onNodeWithText("Überspringen").performClick()
        assertTrue(skipped)
    }
}
