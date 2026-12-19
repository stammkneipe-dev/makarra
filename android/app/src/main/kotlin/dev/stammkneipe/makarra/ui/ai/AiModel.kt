package dev.stammkneipe.makarra.ui.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.network.AiAnswers
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.AiTurn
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

    fun send() = perform { submit(draft, null) }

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
        val reply = api.aiSend(text, context)
        turns = turns.takeLast(HISTORY_SIZE - 1) + AiTurn(text, if (reply.card == null) reply.text else "")
        pending = reply.card
        saved = false
        draft = ""
    }

    private fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (ignored: ApiFailure) {
                pending = null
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
