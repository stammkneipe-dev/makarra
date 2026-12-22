package dev.stammkneipe.makarra.ui.ai

import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiReply
import dev.stammkneipe.makarra.network.AiTurn
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.CoachStep

/** A decision belongs to the reply that proposed it. Retiring a proposal drops its card and token. */
internal enum class CoachDecision { Saved, Dismissed, Replaced, Expired }

/** The coach's answer to one message, from the first moment to the last event. */
internal sealed interface CoachReply {
    /** No visible text yet: typing dots. [step] only feeds TalkBack; it never replaces the dots. */
    data class Waiting(
        val step: CoachStep?,
    ) : CoachReply

    data class Streaming(
        val text: String,
    ) : CoachReply

    /** [text] is empty only when [card] is set; the screen then shows a short prompt to reply. */
    data class Answered(
        val text: String,
        val card: AiCard?,
    ) : CoachReply

    data class Resolved(
        val text: String,
        val summary: String,
        val decision: CoachDecision,
    ) : CoachReply

    data class Failed(
        val reason: CoachOffline,
    ) : CoachReply

    val running: Boolean get() = this is Waiting || this is Streaming

    fun apply(event: CoachEvent): CoachReply =
        when (event) {
            is CoachEvent.Status -> if (this is Waiting) Waiting(event.step) else this
            is CoachEvent.Delta ->
                when {
                    this is Streaming -> Streaming(text + event.text)
                    event.text.isBlank() -> this
                    else -> Streaming(event.text)
                }
            // `done` repeats the card; until then the text keeps streaming.
            is CoachEvent.Card -> this
            is CoachEvent.Done -> {
                val text = event.reply.displayText(if (this is Streaming) text else "")
                if (text.isEmpty() && event.reply.card == null) {
                    Failed(CoachOffline.ProviderError)
                } else {
                    Answered(text, event.reply.card)
                }
            }
            is CoachEvent.Failed -> Failed(event.reason)
        }
}

/**
 * Older servers send the card summary both as the last delta and as the entire final answer.
 * Keeps any advice before it; the unmodified summary belongs only in the proposal.
 */
internal fun AiReply.displayText(streamed: String): String {
    val final = text.trim()
    val summary = card?.summary?.trim().orEmpty()
    if (final.isNotEmpty() && final != summary) return final
    val advice = streamed.trim()
    return if (summary.isNotEmpty() && advice.endsWith(summary)) advice.dropLast(summary.length).trim() else advice
}

internal data class CoachTurn(
    val id: Long,
    val message: String,
    val context: AiAnswers?,
    val kickoff: Boolean = false,
    val reply: CoachReply,
) {
    val card: AiCard? get() = (reply as? CoachReply.Answered)?.card
}

/** The result of [CoachConversation.apply]: [replaced] is the older card a newer one superseded. */
internal data class Applied(
    val conversation: CoachConversation,
    val replaced: AiCard?,
)

/**
 * The chat as the screen shows it. Pure: the model owns the draft and the network.
 * A card stays attached to the reply that proposed it until a decision retires it.
 */
internal data class CoachConversation(
    val turns: List<CoachTurn> = emptyList(),
    private val nextId: Long = 0,
) {
    val replying: Boolean get() = turns.lastOrNull()?.reply?.running == true
    val pending: AiCard? get() = turns.lastOrNull { it.card != null }?.card
    val last: CoachTurn? get() = turns.lastOrNull()

    fun canSend(draft: String): Boolean = !replying && draft.isNotBlank()

    fun load(history: List<AiTurn>): CoachConversation =
        CoachConversation(
            history.mapIndexed { index, turn ->
                CoachTurn(nextId + index, turn.message, null, reply = CoachReply.Answered(turn.reply, null))
            },
            nextId + history.size,
        )

    fun start(
        message: String,
        context: AiAnswers? = null,
        kickoff: Boolean = false,
    ): CoachConversation {
        val turn = CoachTurn(nextId, message, context, kickoff, CoachReply.Waiting(null))
        return copy(turns = turns + turn, nextId = nextId + 1)
    }

    /** Sends the failed last message again as a new turn in the same place; null if it did not fail. */
    fun retry(): CoachConversation? {
        val failed = last?.takeIf { it.reply is CoachReply.Failed } ?: return null
        return copy(turns = turns.dropLast(1)).start(failed.message, failed.context, failed.kickoff)
    }

    /** Only a completed reply with a new proposal can supersede an earlier one. */
    fun apply(
        event: CoachEvent,
        id: Long,
    ): Applied {
        val turn = last?.takeIf { it.id == id && it.reply.running } ?: return Applied(this, null)
        val reply = turn.reply.apply(event)
        val card = (reply as? CoachReply.Answered)?.card
        val old = card?.let { turns.dropLast(1).lastOrNull { it.card != null }?.card }
        val same = old != null && old.token == card.token
        val shown = if (same && reply is CoachReply.Answered) CoachReply.Answered(reply.text, null) else reply
        val next = copy(turns = turns.dropLast(1) + turn.copy(reply = shown))
        val replaced = old?.takeUnless { same }
        return Applied(replaced?.let { next.retire(it, CoachDecision.Replaced) } ?: next, replaced)
    }

    fun canDecide(card: AiCard): Boolean = !replying && pending == card

    fun resolve(
        card: AiCard,
        decision: CoachDecision,
    ): CoachConversation = if (canDecide(card)) retire(card, decision) else this

    private fun retire(
        card: AiCard,
        decision: CoachDecision,
    ): CoachConversation {
        val index = turns.indexOfLast { it.card == card }
        val reply = turns.getOrNull(index)?.reply as? CoachReply.Answered ?: return this
        val resolved = CoachReply.Resolved(reply.text, card.summary, decision)
        return copy(turns = turns.mapIndexed { at, turn -> if (at == index) turn.copy(reply = resolved) else turn })
    }
}
