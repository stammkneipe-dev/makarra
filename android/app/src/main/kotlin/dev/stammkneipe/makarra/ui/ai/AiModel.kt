package dev.stammkneipe.makarra.ui.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

internal sealed interface AiPhase {
    data object Loading : AiPhase

    data object Offline : AiPhase

    data class Consent(
        val provider: AiProvider,
    ) : AiPhase

    data object Chat : AiPhase
}

internal class AiModel(
    private val api: OkHttpMakarraApi,
    private val scope: CoroutineScope,
    private val suggestion: String,
    private var answers: AiAnswers?,
) {
    var phase by mutableStateOf<AiPhase>(AiPhase.Loading)
        private set

    /** A load, consent, erase or decision is in flight. A streaming reply is [CoachConversation.replying]. */
    var busy by mutableStateOf(false)
        private set
    var chat by mutableStateOf(CoachConversation())
        private set
    var draft by mutableStateOf("")

    /** The finished answer to announce once to TalkBack; [announced] clears it. */
    var finished by mutableStateOf<String?>(null)
        private set

    val canSend: Boolean get() = !busy && chat.canSend(draft)

    fun announced() {
        finished = null
    }

    fun load() = perform { refresh() }

    fun consent(provider: AiProvider) =
        perform {
            api.aiConsent(provider)
            refresh()
        }

    fun clear(revoke: Boolean) =
        perform {
            api.aiClear(revoke)
            answers = null
            chat = chat.load(emptyList())
            refresh()
        }

    /** Sending keeps any pending card: the user may ask about it first. */
    fun send() {
        if (!canSend) return
        val text = draft.trim()
        draft = ""
        stream(chat.start(text))
    }

    /** Resends the failed turn; [messageBody] gives it a new id. */
    fun retry() {
        if (busy) return
        stream(chat.retry() ?: return)
    }

    fun decide(
        card: AiCard,
        accept: Boolean,
        finish: () -> Unit,
    ) {
        if (!chat.canDecide(card)) return
        perform {
            val decision =
                try {
                    val receipt = api.aiDecision(card, accept)
                    when {
                        !receipt.ok -> CoachDecision.Expired
                        accept -> CoachDecision.Saved
                        else -> CoachDecision.Dismissed
                    }
                } catch (ignored: ApiFailure.Conflict) {
                    CoachDecision.Expired
                }
            chat = chat.resolve(card, decision)
            val leaves = card.kind in setOf("start", "ready", "schedule")
            if (decision == CoachDecision.Saved && draft.isEmpty() && leaves) finish()
        }
    }

    private suspend fun refresh() {
        val status = api.aiStatus()
        val provider = status.provider
        phase =
            when {
                !status.available || provider == null -> AiPhase.Offline
                !status.consent -> AiPhase.Consent(provider)
                else -> AiPhase.Chat
            }
        if (phase == AiPhase.Chat) {
            if (!chat.replying) chat = chat.load(api.aiHistory().turns.takeLast(HISTORY_SIZE))
            answers?.let { stream(chat.start(suggestion, it)) }
            answers = null
        }
    }

    /** Shows [next] and streams the answer to its last turn, until a terminal event or a newer turn. */
    private fun stream(next: CoachConversation) {
        chat = next
        val turn = next.last ?: return
        val apply = { event: CoachEvent ->
            val applied = chat.apply(event, turn.id)
            chat = applied.conversation
            // The old card is already inert locally; dismissing it must never touch the new one.
            applied.replaced?.let { old -> scope.launch { runCatching { api.aiDecision(old, false) } } }
            val reply = chat.last?.takeIf { it.id == turn.id }?.reply
            if (reply is CoachReply.Answered) finished = reply.text.ifEmpty { reply.card?.summary }
        }
        scope.launch {
            try {
                api
                    .aiStream(turn.message, turn.context)
                    .takeWhile { chat.last?.id == turn.id && chat.replying }
                    .collect(apply)
                apply(CoachEvent.Failed(CoachOffline.ProviderError))
            } catch (ignored: ApiFailure.Conflict) {
                if (draft.isEmpty()) draft = turn.message
                chat = chat.apply(CoachEvent.Failed(CoachOffline.ProviderError), turn.id).conversation
                load()
            } catch (ignored: ApiFailure) {
                phase = AiPhase.Offline
            } catch (ignored: IllegalArgumentException) {
                // A malformed or incompatible response must not crash the chat.
                phase = AiPhase.Offline
            }
        }
    }

    private fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (ignored: ApiFailure) {
                phase = AiPhase.Offline
            } catch (ignored: IllegalArgumentException) {
                // A malformed or incompatible response must not crash the chat.
                phase = AiPhase.Offline
            } finally {
                busy = false
            }
        }
    }
}

private const val HISTORY_SIZE = 20
