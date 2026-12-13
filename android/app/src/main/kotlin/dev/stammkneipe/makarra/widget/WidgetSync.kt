package dev.stammkneipe.makarra.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeeksResponse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps the widget snapshot in step with a successful stats or weight refresh. */
interface WidgetRefresher {
    suspend fun week(response: WeeksResponse)

    suspend fun weight(trend: TrendResponse)

    /** For screens and tests that do not touch the widgets. */
    object None : WidgetRefresher {
        override suspend fun week(response: WeeksResponse) = Unit

        override suspend fun weight(trend: TrendResponse) = Unit
    }
}

/** The merge into the one file: a week refresh keeps the weight, a weight refresh keeps the week. */
internal object WidgetSnapshots {
    private val EMPTY = WidgetSnapshot(strengthSessions = 0, target = 0, weightKg = null, deltaKg = null)

    fun week(
        response: WeeksResponse,
        current: WidgetSnapshot?,
    ): WidgetSnapshot =
        (current ?: EMPTY).copy(
            // The current week is the last one the server sent, like the stats screen.
            strengthSessions = response.weeks.lastOrNull()?.strengthSessions ?: 0,
            target = response.target,
        )

    fun weight(
        trend: TrendResponse,
        current: WidgetSnapshot?,
    ): WidgetSnapshot {
        val latest = trend.latest
        return (current ?: EMPTY).copy(
            weightKg = latest?.weightKg,
            deltaKg = if (latest == null) null else trend.deltaKg,
        )
    }
}

/**
 * Writes the snapshot and redraws both widgets. A widget failure is swallowed: a stats or weight
 * refresh must not fail because the launcher is busy or no widget is placed.
 */
class GlanceWidgetRefresher(
    private val context: Context,
    private val store: WidgetSnapshotStore = WidgetSnapshotStore(context),
    private val signedIn: suspend () -> Boolean = { true },
) : WidgetRefresher {
    private val mutex = Mutex()

    override suspend fun week(response: WeeksResponse) = publish { WidgetSnapshots.week(response, it) }

    override suspend fun weight(trend: TrendResponse) = publish { WidgetSnapshots.weight(trend, it) }

    suspend fun clear() {
        mutex.withLock {
            store.clear()
            redraw()
        }
    }

    private suspend fun publish(transform: (WidgetSnapshot?) -> WidgetSnapshot) {
        mutex.withLock {
            if (!signedIn()) return
            runCatching { store.write(transform(store.read())) }.ignore()
            redraw()
        }
    }

    private suspend fun redraw() {
        runCatching { WeekWidget().updateAll(context) }.ignore()
        runCatching { WeightWidget().updateAll(context) }.ignore()
    }
}

/** Best effort: a failed widget write or redraw must not fail the refresh that triggered it. */
private suspend fun Result<*>.ignore() {
    currentCoroutineContext().ensureActive()
}
