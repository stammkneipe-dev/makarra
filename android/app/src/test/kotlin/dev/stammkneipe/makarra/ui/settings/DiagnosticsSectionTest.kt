package dev.stammkneipe.makarra.ui.settings

import android.content.ClipboardManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.ui.MakarraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The "Über & Diagnose" section over a snapshot: the rows render and "Kopieren" copies the summary. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h1600dp")
class DiagnosticsSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val snapshot =
        DiagnosticsSnapshot(
            appVersion = "0.1.0",
            appBuild = 7,
            watchVersion = null,
            watchSupported = false,
            watchConnected = false,
            serverHost = "makarra.stammkneipe.dev",
            lastSuccessfulSync = Instant.parse("2026-12-08T18:00:00Z"),
            pendingOutboxCount = 0,
            parkedOutboxCount = 0,
            signInKind = SignInKind.APP_SESSION,
            osVersion = "16 (API 36)",
            deviceModel = "Google Pixel 9",
        )

    @Test
    fun sectionShowsTheFieldsAndCopiesTheSummary() {
        compose.setContent {
            MakarraTheme {
                DiagnosticsContent(snapshot)
            }
        }

        compose.onNodeWithTag("settings-diagnostics").assertIsDisplayed()
        compose.onNodeWithText("0.1.0 (7)").assertIsDisplayed()
        compose.onNodeWithText("makarra.stammkneipe.dev").assertIsDisplayed()
        // Both watch rows read "Nicht verfügbar" while unsupported.
        assertTrue(compose.onAllNodesWithText("Nicht verfügbar").fetchSemanticsNodes().size == 2)
        compose.onNodeWithText("App-Sitzung").assertIsDisplayed()

        compose.onNodeWithTag("settings-diagnostics-copy").performClick()
        compose.onNodeWithText("Kopiert").assertIsDisplayed()

        val clipboard =
            ApplicationProvider
                .getApplicationContext<android.app.Application>()
                .getSystemService(ClipboardManager::class.java)
        val copied =
            clipboard.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue(copied.contains("Über & Diagnose"), copied)
        assertTrue(copied.contains("Server: makarra.stammkneipe.dev"), copied)
        assertTrue(copied.contains("App: 0.1.0 (7)"), copied)
        assertFalse(copied.contains("@"))
    }
}
