package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.MeasurementApi
import kotlinx.coroutines.flow.Flow

/** The coach routes the AI UI reads; split from [AppApi] so the graph can hand screens a small port. */
interface CoachApi {
    suspend fun aiStatus(): AiStatus

    suspend fun aiHistory(): AiHistory

    suspend fun aiClear(revoke: Boolean)

    suspend fun aiConsent(provider: AiProvider): AiReceipt

    suspend fun aiSend(
        text: String,
        answers: AiAnswers?,
        kickoff: Boolean = false,
    ): AiReply

    fun aiStream(
        text: String,
        answers: AiAnswers?,
        kickoff: Boolean = false,
    ): Flow<CoachEvent>

    suspend fun aiDecision(
        card: AiCard,
        accept: Boolean,
    ): AiReceipt
}

/** The one API port the app graph hands out: REST, measurements and coach; tests can substitute all three. */
interface AppApi :
    MakarraApi,
    MeasurementApi,
    CoachApi
