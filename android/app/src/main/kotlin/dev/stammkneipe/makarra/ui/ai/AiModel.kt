package dev.stammkneipe.makarra.ui.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.AiTurn
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.network.CoachOffline
import dev.stammkneipe.makarra.network.CoachStep
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal sealed interface AiPhase {
    data object Loading : AiPhase

    data object Offline : AiPhase

    data class Consent(
        val provider: AiProvider,
    ) : AiPhase

    data object Chat : AiPhase
}

/** The coach side of the turn that is running or just failed. */
internal sealed interface LiveReply {
    /** Before the first text: typing dots, or a hint once a `status` event names the step. */
    data class Waiting(
        val step: CoachStep?,
    ) : LiveReply

    data class Streaming(
        val text: String,
    ) : LiveReply

    data class Failed(
        val reason: CoachOffline,
    ) : LiveReply
}

internal data class LiveTurn(
    val message: String,
    val reply: LiveReply,
    val context: AiAnswers?,
)

internal class AiModel(
    private val api: OkHttpMakarraApi,
    private val scope: CoroutineScope,
    private val suggestion: String,
    private var answers: AiAnswers?,
) {
    var phase by mutableStateOf<AiPhase>(AiPhase.Loading)
        private set
    var busy by mutableStateOf(false)
        private set
    var turns by mutableStateOf(emptyList<AiTurn>())
        private set
    var pending by mutableStateOf<AiCard?>(null)
        private set
    var draft by mutableStateOf("")
    var saved by mutableStateOf(false)
        private set

    /** The turn being answered; null once its reply joined [turns]. Set before the request leaves. */
    var live by mutableStateOf<LiveTurn?>(null)
        private set

    /** The finished answer to announce once to TalkBack; [announced] clears it. */
    var finished by mutableStateOf<String?>(null)
        private set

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
            pending = null
            saved = false
            turns = emptyList()
            refresh()
        }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        draft = ""
        perform { submit(text, null) }
    }

    /** Resends the failed turn; [messageBody] gives it a new id. */
    fun retry() {
        val failed = live?.takeIf { it.reply is LiveReply.Failed } ?: return
        perform { submit(failed.message, failed.context) }
    }

    fun decide(
        accept: Boolean,
        finish: () -> Unit,
    ) = perform {
        val card = pending ?: return@perform
        val receipt = api.aiDecision(card, accept)
        pending = null
        saved = accept && receipt.ok
        if (saved && card.kind in setOf("start", "ready", "schedule")) finish()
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
            turns = api.aiHistory().turns.takeLast(HISTORY_SIZE)
            answers?.let { submit(suggestion, it) }
            answers = null
        }
    }

    private suspend fun submit(
        text: String,
        context: AiAnswers?,
    ) {
        saved = false
        pending = null
        live = LiveTurn(text, LiveReply.Waiting(null), context)
        var answer = ""
        api.aiStream(text, context).collect { event ->
            when (event) {
                is CoachEvent.Status -> if (answer.isEmpty()) live = live?.copy(reply = LiveReply.Waiting(event.step))
                is CoachEvent.Delta -> {
                    answer += event.text
                    live = live?.copy(reply = LiveReply.Streaming(answer))
                }
                is CoachEvent.Card -> pending = event.card
                is CoachEvent.Done -> {
                    turns = turns.takeLast(HISTORY_SIZE - 1) + AiTurn(text, event.reply.text)
                    pending = event.reply.card ?: pending
                    live = null
                    finished = event.reply.text
                }
                is CoachEvent.Failed -> live = live?.copy(reply = LiveReply.Failed(event.reason))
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
                pending = null
                live = null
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
