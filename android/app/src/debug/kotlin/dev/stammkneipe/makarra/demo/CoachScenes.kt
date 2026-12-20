package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.ClientVersion
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import dev.stammkneipe.makarra.ui.ai.AiModel
import dev.stammkneipe.makarra.ui.ai.AiScreen
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Pipe
import okio.buffer

/** Debug-only coach chat scenes. A fake OkHttp interceptor answers; no call leaves the device. */
internal object CoachScenes {
    const val IDLE = "chat-idle"
    const val STREAMING = "chat-streaming"
    const val CARD = "chat-card"
    const val ERROR = "chat-error"

    val all = setOf(IDLE, STREAMING, CARD, ERROR)
}

@Composable
internal fun CoachScene(scene: String) {
    val scope = rememberCoroutineScope()
    val model =
        remember(scene) {
            val client = OkHttpClient.Builder().addInterceptor(CoachFake(scene)).build()
            val api = OkHttpMakarraApi("https://demo.invalid", { "demo" }, { "de" }, ClientVersion.phone("0.0.0", "0"), client = client)
            val start = AiAnswers(3, "Gym", 3).takeIf { scene != CoachScenes.IDLE }
            AiModel(api, scope, prompt(), start)
        }
    LaunchedEffect(model) { model.load() }
    AiScreen(model, {}, {})
}

private fun prompt() = if (demoEn) "Plan my week, three days in the gym." else "Plan meine Woche, drei Tage im Studio."

private class CoachFake(
    private val scene: String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        val builder =
            Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .message("OK")
                .code(200)
        return when {
            path.endsWith("/status") -> builder.json(STATUS)
            path.endsWith("/history") -> builder.json(if (scene == CoachScenes.IDLE) idleHistory() else """{"turns":[]}""")
            scene == CoachScenes.ERROR ->
                builder.code(503).json("""{"error":{"code":"coach_offline","reason":"provider_limit","retryAfter":30}}""")
            scene == CoachScenes.STREAMING -> builder.body(openStream()).build()
            else -> builder.body(cardStream().toResponseBody(SSE)).build()
        }
    }

    private fun Response.Builder.json(body: String) = body(body.toResponseBody(JSON)).build()

    /** Two deltas, then the stream stays open: the bubble keeps the half answer. */
    private fun openStream(): okhttp3.ResponseBody {
        val pipe = Pipe(MAX_BUFFER)
        val sink = pipe.sink.buffer()
        sink.writeUtf8(event("status", """{"step":"reading","tool":"list_plans"}"""))
        sink.writeUtf8(event("delta", text(STREAM_DE, STREAM_EN)))
        sink.flush()
        return pipe.source.buffer().asResponseBody(SSE)
    }

    private fun cardStream(): String {
        val card =
            """{"kind":"tool","title":"${if (demoEn) "Log bodyweight" else "Körpergewicht eintragen"}",""" +
                """"summary":"${if (demoEn) "Bodyweight 81.4 kg today" else "Körpergewicht 81,4 kg heute"}",""" +
                """"destructive":false,"token":"demo"}"""
        val answer = if (demoEn) "Got it. Shall I log **81.4 kg** for today?" else "Alles klar. Soll ich **81,4 kg** für heute eintragen?"
        return event("delta", """{"text":"$answer"}""") + event("card", card) + event("done", """{"text":"$answer","card":$card}""")
    }

    private fun text(
        de: String,
        en: String,
    ) = """{"text":"${if (demoEn) en else de}"}"""

    private fun event(
        name: String,
        data: String,
    ) = "event: $name\ndata: $data\n\n"

    private fun idleHistory(): String {
        val q = if (demoEn) "When is my next workout?" else "Wann ist mein nächstes Training?"
        val a =
            if (demoEn) {
                "Your next workout is **Upper body A** on Monday.\\n- Bench press 3×8\\n- Rows 3×10"
            } else {
                "Dein nächstes Training ist **Oberkörper A** am Montag.\\n- Bankdrücken 3×8\\n- Rudern 3×10"
            }
        return """{"turns":[{"message":"$q","reply":"$a"}]}"""
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val SSE = "text/event-stream".toMediaType()
        const val MAX_BUFFER = 65_536L
        const val PROVIDER = """{"id":"demo","name":"Demo","region":"EU","privacy":"https://example.invalid","zdr":true}"""
        const val STATUS = """{"available":true,"consent":true,"provider":$PROVIDER}"""
        const val STREAM_DE =
            "Gute Idee. Für drei Tage im Studio passt ein **Ganzkörperplan**:\\n- Montag: Kniebeuge, Bankdrücken\\n- Mittwoch: "
        const val STREAM_EN = "Good idea. For three gym days a **full-body plan** fits:\\n- Monday: squat, bench press\\n- Wednesday: "
    }
}
