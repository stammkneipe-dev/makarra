package dev.stammkneipe.makarra.ui.ai

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiHistory
import dev.stammkneipe.makarra.network.AiReply
import dev.stammkneipe.makarra.network.AiTurn
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.CoachStep
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class CoachJournalTest {
    @get:Rule
    val compose = createComposeRule()

    private val api = JournalCoachApi()
    private val field get() = compose.onNode(hasSetTextAction())
    private val send get() = compose.onNodeWithContentDescription("Senden")

    private fun show(fontScale: Float = 1f) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            val model = remember { AiModel(api, scope, "", null) }
            LaunchedEffect(model) { model.load() }
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MakarraTheme { AiScreen(model, close = null, finish = {}) }
            }
        }
    }

    private fun ask(text: String) {
        field.performTextReplacement(text)
        send.performClick()
    }

    private fun emit(event: CoachEvent) {
        compose.runOnIdle { assertTrue(api.replies.tryEmit(event)) }
    }

    @Test
    fun suggestionsPrefillTheOriginalPromptsWithoutSending() {
        show()
        send.assertIsNotEnabled()
        compose.onNodeWithText("Training planen").performClick()
        field.assertTextContains("Schlag mir einen Trainingsplan vor. ").performTextClearance()
        compose.onNodeWithText("Plan bearbeiten").performClick()
        field.assertTextContains("Plan bearbeiten: ").performTextClearance()
        val next = "Wann ist mein nächstes Training?"
        compose.onNodeWithText(next).performClick()
        field.assertTextContains(next)
        send.assertIsEnabled()
        assertTrue(api.messages.isEmpty())
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w320dp-h640dp")
    fun arabicPromptRemainsReachableWithLargeText() {
        show(fontScale = 1.6f)
        val next = "متى موعد تمريني القادم؟"
        compose
            .onNodeWithText(next)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        field.assertIsDisplayed().assertTextContains(next)
        compose
            .onNodeWithContentDescription("إرسال")
            .assertWidthIsAtLeast(Dash.touchTarget)
            .assertHeightIsAtLeast(Dash.touchTarget)
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle { assertEquals(listOf(next), api.messages) }
    }

    @Test
    fun rejectsOversizeDraftAndSendsExactlyAtTheLimit() {
        show()
        val message = "a".repeat(1000)
        field.performTextReplacement(message)
        field.performTextReplacement(message + "b")
        send.performClick()
        compose.runOnIdle { assertEquals(listOf(message), api.messages) }
    }

    @Test
    fun streamingKeepsHistoryAndDraftButBlocksAnotherSend() {
        api.history = AiHistory(listOf(AiTurn("Gestern?", "Kniebeugen.")))
        show()
        ask("Heute?")
        emit(CoachEvent.Status(CoachStep.Reading))
        compose.onNodeWithContentDescription("Coach schreibt, Schaut in deine Daten …").assertIsDisplayed()
        emit(CoachEvent.Delta("**Rudern**"))
        compose.onNodeWithText("Rudern").assertIsDisplayed()
        compose.onNodeWithText("Kniebeugen.").assertIsDisplayed()
        field.performTextReplacement("Wie viel?")
        send.assertIsNotEnabled()
        emit(CoachEvent.Done(AiReply("**Rudern** am Kabel.", null)))
        compose.onNodeWithText("Rudern am Kabel.").assertIsDisplayed()
        field.assertTextContains("Wie viel?")
        send.assertIsEnabled()
    }

    @Test
    fun pendingPlanAllowsFollowUpAndBecomesAnExpandableReceipt() {
        val card = AiCard("start", "Drei Tage", destructive = false, token = "demo")
        show()
        ask("Neuer Plan")
        emit(CoachEvent.Done(AiReply("", card)))
        compose.onNodeWithText("Nachfragen oder ändern").assertIsDisplayed()
        ask("Wann?")
        val accept = compose.onNodeWithText("Diesen Plan starten")
        accept.assertIsNotEnabled()
        emit(CoachEvent.Done(AiReply("Montag.", null)))
        accept.assertIsEnabled().performClick()
        compose.onNodeWithText("Drei Tage").assertDoesNotExist()
        val receipt = compose.onNodeWithText("Änderung gespeichert")
        receipt.performClick()
        compose.onNodeWithText("Drei Tage").assertIsDisplayed()
        receipt.performClick()
        compose.onNodeWithText("Drei Tage").assertDoesNotExist()
        assertEquals(listOf(card to true), api.decisions)
    }

    @Test
    fun destructiveSwitchCanBeDismissedWithoutAccepting() {
        val card = AiCard("start", "Neuer Plan", destructive = true, token = "demo")
        show()
        ask("Wechseln?")
        emit(CoachEvent.Done(AiReply("Andere Woche.", card)))
        compose.onNodeWithText("Laufenden Plan beenden und wechseln").assertIsDisplayed()
        compose.onNodeWithText("Verwerfen").performClick()
        compose.onNodeWithText("Vorschlag verworfen").assertIsDisplayed()
        assertEquals(listOf(card to false), api.decisions)
    }

    @Test
    fun retryReplaysTheFailedTurnAndLeavesTheDraftAlone() {
        show()
        ask("Wie viele Sätze?")
        emit(CoachEvent.Failed(CoachOffline.ProviderLimit))
        compose.onNodeWithText("Der Coach ist gerade ausgelastet.", substring = true).assertIsDisplayed()
        field.performTextReplacement("Mein Entwurf")
        compose.onNodeWithText("Nochmal").performClick()
        emit(CoachEvent.Done(AiReply("Drei.", null)))
        compose.onNodeWithText("Drei.").assertIsDisplayed()
        compose.onNodeWithText("Nochmal").assertDoesNotExist()
        field.assertTextContains("Mein Entwurf")
        assertEquals(listOf("Wie viele Sätze?", "Wie viele Sätze?"), api.messages)
    }

    @Test
    fun offlineRetryRequiresConsentBeforeShowingTheComposer() {
        api.available = false
        api.consent = false
        show()
        field.assertDoesNotExist()
        api.available = true
        compose.onNodeWithText("Erneut versuchen").performClick()
        compose.onNodeWithText("Demo · US").assertIsDisplayed()
        field.assertDoesNotExist()
        compose.onNodeWithText("Einwilligen und fortfahren").performScrollTo().performClick()
        field.assertIsDisplayed()
        assertTrue(api.consent)
    }

    @Test
    fun menuKeepsClearingHistorySeparateFromRevocation() {
        api.history = AiHistory(listOf(AiTurn("Gestern?", "Rudern.")))
        show()
        val options = compose.onNodeWithContentDescription("Chat und Datenschutz")
        options.performClick()
        compose.onNodeWithText("Chat löschen").performClick()
        compose.onNodeWithText("Rudern.").assertDoesNotExist()
        field.assertIsDisplayed()
        options.performClick()
        compose.onNodeWithText("Einwilligung widerrufen").performClick()
        field.assertDoesNotExist()
        compose.onNodeWithText("Einwilligen und fortfahren").assertIsDisplayed()
    }
}
