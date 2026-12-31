package dev.stammkneipe.makarra.ui.ai

import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiHistory
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.AiReceipt
import dev.stammkneipe.makarra.network.AiReply
import dev.stammkneipe.makarra.network.AiStatus
import dev.stammkneipe.makarra.network.CoachApi
import dev.stammkneipe.makarra.network.CoachEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

internal class JournalCoachApi : CoachApi {
    val provider = AiProvider("test", "Demo", "US", "https://example.invalid", true)
    var available = true
    var consent = true
    var history = AiHistory(emptyList())
    val messages = mutableListOf<String>()
    val decisions = mutableListOf<Pair<AiCard, Boolean>>()
    val replies = MutableSharedFlow<CoachEvent>(extraBufferCapacity = 1)

    override suspend fun aiStatus() = AiStatus(available, consent, provider)

    override suspend fun aiHistory() = history

    override suspend fun aiClear(revoke: Boolean) {
        history = AiHistory(emptyList())
        if (revoke) consent = false
    }

    override suspend fun aiConsent(provider: AiProvider): AiReceipt {
        consent = provider == this.provider
        return AiReceipt(consent)
    }

    override suspend fun aiSend(
        text: String,
        answers: AiAnswers?,
        kickoff: Boolean,
    ): AiReply = error("Expected streaming")

    override fun aiStream(
        text: String,
        answers: AiAnswers?,
        kickoff: Boolean,
    ): Flow<CoachEvent> {
        messages += text
        return replies
    }

    override suspend fun aiDecision(
        card: AiCard,
        accept: Boolean,
    ): AiReceipt {
        decisions += card to accept
        return AiReceipt(true)
    }
}
