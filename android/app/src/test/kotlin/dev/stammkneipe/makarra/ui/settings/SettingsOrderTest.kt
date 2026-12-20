package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Tier
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.planning.Load
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Einstellungen in the order of iOS `SettingsView`: Profil, Training (with the catalog row), Hantelscheiben,
 * Erinnerung, Health, Konto, API-Token, Diagnose, Einführung, Abmelden. A tall window composes every item.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h6000dp")
class SettingsOrderTest {
    @get:Rule
    val compose = createComposeRule()

    private var signOuts = 0

    private val actions =
        object : SettingsActions {
            override fun saveProfile(
                original: Profile,
                displayName: String,
                heightText: String,
                target: Int,
            ) = Unit

            override fun warmups(on: Boolean) = Unit

            override fun keepScreenOn(on: Boolean) = Unit

            override fun reminder(on: Boolean) = Unit

            override fun revoke(id: String) = Unit

            override fun createToken() = Unit

            override fun export() = Unit

            override fun redeem(code: String) = Unit

            override fun delete() = Unit

            override fun signOut() {
                signOuts += 1
            }

            override fun dismiss() = Unit
        }

    private fun show(tier: Tier? = Tier.None) {
        val state =
            SettingsState(
                profile = Load.Ready(Profile("Alex", 182, 3, null)),
                tokens = Load.Ready(emptyList()),
                tier = tier,
                diagnostics = diagnostics,
            )
        compose.setContent {
            MakarraTheme {
                SettingsScreen(
                    state,
                    actions,
                    SettingsEntries(
                        catalog = { Text("Katalog-Zeile", Modifier.heightIn(min = 48.dp)) },
                        onboarding = { Text("Einführung-Zeile", Modifier.heightIn(min = 48.dp)) },
                        equipment = { Text("Ausstattung-Zeile", Modifier.heightIn(min = 48.dp)) },
                    ),
                )
            }
        }
    }

    private fun top(text: String): Float {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
        return node(text).fetchSemanticsNode().positionInRoot.y
    }

    private fun node(text: String): SemanticsNodeInteraction {
        val matches = compose.onAllNodes(hasText(text), useUnmergedTree = true)
        return matches.onFirst()
    }

    @Test
    fun sectionsFollowTheIosOrder() {
        show()
        val order =
            listOf(
                "Profil",
                "Aufwärmsätze vorschlagen",
                "Katalog-Zeile",
                "Bildschirm im Training an lassen",
                "Ausstattung-Zeile",
                "Hantelscheiben",
                "Erinnerung",
                "Sonntag 18 Uhr erinnern",
                "Health Connect",
                "Konto",
                "Stufe",
                "Daten exportieren",
                "Konto löschen",
                "API-Token",
                "Über & Diagnose",
                "Einführung-Zeile",
                "Abmelden",
                "Nur dieses Gerät meldet sich ab. Der Coach-Bot bleibt verbunden.",
            )
        // Positions are read from the top of a list that is tall enough to hold every item at once.
        val positions = order.map { top(it) }
        positions.zipWithNext().forEachIndexed { index, (above, below) ->
            assertTrue(above < below, "${order[index]} ($above) must sit above ${order[index + 1]} ($below)")
        }
        assertTrue(compose.onAllNodesWithTextCount("Mitgliedschaft") == 0, "the old Mitgliedschaft header is gone")
    }

    @Test
    fun anUnknownTierShowsNoRowLikeIos() {
        show(tier = null)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Daten exportieren"))

        assertEquals(0, compose.onAllNodesWithTextCount("Stufe"))
        assertEquals(0, compose.onAllNodesWithTextCount("Unbekannt"))
    }

    @Test
    fun abmeldenSignsOutWithoutAConfirmation() {
        show()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Abmelden"))
        node("Abmelden").performClick()

        assertEquals(1, signOuts)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().size

    private val diagnostics =
        DiagnosticsSnapshot(
            appVersion = "1.0",
            appBuild = 1,
            watchVersion = null,
            watchSupported = false,
            watchConnected = false,
            serverHost = "makarra.stammkneipe.dev",
            lastSuccessfulSync = null,
            pendingOutboxCount = 0,
            parkedOutboxCount = 0,
            signInKind = SignInKind.APP_SESSION,
            osVersion = "16",
            deviceModel = "Test",
        )
}
