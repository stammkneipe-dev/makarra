package dev.stammkneipe.makarra.ui.ai

import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiReply
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.CoachStep
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoachConversationTest {
    private val first = AiCard("schedule", "Mo · A", destructive = false, token = "first")
    private val revised = AiCard("schedule", "Mi · A", destructive = false, token = "second")

    private fun CoachConversation.feed(vararg events: CoachEvent): CoachConversation {
        val id = turns.last().id
        return events.fold(this) { chat, event -> chat.apply(event, id).conversation }
    }

    private fun answered(card: AiCard?): CoachConversation =
        CoachConversation().start("Montag?").feed(CoachEvent.Done(AiReply("So passt es.", card)))

    @Test
    fun aPendingCardStaysWithItsReplyWhileIAskAQuestion() {
        val planned = answered(first)
        assertTrue(planned.canSend("Warum drei Sätze?"))
        val asking = planned.start("Warum drei Sätze?")
        assertFalse(asking.canSend("Und Freitag?"))
        assertFalse(asking.canDecide(first))
        val streaming = asking.feed(CoachEvent.Delta("So hast du"))
        assertEquals(CoachReply.Streaming("So hast du"), streaming.last?.reply)
        val done = streaming.feed(CoachEvent.Done(AiReply("So hast du genug Volumen.", null)))
        assertEquals(CoachReply.Answered("So passt es.", first), done.turns.first().reply)
        assertEquals(CoachReply.Answered("So hast du genug Volumen.", null), done.last?.reply)
        assertTrue(done.canDecide(first))
    }

    @Test
    fun aNewerCompletedCardSupersedesTheOlderOne() {
        val revising = answered(first).start("Lieber Mittwoch")
        val id = revising.turns.last().id
        val early = revising.apply(CoachEvent.Card(revised), id)
        assertNull(early.replaced)
        assertEquals(first, early.conversation.pending)

        val applied = early.conversation.apply(CoachEvent.Done(AiReply("Klar.", revised)), id)
        assertEquals(first, applied.replaced)
        val chat = applied.conversation
        val replaced = CoachReply.Resolved("So passt es.", first.summary, CoachDecision.Replaced)
        assertEquals(replaced, chat.turns.first().reply)
        assertFalse(chat.canDecide(first))
        assertTrue(chat.canDecide(revised))
        assertEquals(chat, chat.resolve(first, CoachDecision.Saved))
    }

    @Test
    fun theSameCardTwiceStaysOnTheFirstReply() {
        val again = answered(first).start("Also Montag?").feed(CoachEvent.Done(AiReply("Ja.", first)))
        assertEquals(listOf(first), again.turns.mapNotNull { it.card })
        assertEquals(CoachReply.Answered("Ja.", null), again.last?.reply)
    }

    @Test
    fun aDecisionRetiresOnlyItsCard() {
        val chat = answered(first).resolve(first, CoachDecision.Dismissed)
        assertNull(chat.pending)
        assertEquals(CoachReply.Resolved("So passt es.", first.summary, CoachDecision.Dismissed), chat.last?.reply)
    }

    @Test
    fun aFailedReplyRetriesInPlace() {
        val failed = answered(first).start("Mittwoch?").feed(CoachEvent.Failed(CoachOffline.ProviderLimit))
        assertTrue(failed.canDecide(first))
        val retried = failed.retry()
        assertEquals(2, retried?.turns?.size)
        assertEquals(CoachReply.Waiting(null), retried?.last?.reply)
        assertEquals("Mittwoch?", retried?.last?.message)
    }

    @Test
    fun aStaleStreamCannotTouchTheRetry() {
        val failed = CoachConversation().start("Montag?").feed(CoachEvent.Failed(CoachOffline.ProviderError))
        val stale = failed.turns.last().id
        val retried = failed.retry() ?: error("retry")
        val after = retried.apply(CoachEvent.Done(AiReply("Alt.", revised)), stale).conversation
        assertEquals(CoachReply.Waiting(null), after.last?.reply)
    }

    @Test
    fun emptyTextWithACardIsAnAnswer() {
        val chat = CoachConversation().start("Montag?").feed(CoachEvent.Done(AiReply("", first)))
        assertEquals(CoachReply.Answered("", first), chat.last?.reply)
        assertEquals(first, chat.pending)
    }

    @Test
    fun emptyTextWithoutACardFails() {
        val chat = CoachConversation().start("Montag?").feed(CoachEvent.Done(AiReply("  ", null)))
        assertEquals(CoachReply.Failed(CoachOffline.ProviderError), chat.last?.reply)
    }

    @Test
    fun whitespaceDeltaKeepsTheDots() {
        val chat = CoachConversation().start("Montag?").feed(CoachEvent.Delta(" \n "))
        assertEquals(CoachReply.Waiting(null), chat.last?.reply)
        val text = chat.feed(CoachEvent.Delta("Drei"), CoachEvent.Delta(" "), CoachEvent.Delta("Sätze"))
        assertEquals(CoachReply.Streaming("Drei Sätze"), text.last?.reply)
    }

    @Test
    fun statusKeepsTheDots() {
        val chat = CoachConversation().start("Montag?").feed(CoachEvent.Status(CoachStep.Reading))
        assertEquals(CoachReply.Waiting(CoachStep.Reading), chat.last?.reply)
        val streaming = chat.feed(CoachEvent.Delta("A"), CoachEvent.Status(CoachStep.Thinking))
        assertEquals(CoachReply.Streaming("A"), streaming.last?.reply)
    }

    @Test
    fun legacyServerDoesNotEchoTheSummaryInTheBubble() {
        val card = AiCard("schedule", "Beine\n3 × 8", destructive = false, token = "one")
        val chat =
            CoachConversation().start("Beine?").feed(
                CoachEvent.Delta("So hast du einen Tag Pause.\n\n"),
                CoachEvent.Delta(card.summary),
                CoachEvent.Card(card),
                CoachEvent.Done(AiReply(card.summary, card)),
            )
        assertEquals(CoachReply.Answered("So hast du einen Tag Pause.", card), chat.last?.reply)
    }

    @Test
    fun legacyJsonCardWithOnlyTheSummaryLeavesTheBubbleEmpty() {
        val card = AiCard("schedule", "Beine\n3 × 8", destructive = false, token = "one")
        val chat = CoachConversation().start("Beine?").feed(CoachEvent.Done(AiReply(card.summary, card)))
        assertEquals(CoachReply.Answered("", card), chat.last?.reply)
    }
}
