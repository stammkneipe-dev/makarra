package dev.stammkneipe.makarra.auth

import android.net.Uri
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** #153: `startUrl` and `codeFrom`. */
@RunWith(RobolectricTestRunner::class)
class HandoffTest {
    @Test
    fun startUrlAsksForTheAndroidClient() {
        assertEquals(
            "https://makarra.stammkneipe.dev/auth/oidc/ory/start?client=android",
            Handoff.startUrl("https://makarra.stammkneipe.dev"),
        )
        assertEquals(
            "http://10.0.2.2:8787/auth/oidc/ory/start?client=android",
            Handoff.startUrl("http://10.0.2.2:8787/"),
        )
    }

    @Test
    fun codeFromTheFinishCallback() {
        assertEquals("abc123", Handoff.codeFrom(Uri.parse("makarra://auth/finish?code=abc123")))
    }

    @Test
    fun codeFromRejectsAnythingElse() {
        listOf(
            "https://auth/finish?code=abc",
            "makarra://evil/finish?code=abc",
            "makarra://auth/other?code=abc",
            "makarra://auth/finish/x?code=abc",
            "makarra://auth/finish",
            "makarra://auth/finish?code=",
            "makarra://auth/finish?state=abc",
        ).forEach { assertNull(Handoff.codeFrom(Uri.parse(it)), it) }
    }
}
