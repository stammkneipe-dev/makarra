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
    const val TYPING = "chat-typing"
    const val FOLLOWUP = "chat-followup"
    const val REPLACED = "chat-replaced"

    val all = setOf(IDLE, STREAMING, CARD, ERROR, TYPING, FOLLOWUP, REPLACED)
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
    val pending = model.chat.pending
    LaunchedEffect(pending) {
        // One follow-up while the first card waits, as a user asking about it would.
        if (pending == null ||
            model.chat.turns.size != 1 ||
            scene !in setOf(CoachScenes.FOLLOWUP, CoachScenes.REPLACED)
        ) {
            return@LaunchedEffect
        }
        model.draft = followup(scene)
        model.send()
    }
    AiScreen(model, {}, {})
}

private fun followup(scene: String) =
    when {
        scene == CoachScenes.REPLACED -> if (demoEn) "Make it 81.2 kg." else "Lieber 81,2 kg."
        demoEn -> "Why today?"
        else -> "Warum heute?"
    }

private fun prompt() = if (demoEn) "Plan my week, three days in the gym." else "Plan meine Woche, drei Tage im Studio."

private class CoachFake(
    private val scene: String,
) : Interceptor {
    private var sent = 0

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
            path.endsWith("/history") -> builder.json("""{"turns":[]}""")
            path.endsWith("/confirm") || path.endsWith("/dismiss") -> builder.json("""{"ok":true}""")
            scene == CoachScenes.ERROR ->
                builder.code(503).json("""{"error":{"code":"coach_offline","reason":"provider_limit","retryAfter":30}}""")
            scene == CoachScenes.STREAMING -> builder.body(openStream(partial = true)).build()
            scene == CoachScenes.TYPING -> builder.body(openStream(partial = false)).build()
            else -> builder.body(reply(sent++).toResponseBody(SSE)).build()
        }
    }

    private fun Response.Builder.json(body: String) = body(body.toResponseBody(JSON)).build()

    /** A status and a whitespace delta keep the dots; [partial] adds half an answer. The stream stays open. */
    private fun openStream(partial: Boolean): okhttp3.ResponseBody {
        val pipe = Pipe(MAX_BUFFER)
        val sink = pipe.sink.buffer()
        sink.writeUtf8(event("status", """{"step":"reading","tool":"list_plans"}"""))
        sink.writeUtf8(event("delta", """{"text":" \n"}"""))
        if (partial) sink.writeUtf8(event("delta", text(STREAM_DE, STREAM_EN)))
        sink.flush()
        return pipe.source.buffer().asResponseBody(SSE)
    }

    private fun reply(index: Int): String =
        when {
            index == 0 -> legacyCard(if (demoEn) "81.4" else "81,4", "demo")
            scene == CoachScenes.REPLACED -> legacyCard(if (demoEn) "81.2" else "81,2", "demo-2")
            else -> {
                val answer =
                    if (demoEn) {
                        "Morning weight is the most comparable: after the toilet, before breakfast."
                    } else {
                        "Morgens ist der Wert am vergleichbarsten: nach dem Klo, vor dem Frühstück."
                    }
                event("delta", """{"text":"$answer"}""") + event("done", """{"text":"$answer","card":null}""")
            }
        }

    /** The old server shape: the summary arrives as the last delta and as the whole final text. */
    private fun legacyCard(
        kg: String,
        token: String,
    ): String {
        val summary = if (demoEn) "Bodyweight $kg kg today" else "Körpergewicht $kg kg heute"
        val card =
            """{"kind":"tool","title":"${if (demoEn) "Log bodyweight" else "Körpergewicht eintragen"}",""" +
                """"summary":"$summary","destructive":false,"token":"$token"}"""
        val answer = if (demoEn) "Got it. Shall I log **$kg kg** for today?" else "Alles klar. Soll ich **$kg kg** für heute eintragen?"
        return event("delta", """{"text":"$answer\n\n"}""") + event("delta", """{"text":"$summary"}""") +
            event("card", card) + event("done", """{"text":"$summary","card":$card}""")
    }

    private fun text(
        de: String,
        en: String,
    ) = """{"text":"${if (demoEn) en else de}"}"""

    private fun event(
        name: String,
        data: String,
    ) = "event: $name\ndata: $data\n\n"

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
