package dev.stammkneipe.makarra

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.stammkneipe.makarra.data.KeystoreTokenStore
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme

/** Keeps one [AppGraph] across configuration changes and closes it when the activity finishes for good. */
class GraphHolder(
    val graph: AppGraph,
) : ViewModel() {
    override fun onCleared() = graph.close()
}

/** The one activity. It builds the [AppGraph] by hand (PLAN.md section 4, no Hilt). */
class MakarraActivity : ComponentActivity() {
    private val holder: GraphHolder by viewModels {
        viewModelFactory {
            initializer { GraphHolder(AppGraph(applicationContext, KeystoreTokenStore(applicationContext))) }
        }
    }

    /** The graph of this app run; the login gate reads it (#153). */
    val graph: AppGraph
        get() = holder.graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MakarraApp() }
    }
}

@Composable
fun MakarraApp() {
    MakarraTheme { MakarraNav() }
}
