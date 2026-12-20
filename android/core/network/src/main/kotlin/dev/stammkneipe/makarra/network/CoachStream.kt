package dev.stammkneipe.makarra.network

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.ResponseBody

/** Why the coach could not answer (`coach_offline.reason`); a network failure maps to [ProviderError]. */
enum class CoachOffline {
    DailyLimit,
    ProviderLimit,
    ProviderError,
    ;

    companion object {
        fun of(reason: String?): CoachOffline =
            when (reason) {
                "daily_limit" -> DailyLimit
                "provider_limit" -> ProviderLimit
                else -> ProviderError
            }
    }
}

/** What the coach is doing before the first answer text arrives. */
enum class CoachStep { Thinking, Reading }

/** One event of `POST /api/coach/messages` with `Accept: text/event-stream` (coach stream contract). */
sealed interface CoachEvent {
    data class Status(
        val step: CoachStep,
    ) : CoachEvent

    data class Delta(
        val text: String,
    ) : CoachEvent

    data class Card(
        val card: AiCard,
    ) : CoachEvent

    data class Done(
        val reply: AiReply,
    ) : CoachEvent

    data class Failed(
        val reason: CoachOffline,
    ) : CoachEvent
}

@Serializable
private data class StatusData(
    val step: String,
)

@Serializable
private data class DeltaData(
    val text: String,
)

@Serializable
internal data class OfflineData(
    val code: String,
    val reason: String? = null,
)

@Serializable
internal data class OfflineEnvelope(
    @SerialName("error") val error: OfflineData,
)

/**
 * Server-Sent Events reader, one line at a time. A blank line ends an event; [feed] then returns it.
 * Unknown event names, unknown steps and malformed `data` are skipped so a newer worker cannot break
 * an older app.
 */
class CoachSseParser {
    private var event: String? = null
    private val data = StringBuilder()

    fun feed(line: String): CoachEvent? {
        if (line.isEmpty()) return flush()
        val value = line.substringAfter(':', "").removePrefix(" ")
        when (line.substringBefore(':')) {
            "event" -> event = value
            "data" -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(value)
            }
        }
        return null
    }

    /** Emits a trailing event a server closed without the final blank line. */
    fun finish(): CoachEvent? = flush()

    private fun flush(): CoachEvent? {
        val name = event
        val body = data.toString()
        event = null
        data.setLength(0)
        if (name == null || body.isEmpty()) return null
        return try {
            decode(name, body)
        } catch (ignored: SerializationException) {
            // A malformed event is dropped; the stream goes on.
            null
        } catch (ignored: IllegalArgumentException) {
            // Same for a JSON shape the decoder rejects.
            null
        }
    }

    private fun decode(
        name: String,
        body: String,
    ): CoachEvent? =
        when (name) {
            "status" ->
                when (MakarraJson.decodeFromString(StatusData.serializer(), body).step) {
                    "thinking" -> CoachEvent.Status(CoachStep.Thinking)
                    "reading" -> CoachEvent.Status(CoachStep.Reading)
                    else -> null
                }
            "delta" -> CoachEvent.Delta(MakarraJson.decodeFromString(DeltaData.serializer(), body).text)
            "card" -> CoachEvent.Card(MakarraJson.decodeFromString(AiCard.serializer(), body))
            "done" -> CoachEvent.Done(MakarraJson.decodeFromString(AiReply.serializer(), body))
            "error" -> {
                val offline = MakarraJson.decodeFromString(OfflineData.serializer(), body)
                CoachEvent.Failed(CoachOffline.of(offline.reason))
            }
            else -> null
        }
}

/** A 2xx coach body: SSE events, or one [CoachEvent.Done] from a worker that still answers JSON. */
internal fun coachReply(body: ResponseBody): Flow<CoachEvent> =
    flow {
        val type = body.contentType()
        if (type?.subtype != "event-stream") {
            emit(CoachEvent.Done(MakarraJson.decodeFromString(AiReply.serializer(), body.string())))
            return@flow
        }
        val parser = CoachSseParser()
        val source = body.source()
        var ended = false
        while (!ended) {
            val line = source.readUtf8Line()
            val event = if (line == null) parser.finish() else parser.feed(line)
            if (event != null) emit(event)
            ended = line == null || event is CoachEvent.Done || event is CoachEvent.Failed
            if (line == null && !(event is CoachEvent.Done || event is CoachEvent.Failed)) {
                emit(CoachEvent.Failed(CoachOffline.ProviderError))
            }
        }
    }

/** The reason of a `coach_offline` error body, or null for any other body. */
internal fun coachOffline(body: String): CoachOffline? =
    try {
        MakarraJson
            .decodeFromString(OfflineEnvelope.serializer(), body)
            .error
            .takeIf { it.code == "coach_offline" }
            ?.let { CoachOffline.of(it.reason) }
    } catch (ignored: SerializationException) {
        // Not a coach_offline body; the status decides.
        null
    } catch (ignored: IllegalArgumentException) {
        // Same for a JSON shape the decoder rejects.
        null
    }
