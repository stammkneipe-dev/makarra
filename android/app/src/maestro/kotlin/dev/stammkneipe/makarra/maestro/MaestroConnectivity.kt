package dev.stammkneipe.makarra.maestro

import android.content.Intent
import dev.stammkneipe.makarra.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Maestro-only content link `makarra-maestro://connectivity/online` (and `offline`) that flips the
 * scene's fake API [MaestroFixture.offline] flag without restarting the in-memory graph. Each switch
 * re-runs the launch check like reconnect on resume, so the offline banner follows the flag; flows can
 * cache Heute/Plan online first and then switch offline.
 */
object MaestroConnectivity {
    private const val SCHEME = "makarra-maestro"
    private const val HOST = "connectivity"

    private var fixture: MaestroFixture? = null
    private var graph: AppGraph? = null

    fun bind(
        fixture: MaestroFixture,
        graph: AppGraph,
    ) {
        this.fixture = fixture
        this.graph = graph
    }

    fun handle(intent: Intent) {
        val data = intent.data ?: return
        if (data.scheme != SCHEME || data.host != HOST) return
        val online =
            when (data.path) {
                "/online" -> true
                "/offline" -> false
                else -> return
            }
        fixture?.offline = !online
        graph?.let { target -> CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { target.session.restore() } }
    }
}
