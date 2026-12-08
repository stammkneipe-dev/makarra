package dev.stammkneipe.makarra

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.auth.MemoryTokenStore
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.ui.MakarraTheme
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Phase 4 exit on a device: paste a token, `GET /api/profile` answers, the shell opens on Kraft.
 * The server is an OkHttp interceptor: debug cleartext is allowed for `10.0.2.2` only, so an on-device
 * MockWebServer over http is refused. Robolectric `SessionTest` covers MockWebServer.
 */
class LoginPasteTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val tokens = MemoryTokenStore()
    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val seen = mutableListOf<String>()

    private val server =
        Interceptor { chain ->
            val request = chain.request()
            seen += "${request.url.encodedPath} ${request.header("Authorization")}"
            val (code, body) =
                if (request.header("Authorization") == "Bearer $key") {
                    200 to """{"display_name":"Henry","height_cm":null,"weekly_strength_target":3,"latest_bodyweight":null}"""
                } else {
                    401 to """{"error":{"code":"unauthorized","message":"no"}}"""
                }
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }

    private val db = Room.inMemoryDatabaseBuilder(context, MakarraDatabase::class.java).build()
    private val graph =
        AppGraph(context, tokens, "https://makarra.test", db, OkHttpClient.Builder().addInterceptor(server).build())

    @After
    fun close() = graph.close()

    private fun show() {
        runBlocking { graph.session.restore() }
        compose.setContent {
            MakarraTheme {
                val state by graph.session.state.collectAsStateWithLifecycle()
                MakarraRoot(
                    state,
                    onBrowser = {},
                    onPaste = { raw -> runBlocking { graph.session.signInWithToken(raw) } },
                )
            }
        }
    }

    @Test
    fun pasteSignsInAndOpensKraft() {
        show()

        compose.onNodeWithText(context.getString(R.string.login_token_section)).performClick()
        compose.onNodeWithText(context.getString(R.string.login_token_label)).performTextInput(key)
        compose.onNodeWithText(context.getString(R.string.login_token_submit)).performClick()

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(context.getString(R.string.destination_kraft)).fetchSemanticsNodes().size == 2
        }
        assertEquals(key, tokens.token)
        assertEquals(listOf("/api/profile Bearer $key"), seen)
    }

    @Test
    fun aMalformedPasteShowsTokenInvalidWithoutARequest() {
        show()

        compose.onNodeWithText(context.getString(R.string.login_token_section)).performClick()
        compose.onNodeWithText(context.getString(R.string.login_token_label)).performTextInput("ft_short")
        compose.onNodeWithText(context.getString(R.string.login_token_submit)).performClick()

        compose.onNodeWithText(context.getString(R.string.login_error_token)).assertExists()
        assertNull(tokens.token)
        assertEquals(emptyList(), seen)
    }
}
