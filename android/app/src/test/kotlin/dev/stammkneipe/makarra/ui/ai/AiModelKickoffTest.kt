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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The intro sends the onboarding kickoff exactly once, and only after consent. */
class AiModelKickoffTest {
    private val provider =
        AiProvider(
            id = "https://ai-gateway.vercel.sh/v1",
            name = "Vercel",
            region = "US",
            privacy = "https://example.invalid",
            zdr = true,
        )

    private inner class FakeCoach : CoachApi {
        var consented = false
        val kickoffs = mutableListOf<String>()

        override suspend fun aiStatus(): AiStatus = AiStatus(available = true, consent = consented, provider = provider)

        override suspend fun aiHistory(): AiHistory = AiHistory(emptyList())

        override suspend fun aiClear(revoke: Boolean) {
            consented = false
        }

        override suspend fun aiConsent(provider: AiProvider): AiReceipt {
            consented = true
            return AiReceipt(ok = true)
        }

        override suspend fun aiSend(
            text: String,
            answers: AiAnswers?,
            kickoff: Boolean,
        ): AiReply = reply(kickoff)

        override fun aiStream(
            text: String,
            answers: AiAnswers?,
            kickoff: Boolean,
        ): Flow<CoachEvent> {
            if (kickoff) kickoffs += text
            return flowOf(CoachEvent.Done(reply(kickoff)))
        }

        override suspend fun aiDecision(
            card: AiCard,
            accept: Boolean,
        ): AiReceipt = AiReceipt(ok = true)

        private fun reply(kickoff: Boolean): AiReply =
            if (kickoff) {
                AiReply("Wie oft willst du trainieren?", null)
            } else {
                AiReply("Plan.", null)
            }
    }

    @Test
    fun sendsExactlyOneKickoffAndOnlyAfterConsent() =
        runTest {
            val api = FakeCoach()
            val model = AiModel(api, this, "", null, kickoff = true)

            model.load()
            advanceUntilIdle()
            assertTrue(model.phase is AiPhase.Consent, "kickoff must wait for consent, was ${model.phase}")
            assertEquals(0, api.kickoffs.size)

            model.consent(provider)
            advanceUntilIdle()
            assertTrue(model.phase is AiPhase.Chat, "consent should open the chat, was ${model.phase}")
            assertEquals(1, api.kickoffs.size, "exactly one kickoff after consent")

            // A reload (tab switch, resume) must not send the kickoff a second time.
            model.load()
            advanceUntilIdle()
            assertEquals(1, api.kickoffs.size, "no second kickoff on reload")
        }
}
