package dev.stammkneipe.makarra.demo

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stammkneipe.makarra.network.AiCard
import dev.stammkneipe.makarra.network.AiProvider
import dev.stammkneipe.makarra.network.AiReply
import dev.stammkneipe.makarra.network.AiTurn
import dev.stammkneipe.makarra.network.CoachEvent
import dev.stammkneipe.makarra.ui.ai.AiPhase
import dev.stammkneipe.makarra.ui.ai.AiScreen
import dev.stammkneipe.makarra.ui.ai.CoachConversation
import dev.stammkneipe.makarra.ui.ai.CoachDecision
import dev.stammkneipe.makarra.ui.ai.CoachUi

/**
 * The real chat screen with a local conversation: the demo has no server, but the composer, bubbles
 * and send path are the production ones. Held by a ViewModel so a tab switch keeps the draft.
 */
internal class DemoCoachUi : CoachUi {
    override var phase by mutableStateOf<AiPhase>(AiPhase.Chat)
    override var busy by mutableStateOf(false)
    override var chat by
        mutableStateOf(
            CoachConversation().load(
                listOf(
                    AiTurn(
                        "Ich habe heute nur 20 Minuten. Was lohnt sich?",
                        "Dann ein kurzer Ganzkörper-Reiz: Kniebeuge, Liegestütz und Rudern, je zwei Sätze. " +
                            "Das hält die Woche zusammen, ohne dich zu überziehen.",
                    ),
                    AiTurn(
                        "Und was trage ich beim nächsten Mal ein?",
                        "Nimm die schwersten Sätze von heute und geh nächste Woche 2,5 kg höher, " +
                            "wenn alle Wiederholungen sauber waren.",
                    ),
                ),
            ),
        )
    override var draft by mutableStateOf("")
    override var finished by mutableStateOf<String?>(null)
        private set
    override val canSend: Boolean get() = !busy && chat.canSend(draft)

    override fun announced() {
        finished = null
    }

    override fun load() = Unit

    override fun consent(provider: AiProvider) = Unit

    override fun clear(revoke: Boolean) {
        chat = CoachConversation()
    }

    override fun send() {
        if (!canSend) return
        val message = draft.trim()
        draft = ""
        chat = chat.start(message)
        val id = chat.last?.id ?: return
        val reply =
            AiReply(
                "Notiert: \"$message\". Für die Demo antworte ich lokal, ohne Server.",
                card = null,
            )
        val applied = chat.apply(CoachEvent.Done(reply), id)
        chat = applied.conversation
        finished = reply.text
    }

    override fun retry() = Unit

    override fun decide(
        card: AiCard,
        accept: Boolean,
        finish: () -> Unit,
    ) {
        chat = chat.resolve(card, if (accept) CoachDecision.Saved else CoachDecision.Dismissed)
    }
}

internal class DemoCoachViewModel : ViewModel() {
    val ui = DemoCoachUi()
}

/** The Coach tab's root content, from the same [AiScreen] the app uses. */
@androidx.compose.runtime.Composable
internal fun CoachDemo() {
    val model: DemoCoachViewModel = viewModel()
    AiScreen(model.ui, close = null, finish = {}, modifier = Modifier.statusBarsPadding())
}
