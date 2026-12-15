package dev.stammkneipe.makarra.widget

import android.content.Context
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeeksResponse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Glance-state version the widgets read in their content. Bumping it on every redraw makes a running
 * Glance session recompose and re-read the snapshot file; without it, [androidx.glance.appwidget.updateAll]
 * on a running session only refreshes Glance state and the cached content (and its file read from
 * `provideGlance`) never re-runs, so repeat refreshes and sign-out show stale values until the session ends.
 */
internal val snapshotVersionKey = longPreferencesKey("widget_snapshot_version")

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
    ): WidgetSnapshot {
        val currentWeek = response.weeks.lastOrNull()
        return (current ?: EMPTY).copy(
            // The current week is the last one the server sent, like the stats screen.
            strengthSessions = currentWeek?.strengthSessions ?: 0,
            target = response.target,
            weekStart = currentWeek?.weekStart?.iso,
        )
    }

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
        bumpSnapshotVersion()
        runCatching { WeekWidget().updateAll(context) }.ignore()
        runCatching { WeightWidget().updateAll(context) }.ignore()
    }

    /** Raises the Glance-state version of every placed widget so its running session recomposes. */
    private suspend fun bumpSnapshotVersion() {
        val version = System.nanoTime()
        val manager = GlanceAppWidgetManager(context)
        val ids =
            runCatching { manager.getGlanceIds(WeekWidget::class.java) }.getOrDefault(emptyList()) +
                runCatching { manager.getGlanceIds(WeightWidget::class.java) }.getOrDefault(emptyList())
        ids.forEach { id ->
            runCatching {
                updateAppWidgetState(context, id) { prefs -> prefs[snapshotVersionKey] = version }
            }.ignore()
        }
    }
}

/** Best effort: a failed widget write or redraw must not fail the refresh that triggered it. */
private suspend fun Result<*>.ignore() {
    currentCoroutineContext().ensureActive()
}
