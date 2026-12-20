package dev.stammkneipe.makarra.ui.ai

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import dev.stammkneipe.makarra.ui.TabContent

/**
 * The Coach tab's state. A ViewModel, not a remembered model: switching tabs saves the back stack
 * entry, so the draft, a streaming answer and a pending card survive and nothing is sent again.
 */
internal class CoachViewModel(
    api: OkHttpMakarraApi,
) : ViewModel() {
    val model = AiModel(api, viewModelScope, suggestion = "", answers = null)

    init {
        // Status and history once per tab, never per visibility: no AI request just for showing the tab.
        model.load()
    }
}

/** The chat as a tab root, with the existing consent, streaming, history, proposals and errors. */
fun coachTab(api: OkHttpMakarraApi): TabContent = TabContent(start = { CoachRoot(api) })

@Composable
private fun CoachRoot(api: OkHttpMakarraApi) {
    val coach: CoachViewModel = viewModel { CoachViewModel(api) }
    AiScreen(coach.model, close = null, finish = {}, modifier = Modifier.statusBarsPadding())
}
