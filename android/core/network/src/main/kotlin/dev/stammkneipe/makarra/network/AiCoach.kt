package dev.stammkneipe.makarra.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

@Serializable
data class AiProvider(
    val id: String,
    val name: String,
    val region: String,
    val privacy: String,
    val zdr: Boolean,
)

@Serializable
data class AiStatus(
    val available: Boolean,
    val consent: Boolean,
    val provider: AiProvider?,
)

@Serializable
data class AiTurn(
    val message: String,
    val reply: String,
)

@Serializable
data class AiHistory(
    val turns: List<AiTurn>,
)

@Serializable
data class AiCard(
    val kind: String,
    val summary: String,
    val destructive: Boolean,
    val token: String,
    /** Action label for `kind: "tool"` cards; absent on plan kinds and on old workers. */
    val title: String? = null,
)

@Serializable
data class AiReply(
    val text: String,
    val card: AiCard?,
)

@Serializable
data class AiReceipt(
    val ok: Boolean,
)

data class AiAnswers(
    val frequency: Int,
    val equipment: String,
    val target: Int,
)

internal fun messageBody(
    text: String,
    answers: AiAnswers?,
    kickoff: Boolean = false,
): JsonObject =
    buildJsonObject {
        put("id", UUID.randomUUID().toString())
        put("message", text)
        if (answers != null) {
            putJsonObject("onboarding") {
                put("frequency", answers.frequency)
                put("equipment", answers.equipment)
                put("target", answers.target)
            }
        }
        if (kickoff) put("kickoff", "onboarding")
    }
