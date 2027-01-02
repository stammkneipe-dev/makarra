package dev.stammkneipe.makarra.ui.login

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import dev.stammkneipe.makarra.MakarraRoot
import dev.stammkneipe.makarra.auth.LoginError
import dev.stammkneipe.makarra.auth.SessionState
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class LoginScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val browser get() = compose.onNodeWithText("Anmelden oder registrieren")
    private val disclosure get() = compose.onNodeWithText("Mit API-Token anmelden")
    private val field get() = compose.onNode(hasSetTextAction())
    private val submit get() = compose.onNodeWithText("Token prüfen")
    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test
    fun restoringDoesNotOfferSignInUntilTheSessionIsResolved() {
        var session by mutableStateOf<SessionState>(SessionState.Restoring)
        var opened = 0
        compose.setContent {
            MakarraTheme { MakarraRoot(session, onBrowser = { opened++ }, onPaste = { error("Unexpected token") }) }
        }
        compose.onNodeWithContentDescription("Wird geladen").assertIsDisplayed()
        browser.assertDoesNotExist()
        disclosure.assertDoesNotExist()
        session = SessionState.SignedOut(null)
        compose.onNodeWithText("Anmelden").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        browser.assertHeightIsAtLeast(Dash.largeTarget).performClick()
        field.assertDoesNotExist()
        assertEquals(1, opened)
    }

    @Test
    fun collapsedTokenFormMasksInputAndForwardsTheOriginalTextOnlyOnSubmit() {
        val pasted = mutableListOf<String>()
        compose.setContent {
            MakarraTheme { LoginScreen(null, false, { error("Unexpected browser") }, { pasted += it }) }
        }
        field.assertDoesNotExist()
        disclosure.assertHeightIsAtLeast(Dash.touchTarget).performSemanticsAction(SemanticsActions.Expand)
        field.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        submit.assertIsNotEnabled()
        field.performTextReplacement("demo-only")
        disclosure.performSemanticsAction(SemanticsActions.Collapse)
        field.assertDoesNotExist()
        disclosure.performClick()
        assertEquals(emptyList(), pasted)
        submit.assertIsEnabled().performClick()
        field.performTextReplacement("second-demo")
        field.performImeAction()
        assertEquals(listOf("demo-only", "second-demo"), pasted)
    }

    @Test
    fun checkingDisablesBothMethodsAndNetworkFailureLeavesRetryAvailable() {
        var busy by mutableStateOf(false)
        var failure by mutableStateOf<LoginError?>(null)
        compose.setContent {
            MakarraTheme(darkTheme = true) { LoginScreen(failure, busy, {}, {}) }
        }
        disclosure.performClick()
        field.performTextReplacement("demo-only")
        busy = true
        browser.assertIsNotEnabled()
        compose.onNodeWithText("API-Token").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        submit.assertIsNotEnabled()
        compose.onNodeWithContentDescription("Anmeldung wird geprüft").assert(polite)
        busy = false
        failure = LoginError.Unreachable
        compose.onNodeWithText("Der Server ist nicht erreichbar", substring = true).assert(polite).assertIsDisplayed()
        browser.assertIsEnabled()
        submit.assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w320dp-h640dp")
    fun arabicWithLargeTextKeepsBothActionsReachable() {
        var opened = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme { LoginScreen(LoginError.NoBrowser, false, { opened++ }, {}) }
            }
        }
        compose
            .onNodeWithText("تسجيل الدخول أو إنشاء حساب")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, opened)
        compose.onNodeWithText("تسجيل الدخول برمز API").performScrollTo().performClick()
        field.performScrollTo().performTextReplacement("demo")
        compose
            .onNodeWithText("التحقق من الرمز")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
    }
}
