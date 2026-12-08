package dev.stammkneipe.makarra.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Runs [Session] work in the ViewModel scope, so a sign-in survives the activity being recreated while the
 * Custom Tab is open. Starts the launch check once.
 */
class SessionViewModel(
    private val session: Session,
) : ViewModel() {
    val state: StateFlow<SessionState> = session.state

    init {
        viewModelScope.launch { session.restore() }
    }

    fun pasted(raw: String) {
        viewModelScope.launch { session.signInWithToken(raw) }
    }

    fun handoff(code: String) {
        viewModelScope.launch { session.finishHandoff(code) }
    }

    fun browserMissing() = session.browserMissing()

    /** Retries the launch check while [SessionState.Offline], e.g. when the app comes back to the front. */
    fun reconnect() {
        if (state.value is SessionState.Offline) viewModelScope.launch { session.restore() }
    }
}
