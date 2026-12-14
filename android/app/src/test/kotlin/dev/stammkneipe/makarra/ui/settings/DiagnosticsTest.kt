package dev.stammkneipe.makarra.ui.settings

import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "Über & Diagnose": the copied summary names versions, host and counts — never a token value,
 * an email or a user id.
 */
class DiagnosticsTest {
    private val labels =
        DiagnosticsLabels(
            title = "About",
            app = "App",
            watchApp = "Watch app",
            watchConnected = "Watch connected",
            server = "Server",
            lastSync = "Last sync",
            pending = "Pending",
            parked = "Parked",
            signIn = "Sign-in",
            os = "Android",
            device = "Device",
            copy = "Copy",
            copied = "Copied",
            unknown = "Unknown",
            unavailable = "Unavailable",
            never = "Never",
            connected = "Connected",
            notReachable = "Not reachable",
            appSession = "App session",
            apiKey = "API key",
            footer = "No secrets.",
        )

    private fun snapshot(kind: SignInKind = SignInKind.APP_SESSION) =
        DiagnosticsSnapshot(
            appVersion = "0.1.0",
            appBuild = 7,
            watchVersion = "0.1.0",
            watchSupported = true,
            watchConnected = true,
            serverHost = "makarra.stammkneipe.dev",
            lastSuccessfulSync = Instant.parse("2023-11-14T22:13:20Z"),
            pendingOutboxCount = 3,
            parkedOutboxCount = 1,
            signInKind = kind,
            osVersion = "16 (API 36)",
            deviceModel = "Google Pixel 9",
        )

    @Test
    fun summaryNamesVersionsHostAndSync() {
        val text = snapshot().summary(labels)

        assertTrue(text.contains("About\nApp: 0.1.0 (7)"))
        assertTrue(text.contains("Watch app: 0.1.0"))
        assertTrue(text.contains("Watch connected: Connected"))
        assertTrue(text.contains("Server: makarra.stammkneipe.dev"))
        assertTrue(text.contains("Pending: 3"))
        assertTrue(text.contains("Parked: 1"))
        assertTrue(text.contains("Sign-in: App session"))
        assertTrue(text.contains("Android: 16 (API 36)"))
        assertTrue(text.contains("Device: Google Pixel 9"))
        assertTrue(text.contains("2023"))
    }

    @Test
    fun summaryWithoutWatchOrSyncSaysSo() {
        val base = snapshot()
        val text =
            base
                .copy(watchVersion = null, watchSupported = false, watchConnected = false, lastSuccessfulSync = null)
                .summary(labels)

        assertTrue(text.contains("Watch app: Unavailable"))
        assertTrue(text.contains("Watch connected: Unavailable"))
        assertTrue(text.contains("Last sync: Never"))
    }

    @Test
    fun unsupportedWatchReadsUnavailableEvenWithAVersion() {
        val text = snapshot().copy(watchSupported = false).summary(labels)

        assertTrue(text.contains("Watch app: Unavailable"))
        assertTrue(text.contains("Watch connected: Unavailable"))
    }

    @Test
    fun summaryNeverContainsASecret() {
        val ft = "ft_" + "s".repeat(43)
        val stk = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)

        for (kind in SignInKind.entries) {
            val text = snapshot(kind).summary(labels)
            assertFalse(text.contains(ft), kind.toString())
            assertFalse(text.contains(stk), kind.toString())
            assertFalse(text.contains("ft_"), kind.toString())
            assertFalse(text.contains("stk_v1_"), kind.toString())
            assertFalse(text.contains("@"), kind.toString())
        }
        assertEquals(SignInKind.APP_SESSION, signInKindFor(ft))
        assertEquals(SignInKind.API_KEY, signInKindFor(stk))
        assertEquals(SignInKind.API_KEY, signInKindFor("  $stk\n"))
        assertEquals(SignInKind.UNKNOWN, signInKindFor(null))
        assertEquals(SignInKind.UNKNOWN, signInKindFor("hello"))
        assertTrue(snapshot(SignInKind.API_KEY).summary(labels).contains("API key"))
    }

    @Test
    fun hostIsHostOnly() {
        assertEquals("makarra.stammkneipe.dev", diagnosticsHost("https://makarra.stammkneipe.dev"))
        assertEquals("makarra.stammkneipe.dev", diagnosticsHost("https://makarra.stammkneipe.dev:8787/api"))
        assertEquals("10.0.2.2", diagnosticsHost("http://10.0.2.2:8787"))
        assertEquals("", diagnosticsHost("not a url"))
    }
}
