package dev.stammkneipe.makarra.auth

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.AppGraph
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.widget.WidgetSnapshot
import dev.stammkneipe.makarra.widget.WidgetSnapshotStore
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * #153 on MockWebServer through the real [AppGraph] (OkHttp, Room in memory, a [MemoryTokenStore]):
 * exchange then profile saves; 401 clears token, draft, mirror, and outbox.
 */
@RunWith(RobolectricTestRunner::class)
class SessionTest {
    private val server = MockWebServer()
    private val tokens = MemoryTokenStore()
    private lateinit var db: MakarraDatabase
    private lateinit var graph: AppGraph

    private val key = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)
    private val ft = "ft_" + "a".repeat(43)
    private val profile =
        """{"display_name":"Henry","height_cm":180,"weekly_strength_target":3,"latest_bodyweight":null}"""
    private val unauthorized = """{"error":{"code":"unauthorized","message":"The login code is unknown or used."}}"""

    @Before
    fun start() {
        server.start()
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MakarraDatabase::class.java)
                .build()
        val baseUrl = server.url("/").toString().trimEnd('/')
        graph = AppGraph(ApplicationProvider.getApplicationContext(), tokens, baseUrl, db)
    }

    @After
    fun stop() {
        graph.close()
        server.close()
    }

    private fun json(
        body: String,
        code: Int = 200,
    ) = server.enqueue(
        MockResponse
            .Builder()
            .code(code)
            .body(body)
            .build(),
    )

    @Test
    fun exchangeThenProfileSavesTheKey() =
        runTest {
            json("""{"token":"$key"}""")
            json(profile)

            graph.session.finishHandoff("code-1")

            assertEquals(key, tokens.token)
            assertEquals("Henry", assertIs<SessionState.SignedIn>(graph.session.state.value).profile.displayName)
            val exchange = server.takeRequest()
            assertEquals("/auth/app/exchange", exchange.url.encodedPath)
            assertNull(exchange.headers["Authorization"])
            val body = exchange.body?.utf8().orEmpty()
            assertEquals(true, body.contains("\"code\":\"code-1\""), body)
            assertEquals(true, body.contains("\"device_name\":\""), body)
            val check = server.takeRequest()
            assertEquals("/api/profile", check.url.encodedPath)
            assertEquals("Bearer $key", check.headers["Authorization"])
        }

    @Test
    fun aUsedCodeShowsCodeRejectedAndSavesNothing() =
        runTest {
            json(unauthorized, code = 401)

            graph.session.finishHandoff("used")

            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(LoginError.CodeRejected), graph.session.state.value)
        }

    @Test
    fun theSameCodeTwiceExchangesOnce() =
        runTest {
            json(unauthorized, code = 401)

            graph.session.finishHandoff("again")
            graph.session.finishHandoff("again")

            assertEquals(1, server.requestCount)
        }

    @Test
    fun anFtFromTheHandoffIsNotSaved() =
        runTest {
            json("""{"token":"$ft"}""")

            graph.session.finishHandoff("ios-shaped")

            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(LoginError.CodeRejected), graph.session.state.value)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun aKeyTheProfileRefusesIsNotSaved() =
        runTest {
            json("""{"token":"$key"}""")
            json(unauthorized, code = 401)

            graph.session.finishHandoff("code-2")

            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(LoginError.CodeRejected), graph.session.state.value)
        }

    @Test
    fun pasteChecksProfileThenSaves() =
        runTest {
            json(profile)

            graph.session.signInWithToken("  $ft ")

            assertEquals(ft, tokens.token)
            assertEquals("Bearer $ft", server.takeRequest().headers["Authorization"])
            assertIs<SessionState.SignedIn>(graph.session.state.value)
        }

    @Test
    fun pasteOfAWrongLengthFtCallsNoNetwork() =
        runTest {
            graph.session.signInWithToken(ft.dropLast(1))

            assertEquals(0, server.requestCount)
            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(LoginError.InvalidToken), graph.session.state.value)
        }

    @Test
    fun pasteOfARevokedTokenShowsTokenInvalid() =
        runTest {
            json(unauthorized, code = 401)

            graph.session.signInWithToken(key)

            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(LoginError.InvalidToken), graph.session.state.value)
        }

    @Test
    fun aDroppedConnectionShowsUnreachable() =
        runTest {
            server.close()

            graph.session.signInWithToken(key)

            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(LoginError.Unreachable), graph.session.state.value)
        }

    @Test
    fun signOutClearsTheWidgetSnapshot() =
        runTest {
            val store = WidgetSnapshotStore(ApplicationProvider.getApplicationContext())
            store.write(WidgetSnapshot(2, 3, 82.4, -0.3))

            graph.session.signOut()

            assertNull(store.read(), "The previous account's weight must not survive sign-out")
            graph.widgets.week(WeeksResponse(target = 3, weeks = emptyList()))
            assertNull(store.read(), "A late refresh must not recreate a signed-out account's snapshot")
        }

    @Test
    fun unauthorizedClearsTokenDraftMirrorAndOutbox() =
        runTest {
            tokens.token = key
            json(profile)
            graph.session.restore()
            json(profile)
            graph.mirror.refreshProfile()
            graph.drafts.save(graph.reducer.free(CalendarDate("2026-12-08"), "app-1", "Push", Instant.EPOCH))
            graph.outbox.enqueue(OutboxEntry(LocalId("o1"), OutboxKind.CreateSession, "{}", Instant.EPOCH, 0))
            assertNotNull(graph.mirror.profile())

            json(unauthorized, code = 401)
            assertFailsWith<ApiFailure.Unauthorized> { graph.session.authorized { it.weeks() } }

            assertNull(tokens.token)
            assertNull(graph.drafts.load())
            assertNull(graph.mirror.profile())
            assertEquals(emptyList(), graph.outbox.pending())
            assertEquals(SessionState.SignedOut(null), graph.session.state.value)
        }

    @Test
    fun coldStartWithAStoredTokenSignsIn() =
        runTest {
            tokens.token = key
            json(profile)

            graph.session.restore()

            assertIs<SessionState.SignedIn>(graph.session.state.value)
            assertEquals(key, tokens.token)
        }

    @Test
    fun coldStartOfflineKeepsTheTokenAndTheDraft() =
        runTest {
            tokens.token = key
            graph.drafts.save(graph.reducer.free(CalendarDate("2026-12-08"), "app-1", "Push", Instant.EPOCH))
            server.close()

            graph.session.restore()

            assertEquals(SessionState.Offline, graph.session.state.value)
            assertEquals(key, tokens.token)
            assertNotNull(graph.drafts.load())
        }

    @Test
    fun coldStartWithARevokedTokenSignsOut() =
        runTest {
            tokens.token = key
            json(unauthorized, code = 401)

            graph.session.restore()

            assertNull(tokens.token)
            assertEquals(SessionState.SignedOut(null), graph.session.state.value)
        }

    @Test
    fun coldStartWithoutATokenIsSignedOutWithoutARequest() =
        runTest {
            graph.session.restore()

            assertEquals(0, server.requestCount)
            assertEquals(SessionState.SignedOut(null), graph.session.state.value)
        }

    @Test
    fun aSecondSaveOfTheSameKeyIsHarmless() =
        runTest {
            json(profile)
            json(profile)

            graph.session.signInWithToken(key)
            graph.session.signInWithToken(key)

            assertEquals(key, tokens.token)
            assertEquals(2, tokens.saves)
        }
}
